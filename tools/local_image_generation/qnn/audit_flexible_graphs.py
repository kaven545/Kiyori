"""核验统一模型逐图来源、实际IO及唯一权重归属；不把离线批次声明为手机验收。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from build_flexible_token_graphs import source_hashes, verify_cpu as verify_token_cpu, verify_compiled as verify_token_compiled
from build_flexible_support_graphs import hashes, jobs, verify_cpu as verify_support_cpu, verify_compiled as verify_support_compiled
from compile_windows import digest
from export_flexible_aux import selected_names
from export_token_post_probe import TokenPost
from export_global_block import ANIMA
from anima_toolchain import read_safetensors, verify_file


QKV_NAMES = tuple('self_attn.' + suffix for suffix in
                  ('q_proj.weight', 'k_proj.weight', 'v_proj.weight', 'q_norm.weight', 'k_norm.weight'))


def load(path):
    return json.loads(path.read_text(encoding='utf8'))


def owned_file(root, relative):
    """状态文件不能把打包器引向作业目录外或重解析目标。"""
    root = root.resolve(strict=True)
    relative = Path(relative)
    if relative.is_absolute() or '..' in relative.parts:
        raise ValueError('graph state path escapes job')
    candidate = root / relative
    if not candidate.resolve(strict=True).is_relative_to(root):
        raise ValueError('graph state target escapes job')
    for part in (candidate, *candidate.parents):
        if part == root:
            break
        if part.is_symlink() or part.is_junction():
            raise ValueError('graph state reparse target is forbidden')
    return candidate


def unique_owners(assignments, expected, label):
    owners = {}
    for graph, names in assignments.items():
        for name in names:
            if name in owners:
                raise ValueError(f'{label} duplicated tensor: {name} in {owners[name]} and {graph}')
            owners[name] = graph
    missing, extra = set(expected) - owners.keys(), owners.keys() - set(expected)
    if missing or extra:
        raise ValueError(f'{label} coverage mismatch: missing={sorted(missing)} extra={sorted(extra)}')
    return owners


def audit(token_job, support_job, base, vae, require_compiled):
    token, support = load(token_job / 'progress.json'), load(support_job / 'progress.json')
    lock = load(ANIMA / 'source_lock.json')['models']
    verify_file(base, lock['base'])
    verify_file(vae, lock['vae'])
    sources = token['identity']['sources']
    if (not sources.get('source_verified') or sources.get('base') != lock['base'] or
            sources.get('turbo_lora') != lock['turbo_lora'] or token['identity']['interval'] != [0, 28] or
            token['identity']['source_sha256'] != source_hashes() or
            support['identity']['source_sha256'] != hashes() or
            support['identity']['sources'] != sources or support['identity']['vae_source'] != lock['vae'] or
            support['identity']['token_identity'] != token['identity']):
        raise ValueError('requires one locked full Base+Turbo token/support recipe')
    expected_token = {f'b{index:02d}-{kind}' for index in range(28) for kind in ('qkv', 'post')}
    support_jobs = jobs()
    if (set(token['graphs']) != expected_token or
            set(support['graphs']) != {job['key'] for job in support_jobs}):
        raise ValueError('requires all 56 token and 80 support CPU exports')
    if require_compiled and (token['status'] != 'token_graph_batch_compiled' or token.get('graph_count') != 56 or
                             support['status'] != 'support_graph_batch_compiled' or support.get('graph_count') != 80):
        raise ValueError('both complete offline compilation batches are required')
    assignments, vae_assignments, records = {}, {}, []

    def accepted_cpu(root, row):
        cpu = owned_file(root, row['cpu'])
        if digest(cpu / 'report.json') != row['cpu_report_sha256']:
            raise ValueError('accepted CPU report changed')
        return cpu

    def compiled_record(root, row, cpu, verify, graph_name):
        if 'compiled' not in row:
            if require_compiled:
                raise ValueError('missing compiled context')
            return {}
        compiled = owned_file(root, row['compiled'])
        if digest(compiled / 'report.json') != row['compiled_report_sha256']:
            raise ValueError('accepted compiler report changed')
        report = verify(compiled, cpu)
        binary = compiled / 'host/context' / (graph_name + '.bin')
        if report['context_bytes'] != binary.stat().st_size or report['context_sha256'] != row['context_sha256']:
            raise ValueError('accepted context identity changed')
        metadata = load(compiled / 'metadata.json')['info']['graphs'][0]['info']
        return dict(context=str(binary.relative_to(root)), context_sha256=report['context_sha256'],
                    context_bytes=binary.stat().st_size, compiled_report_sha256=digest(compiled / 'report.json'),
                    metadata=str((compiled / 'metadata.json').relative_to(root)),
                    metadata_sha256=digest(compiled / 'metadata.json'),
                    inputs={v['info']['name']: v['info']['dimensions'] for v in metadata['graphInputs']},
                    outputs={v['info']['name']: v['info']['dimensions'] for v in metadata['graphOutputs']})

    for key in sorted(expected_token):
        block, kind = int(key[1:3]), key[4:]
        row = token['graphs'][key]
        cpu = accepted_cpu(token_job, row)
        report = verify_token_cpu(cpu, kind, block, sources)
        names = QKV_NAMES if kind == 'qkv' else TokenPost.names
        if kind == 'post' and report['learned_tensors'] != list(names):
            raise ValueError('post weight ownership changed')
        assignments[key] = [f'net.blocks.{block}.' + name for name in names]
        records.append(dict(key=key, family='token', kind=kind, block=block, graph='anima_token_' + kind,
                            cpu_report_sha256=digest(cpu / 'report.json'),
                            **compiled_record(token_job, row, cpu,
                                lambda directory, export: verify_token_compiled(directory, export, kind, block, sources),
                                'anima_token_' + kind)))
    for job in support_jobs:
        key, aux = job['key'], job['family'] == 'aux'
        row = support['graphs'][key]
        cpu = accepted_cpu(support_job, row)
        report = verify_support_cpu(cpu, job, sources, lock['vae'])
        if aux:
            names = list(selected_names(job['kind']))
            if report['learned_tensors'] != names:
                raise ValueError('auxiliary weight ownership changed')
            assignments[key] = ([f"net.blocks.{job['block']}." + name for name in names]
                                if job['block'] is not None else names)
        else:
            vae_assignments[key] = report['learned_tensors']
        graph_name = 'anima_aux_' + job['kind'] if aux else 'anima_vae_local'
        records.append(dict(key=key, family=job['family'], kind=job['kind'], graph=graph_name,
                            cpu_report_sha256=digest(cpu / 'report.json'),
                            **compiled_record(support_job, row, cpu,
                                lambda directory, export: verify_support_compiled(directory, export, job, sources), graph_name)))
    dit_tensors = read_safetensors(base)['tensors']
    vae_tensors = read_safetensors(vae)['tensors']
    dit_expected = {name for name in dit_tensors if not name.startswith('net.llm_adapter.')}
    vae_expected = {name for name in vae_tensors if name.startswith(('decoder.', 'conv2.')) and '.time_conv.' not in name}
    owners = unique_owners(assignments, dit_expected, 'DiT')
    vae_owners = unique_owners(vae_assignments, vae_expected, 'VAE')
    if len(owners) != 567 or len(vae_owners) != 104:
        raise ValueError('locked learned-tensor count changed')
    return dict(status='flexible_offline_graphs_verified' if require_compiled else 'flexible_cpu_graphs_verified',
                graph_count=len(records), compiled_graph_count=sum('context' in row for row in records),
                sources=sources, vae_source=lock['vae'], dit_weight_owners=owners, vae_weight_owners=vae_owners,
                excluded_tensors=dict(text_adapter=sorted(set(dit_tensors) - owners.keys()),
                                      unused_vae=sorted(set(vae_tensors) - vae_owners.keys())),
                graphs=records, device_executed=False, production_import_verified=False,
                limits=['Text adapter is supplied by the separately locked clip component; no new conversion claim.',
                        'VAE first-frame decode omits encoder and temporal-cache convolution weights.',
                        'Offline ownership and IO proof does not establish mobile full-chain quality or performance.'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('token-job', 'support-job', 'base', 'vae', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--require-compiled', action='store_true')
    args = parser.parse_args()
    if args.output.exists():
        raise ValueError('audit output must be new')
    report = audit(args.token_job.resolve(), args.support_job.resolve(), args.base, args.vae, args.require_compiled)
    report['auditor_sha256'] = digest(Path(__file__))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open('x', encoding='utf8', newline='\n') as stream:
        json.dump(report, stream, indent=2, allow_nan=False)
        stream.write('\n')
    print(json.dumps({key: report[key] for key in ('status', 'graph_count', 'compiled_graph_count')}), flush=True)


if __name__ == '__main__':
    main()
