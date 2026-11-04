"""将36个文本阶段连续执行并对照独立上游context；区分宿主half累积与实际HTP验证。"""
from __future__ import annotations

import argparse
import copy
import json
from pathlib import Path

import numpy as np
import torch

from audit_flexible_graphs import load, owned_file
from audit_flexible_text_graphs import audit_text
from block_reference import load_tensors
from build_flexible_text_graphs import jobs
from compile_windows import digest
from flexible_text_math import ANIMA, TextStage, selected_names
from half_bmm_reference import HalfBmmWithFp32Accumulator
from model_recipe import load_recipe
from anima_toolchain import REFERENCE_TORCH_VERSION, read_safetensors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('text-job', 'support-job', 'base', 'text-encoder', 'lora', 'conditions', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires new output and project Torch')
    torch.set_num_threads(8)
    source_hash = digest(Path(__file__))
    proof = audit_text(args.text_job.resolve(), args.support_job.resolve(), args.base, args.text_encoder, False)
    lock = load(ANIMA / 'source_lock.json')
    recipe = load_recipe(argparse.Namespace(base=args.base, turbo=None, lora=args.lora), lock, distilled=True)
    origin = load(args.conditions / 'report.json')
    condition_sha = digest(args.conditions / 'report.json')
    if (origin['status'] != 'upstream_conditions_exported' or origin['sources'] != proof['sources'] or
            origin['text_encoder'] != proof['text_encoder'] or origin['text_reference'] != lock['text_reference'] or
            origin['source_sha256'] != digest(ANIMA / 'export_text_conditions.py')):
        raise ValueError('requires matching independently exported upstream fixtures')
    args.output.mkdir()
    tables = {name: np.memmap(args.text_job / name, '<u2', mode='r').reshape(-1, 1024)
              for name in ('token_emb.bin', 'adapter_emb.bin')}

    def embedding(name, ids):
        value = torch.zeros(1, 512, 1024)
        value[0, :len(ids)] = torch.from_numpy(tables[name][ids].copy()).view(torch.bfloat16).float() / 128.
        return value

    cases = []
    for row in origin['conditions']:
        path = owned_file(args.conditions, row['file'])
        if digest(path) != row['sha256']:
            raise ValueError('upstream fixture changed')
        fixture = torch.load(path, weights_only=True)
        if (fixture['t5_ids'].flatten().tolist() != row['t5_token_ids'] or
                fixture['t5_weights'].flatten().tolist() != row['t5_weights']):
            raise ValueError('upstream fixture ID/weight metadata mismatch')
        qwen = embedding('token_emb.bin', row['qwen_token_ids'])
        target = embedding('adapter_emb.bin', row['t5_token_ids'])
        cases.append(dict(row=row, reference=fixture['context'], target=target,
                          hidden=qwen, half=qwen.clone(),
                          source_mask=(torch.arange(512) < len(row['qwen_token_ids'])).float().reshape(1, 1, 1, 512),
                          target_mask=(torch.arange(512) < len(row['t5_token_ids'])).float().reshape(1, 1, 1, 512)))
    qheader = read_safetensors(args.text_encoder)
    trace, accumulator = [], HalfBmmWithFp32Accumulator()
    with torch.inference_mode():
        for job in jobs():
            qwen = job['kind'].startswith('qwen')
            names = selected_names(qheader if qwen else recipe.header, job['kind'], job['index'])
            weights = load_tensors(args.text_encoder if qwen else recipe.path, qheader if qwen else recipe.header,
                                   None if qwen else args.lora, [] if qwen else recipe.pairs, names)
            prefix = (f"model.layers.{job['index']}." if job['kind'] == 'qwen' else
                      f"net.llm_adapter.blocks.{job['index']}." if job['kind'] == 'adapter' else '')
            module = TextStage({name.removeprefix(prefix): value for name, value in weights.items()}, job['kind']).eval()
            rounded = copy.deepcopy(module).half()
            for case in cases:
                if job['kind'] == 'adapter' and job['index'] == 0:
                    case['source'], case['half_source'] = case['hidden'], case['half']
                    case['hidden'], case['half'] = case['target'], case['target'].clone()

                def inputs(half):
                    values = [case['half' if half else 'hidden']]
                    if job['kind'] == 'qwen':
                        values += [case['source_mask']]
                    elif job['kind'] == 'adapter':
                        values += [case['half_source' if half else 'source'], case['source_mask'], case['target_mask']]
                    elif job['kind'] == 'adapter_final':
                        values += [case['target_mask']]
                    return [v.half() if half else v for v in values]

                actual = module(*inputs(False))
                with accumulator:
                    half = rounded(*inputs(True)).float()
                if not torch.isfinite(actual).all() or not torch.isfinite(half).all():
                    raise ValueError('nonfinite cumulative text output: ' + job['key'])
                case['hidden'], case['half'] = actual, half
            trace.append(dict(stage=job['key'], fp32_absmax=max(float(c['hidden'].abs().max()) for c in cases),
                              half_absmax=max(float(c['half'].abs().max()) for c in cases)))
            (args.output / 'progress.json').write_text(json.dumps(trace, indent=2)+'\n', encoding='utf8')
            print(job['key'], flush=True)
    records = []
    for case in cases:
        count = len(case['row']['t5_token_ids'])
        weights = torch.zeros(1, 512, 1)
        weights[0, :count, 0] = torch.tensor(case['row']['t5_weights'])
        results = {}
        for label, value in [('fp32', case['hidden']), ('half', case['half'])]:
            value = value * weights
            difference = value.double() - case['reference'].double()
            relative = float(difference.square().mean().sqrt() / case['reference'].double().square().mean().sqrt().clamp_min(1e-30))
            value.numpy().astype('<f4').tofile(args.output / f"{case['row']['index']}-{label}.raw")
            results[label] = relative
            if bool((value[:, count:] != 0).any()):
                raise ValueError('padding contamination')
        records.append(dict(index=case['row']['index'], relative_rmse=results))
    passed = all(row['relative_rmse']['fp32'] < .001 and row['relative_rmse']['half'] <= .03 for row in records)
    if source_hash != digest(Path(__file__)) or condition_sha != digest(args.conditions / 'report.json'):
        raise ValueError('accepted source or conditions changed')
    audit_text(args.text_job.resolve(), args.support_job.resolve(), args.base, args.text_encoder, False)
    report = dict(status='flexible_text_host_accumulation_verified' if passed else 'flexible_text_host_accumulation_mismatch',
                  sources=proof['sources'], text_encoder=proof['text_encoder'], records=records,
                  verifier_sha256=source_hash, condition_report_sha256=condition_sha, half_bmm_calls=accumulator.calls,
                  device_executed=False, limits=['FP32 upstream and host half cumulative comparison; not HTP numerical proof.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf8')
    print(json.dumps(report), flush=True)
    if not passed:
        raise ValueError('cumulative text does not meet the declared numerical bounds')


if __name__ == '__main__':
    main()
