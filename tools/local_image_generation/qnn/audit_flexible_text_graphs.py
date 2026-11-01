"""核验36个自有文本图、两份BF16 embedding与完整428个文本学习张量的唯一归属。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from audit_flexible_graphs import load, owned_file, unique_owners
from build_flexible_text_graphs import hashes, jobs, verify_cpu, verify_compiled
from compile_windows import digest
from flexible_text_math import selected_names, ANIMA
from anima_toolchain import read_safetensors, verify_file


def audit_text(text_job, support_job, base, encoder, require_compiled):
    state, support = load(text_job / 'progress.json'), load(support_job / 'progress.json')
    lock = load(ANIMA / 'source_lock.json')['models']
    verify_file(base, lock['base'])
    verify_file(encoder, lock['text_encoder'])
    sources = support['identity']['sources']
    if (sources.get('base') != lock['base'] or sources.get('turbo_lora') != lock['turbo_lora'] or
            state['identity']['sources'] != sources or state['identity']['text_encoder'] != lock['text_encoder'] or
            state['identity']['support_identity'] != support['identity'] or
            state['identity']['source_sha256'] != hashes() or
            set(state['graphs']) != {job['key'] for job in jobs()}):
        raise ValueError('requires the matching complete text CPU graph set and source recipe')
    if require_compiled and (state['status'] != 'text_graph_batch_compiled' or state.get('graph_count') != 36):
        raise ValueError('requires all 36 offline text contexts')
    base_header, qwen_header = read_safetensors(base), read_safetensors(encoder)
    adapter, qwen, records = {}, {}, []
    for job in jobs():
        row = state['graphs'][job['key']]
        cpu = owned_file(text_job, row['cpu'])
        if digest(cpu / 'report.json') != row['cpu_report_sha256']:
            raise ValueError('accepted text CPU report changed')
        export = verify_cpu(cpu, job, sources, lock['text_encoder'])
        names = selected_names(qwen_header if job['kind'].startswith('qwen') else base_header,
                               job['kind'], job['index'])
        if export['learned_tensors'] != names:
            raise ValueError('text learned tensor selection changed')
        (qwen if job['kind'].startswith('qwen') else adapter)[job['key']] = names
        record = dict(key=job['key'], family='text', kind=job['kind'], index=job['index'],
                      graph='anima_text_' + job['kind'], cpu_report_sha256=digest(cpu / 'report.json'))
        if 'compiled' in row:
            directory = owned_file(text_job, row['compiled'])
            if digest(directory / 'report.json') != row['compiled_report_sha256']:
                raise ValueError('accepted text compiler report changed')
            report = verify_compiled(directory, cpu, job)
            binary = directory / 'host/context' / (record['graph'] + '.bin')
            metadata = load(directory / 'metadata.json')['info']['graphs'][0]['info']
            record.update(context=str(binary.relative_to(text_job)), context_sha256=report['context_sha256'],
                          context_bytes=binary.stat().st_size, metadata=str((directory / 'metadata.json').relative_to(text_job)),
                          metadata_sha256=digest(directory / 'metadata.json'), compiled_report_sha256=digest(directory / 'report.json'),
                          inputs={v['info']['name']: v['info']['dimensions'] for v in metadata['graphInputs']},
                          outputs={v['info']['name']: v['info']['dimensions'] for v in metadata['graphOutputs']})
        elif require_compiled:
            raise ValueError('missing text context')
        records.append(record)
    expected_embeddings = {'token_emb.bin': ('model.embed_tokens.weight', 151936 * 1024 * 2),
                           'adapter_emb.bin': ('net.llm_adapter.embed.weight', 32128 * 1024 * 2)}
    if set(state['embeddings']) != set(expected_embeddings):
        raise ValueError('exact BF16 embedding set required')
    for name, (tensor, size) in expected_embeddings.items():
        row, path = state['embeddings'][name], owned_file(text_job, name)
        if (row['source_tensor'] != tensor or row['dtype'] != 'BF16' or row['bytes'] != size or
                path.stat().st_size != size or digest(path) != row['sha256']):
            raise ValueError('verified BF16 embedding identity mismatch')
    qwen['token_emb.bin'] = ['model.embed_tokens.weight']
    adapter['adapter_emb.bin'] = ['net.llm_adapter.embed.weight']
    qwen_owners = unique_owners(qwen, qwen_header['tensors'], 'Qwen')
    adapter_owners = unique_owners(adapter, {name for name in base_header['tensors'] if name.startswith('net.llm_adapter.')}, 'Adapter')
    if len(qwen_owners) != 310 or len(adapter_owners) != 118:
        raise ValueError('locked text tensor coverage changed')
    return dict(status='flexible_text_offline_graphs_verified' if require_compiled else 'flexible_text_cpu_graphs_verified',
                graph_count=36, compiled_graph_count=sum('context' in row for row in records), sources=sources,
                text_encoder=lock['text_encoder'], qwen_weight_owners=qwen_owners, adapter_weight_owners=adapter_owners,
                graphs=records, embeddings=state['embeddings'], device_executed=False,
                limits=['Source, IO and ownership proof only; full mobile text numerical and prompt semantics remain separate.'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('text-job', 'support-job', 'base', 'text-encoder', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--require-compiled', action='store_true')
    args = parser.parse_args()
    if args.output.exists():
        raise ValueError('text audit output must be new')
    report = audit_text(args.text_job.resolve(), args.support_job.resolve(), args.base, args.text_encoder, args.require_compiled)
    report['auditor_sha256'] = digest(Path(__file__))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open('x', encoding='utf8', newline='\n') as stream:
        json.dump(report, stream, indent=2, allow_nan=False); stream.write('\n')
    print(json.dumps({name: report[name] for name in ('status', 'graph_count', 'compiled_graph_count')}), flush=True)


if __name__ == '__main__':
    main()
