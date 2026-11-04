"""导出可逐层释放的Qwen/Adapter文本图，独立核对有效key、尾部及FP16数学。"""
from __future__ import annotations

import argparse
import copy
import json
from pathlib import Path

import onnx
import torch
from torch.nn import functional as F

from flexible_text_math import TextStage, contract, selected_names, ANIMA
from anima_toolchain import REFERENCE_TORCH_VERSION, read_safetensors, sha256, verify_file
from block_reference import load_tensors
from model_recipe import load_recipe
from qwen_reference import QwenLayer, qwen_auxiliary
from adapter_portable import AdapterLayer, auxiliary
from half_bmm_reference import HalfBmmWithFp32Accumulator


def independent(kind, weights, inputs, target_count, source_count):
    hidden = inputs[0][:, :target_count] * 128.
    if kind == 'qwen':
        ids = torch.arange(1, target_count + 1).reshape(1, -1)
        return QwenLayer(weights).eval()(hidden, *qwen_auxiliary(ids)) / 128.
    if kind == 'qwen_final':
        return F.rms_norm(hidden, (1024,), weights['model.norm.weight'], eps=1e-6)
    if kind == 'adapter':
        cosine, sine = auxiliary(target_count)
        scos, ssin = auxiliary(source_count)
        return AdapterLayer(weights).eval()(hidden, inputs[1][:, :source_count], cosine, sine, scos, ssin) / 128.
    projected = F.linear(hidden, weights['net.llm_adapter.out_proj.weight'], weights['net.llm_adapter.out_proj.bias'])
    return F.rms_norm(projected, (1024,), weights['net.llm_adapter.norm.weight'], eps=1e-6)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--kind', choices=('qwen', 'qwen_final', 'adapter', 'adapter_final'), required=True)
    parser.add_argument('--index', type=int)
    parser.add_argument('--text-encoder', type=Path)
    recipe = parser.add_mutually_exclusive_group()
    recipe.add_argument('--base', type=Path)
    recipe.add_argument('--turbo', type=Path)
    parser.add_argument('--lora', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires a new output and pinned project Torch')
    torch.set_num_threads(8)
    lock = json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8'))
    qwen = args.kind.startswith('qwen')
    if qwen:
        if args.text_encoder is None or any(value is not None for value in (args.base, args.turbo, args.lora)):
            raise ValueError('Qwen graph requires only --text-encoder')
        verify_file(args.text_encoder, lock['models']['text_encoder'])
        header, path, lora, pairs = read_safetensors(args.text_encoder), args.text_encoder, None, []
        sources = dict(text_encoder=lock['models']['text_encoder'])
    else:
        if args.text_encoder is not None:
            raise ValueError('adapter requires an explicit diffusion checkpoint recipe')
        recipe = load_recipe(args, lock, distilled=True)
        header, path, lora, pairs, sources = recipe.header, recipe.path, args.lora, recipe.pairs, recipe.sources
    names = selected_names(header, args.kind, args.index)
    weights = load_tensors(path, header, lora, pairs, names)
    prefix = (f'model.layers.{args.index}.' if args.kind == 'qwen' else
              f'net.llm_adapter.blocks.{args.index}.' if args.kind == 'adapter' else '')
    weights = {name.removeprefix(prefix): value for name, value in weights.items()}
    here = Path(__file__).resolve().parent
    tracked = [here / name for name in ('export_flexible_text.py', 'flexible_text_math.py', 'fp16_math.py',
                                       'half_bmm_reference.py')]
    tracked += [ANIMA / name for name in ('qwen_reference.py', 'adapter_portable.py', 'block_reference.py',
                                          'model_recipe.py', 'source_lock.json')]
    hashes = {str(path.relative_to(here.parents[2])).replace('\\', '/'): sha256(path) for path in tracked}
    module = TextStage(weights, args.kind).eval()
    half = copy.deepcopy(module).half().eval()
    generator = torch.Generator().manual_seed(747)
    accumulator, rows = HalfBmmWithFp32Accumulator(), []
    with torch.inference_mode():
        for count, amplitude in ((1, .01), (19, 1.), (512, 1000.)):
            source_count = min(512, 2 * count + 1)
            hidden = torch.randn(1, 512, 1024, generator=generator) * amplitude / 128.
            # 对抗填充不能被任何真实query读到；不是仅把无效hidden置零的弱夹具。
            hidden[:, count:] = 1000.
            source = torch.randn(1, 512, 1024, generator=generator)
            source[:, source_count:] = 1000.
            target_mask = (torch.arange(512) < count).float().reshape(1, 1, 1, 512)
            source_mask = (torch.arange(512) < source_count).float().reshape(1, 1, 1, 512)
            inputs = {'qwen': (hidden, target_mask), 'qwen_final': (hidden,),
                      'adapter': (hidden, source, source_mask, target_mask),
                      'adapter_final': (hidden, target_mask)}[args.kind]
            reference = independent(args.kind, weights, inputs, count, source_count)
            actual = module(*inputs)
            with accumulator:
                rounded = half(*(value.half() for value in inputs))
            actual_valid, half_valid = actual[:, :count], rounded[:, :count]
            relative = lambda candidate: float((candidate.double() - reference.double()).square().mean().sqrt() /
                                              reference.double().square().mean().sqrt().clamp_min(1e-30))
            torch.testing.assert_close(actual_valid, reference, rtol=2e-3, atol=1e-4)
            if not bool(torch.isfinite(rounded).all()) or relative(half_valid) > .03:
                raise ValueError('half text stage nonfinite or inaccurate: ' + str(relative(half_valid)))
            if args.kind == 'adapter_final' and bool((actual[:, count:] != 0).any()):
                raise ValueError('final context padding is not exactly zero')
            rows.append(dict(target_tokens=count, source_tokens=source_count, amplitude=amplitude,
                             relative_rmse_fp32=relative(actual_valid), relative_rmse_half=relative(half_valid)))
        args.output.mkdir(parents=True)
        graph = args.output / ('anima_text_' + args.kind + '.onnx')
        input_shapes, output_shapes = contract(args.kind)
        torch.onnx.export(module, inputs, str(graph), input_names=list(input_shapes), output_names=list(output_shapes),
                          dynamo=False, opset_version=17)
    onnx.checker.check_model(onnx.load(graph), full_check=True)
    if hashes != {name: sha256(here.parents[2] / name) for name in hashes}:
        raise ValueError('text source changed during export')
    report = dict(status='flexible_text_host_verified', kind=args.kind, index=args.index, sources=sources,
                  learned_tensors=names, input_shapes=input_shapes, output_shapes=output_shapes,
                  records=rows, source_sha256=hashes, onnx_sha256=sha256(graph), onnx_bytes=graph.stat().st_size,
                  residual_scale=128, half_bmm_calls=accumulator.calls, device_executed=False,
                  limits=['Local FP32 formulas and half accumulation reference; not HTP or complete prompt encoding.',
                          'Host must provide prefix masks with at least one valid source/target key.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False)+'\n', encoding='utf8')
    print(json.dumps(dict(status=report['status'], kind=args.kind, index=args.index, records=rows)), flush=True)


if __name__ == '__main__':
    main()
