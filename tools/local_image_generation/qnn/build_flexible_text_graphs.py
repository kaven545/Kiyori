"""制作匹配原始来源的36个文本图；CPU导出后等待支持图完成，保持单一HTP编译器。"""
from __future__ import annotations

import argparse
import json
import msvcrt
from pathlib import Path
import shutil
import subprocess
import sys
import time

from build_flexible_token_graphs import source_hashes, next_attempt, write_state
from compile_flexible_text import validate_metadata
from compile_windows import digest
from flexible_text_math import ANIMA
from anima_toolchain import read_safetensors, verify_file
from model_recipe import add_recipe_arguments, load_recipe


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]


def jobs():
    return ([dict(key=f'text-qwen-{index:02d}', kind='qwen', index=index) for index in range(28)] +
            [dict(key='text-qwen-final', kind='qwen_final', index=None)] +
            [dict(key=f'text-adapter-{index:02d}', kind='adapter', index=index) for index in range(6)] +
            [dict(key='text-adapter-final', kind='adapter_final', index=None)])


def hashes():
    return source_hashes() | {str((HERE / name).relative_to(ROOT)).replace('\\', '/'): digest(HERE / name)
                             for name in ('build_flexible_text_graphs.py', 'flexible_text_math.py',
                                          'export_flexible_text.py', 'compile_flexible_text.py')}


def verify_cpu(path, job, sources, encoder):
    report = json.loads((path / 'report.json').read_text(encoding='utf8'))
    expected = dict(text_encoder=encoder) if job['kind'].startswith('qwen') else sources
    if (report['status'] != 'flexible_text_host_verified' or report['kind'] != job['kind'] or
            report['index'] != job['index'] or report['sources'] != expected or report['residual_scale'] != 128 or
            digest(path / ('anima_text_' + job['kind'] + '.onnx')) != report['onnx_sha256'] or
            any(digest(ROOT / name) != checksum for name, checksum in report['source_sha256'].items())):
        raise ValueError('verified CPU text identity changed: ' + job['key'])
    return report


def verify_compiled(path, cpu, job):
    export = json.loads((cpu / 'report.json').read_text(encoding='utf8'))
    report = json.loads((path / 'report.json').read_text(encoding='utf8'))
    binary = path / 'host/context' / ('anima_text_' + job['kind'] + '.bin')
    if (report['status'] != 'flexible_text_offline_compiled' or report['kind'] != job['kind'] or
            report['index'] != job['index'] or report['sources'] != export['sources'] or
            report['cpu_report_sha256'] != digest(cpu / 'report.json') or
            report['context_sha256'] != digest(binary) or report['context_bytes'] != binary.stat().st_size or
            report['metadata_sha256'] != digest(path / 'metadata.json')):
        raise ValueError('compiled text identity changed: ' + job['key'])
    validate_metadata(json.loads((path / 'metadata.json').read_text(encoding='utf8')), job['kind'])
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    for name in ('text-encoder', 'sdk', 'sdk-python', 'visual-studio', 'support-job', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--resume', action='store_true')
    args = parser.parse_args()
    output = args.output.resolve()
    if output.exists() and not args.resume:
        raise ValueError('existing text job requires --resume')
    lock = json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8'))
    recipe = load_recipe(args, lock, distilled=True)
    verify_file(args.text_encoder, lock['models']['text_encoder'])
    support_job = args.support_job.resolve()
    dependency = json.loads((support_job / 'progress.json').read_text(encoding='utf8'))
    if dependency['identity']['sources'] != recipe.sources:
        raise ValueError('matching support source recipe required')
    identity = dict(sources=recipe.sources, text_encoder=lock['models']['text_encoder'], source_sha256=hashes(),
                    support_identity=dependency['identity'], support_job=str(support_job), jobs=jobs(),
                    sdk_audit_sha256=digest(args.sdk / 'source-audit.json'))
    output.mkdir(parents=True, exist_ok=True)
    with (output / 'job.lock').open('a+b') as handle:
        handle.seek(0)
        if not handle.read(1):
            handle.write(b'0'); handle.flush()
        handle.seek(0)
        msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
        state_path = output / 'progress.json'
        state = json.loads(state_path.read_text(encoding='utf8')) if state_path.exists() else dict(identity=identity, graphs={})
        if state['identity'] != identity:
            raise ValueError('text resume source identity changed')
        def guard():
            if hashes() != identity['source_sha256']:
                raise ValueError('text source changed during job')
            if shutil.disk_usage(output).free < 26 * 1024**3:
                raise ValueError('requires 6GiB stage allowance plus 20GiB protected space')
        def run(command, log):
            with log.open('xb') as stream:
                subprocess.run([str(value) for value in command], cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT, check=True)
            guard()
        try:
            # 两份embedding按锁定BF16原样保存，避免沿用旧组件中的不明文本配方或按FP16误读。
            for key, source, header, name in [('token_emb.bin', args.text_encoder, read_safetensors(args.text_encoder), 'model.embed_tokens.weight'),
                                               ('adapter_emb.bin', recipe.path, recipe.header, 'net.llm_adapter.embed.weight')]:
                guard()
                row = header['tensors'][name]
                expected = row['shape'][0] * row['shape'][1] * 2
                path = output / key
                if row['dtype'] != 'BF16':
                    raise ValueError('locked embedding dtype changed')
                if key not in state.setdefault('embeddings', {}):
                    with source.open('rb') as reader, path.open('xb') as writer:
                        reader.seek(row['file_offset'])
                        left = expected
                        while left:
                            chunk = reader.read(min(left, 1024**2))
                            if not chunk:
                                raise ValueError('truncated embedding input')
                            writer.write(chunk); left -= len(chunk)
                    state['embeddings'][key] = dict(bytes=expected, sha256=digest(path), dtype='BF16', source_tensor=name)
                    write_state(state_path, state)
                if path.stat().st_size != expected or digest(path) != state['embeddings'][key]['sha256']:
                    raise ValueError('accepted embedding changed')
            recipe_args = ['--base', args.base.resolve()] if args.base else ['--turbo', args.turbo.resolve()]
            if args.lora:
                recipe_args += ['--lora', args.lora.resolve()]
            for job in jobs():
                guard()
                parent = output / job['key']; parent.mkdir(exist_ok=True)
                row = state['graphs'].setdefault(job['key'], {})
                if 'cpu' not in row:
                    cpu = next_attempt(parent, 'cpu')
                    command = [sys.executable, '-B', HERE / 'export_flexible_text.py', '--kind', job['kind'], '--output', cpu]
                    command += (['--text-encoder', args.text_encoder.resolve()] if job['kind'].startswith('qwen') else recipe_args)
                    if job['index'] is not None:
                        command += ['--index', job['index']]
                    print(job['key'] + ' export', flush=True)
                    run(command, parent / (cpu.name + '.log'))
                    verify_cpu(cpu, job, recipe.sources, lock['models']['text_encoder'])
                    row.update(cpu=str(cpu.relative_to(output)), cpu_report_sha256=digest(cpu / 'report.json'))
                cpu = output / row['cpu']
                if digest(cpu / 'report.json') != row['cpu_report_sha256']:
                    raise ValueError('accepted CPU report changed')
                verify_cpu(cpu, job, recipe.sources, lock['models']['text_encoder'])
                state['status'] = 'exporting_text_graphs'; write_state(state_path, state)
            state['status'] = 'waiting_for_support_job'; write_state(state_path, state)
            deadline = time.monotonic() + 8 * 3600
            while True:
                guard()
                dependency = json.loads((support_job / 'progress.json').read_text(encoding='utf8'))
                if dependency['identity'] != identity['support_identity']:
                    raise ValueError('support dependency identity changed')
                if dependency['status'] == 'support_graph_batch_compiled' and dependency.get('graph_count') == 80:
                    break
                if dependency['status'] not in ('exporting_support_graphs', 'waiting_for_token_job', 'compiling_support_graphs') or time.monotonic() > deadline:
                    raise ValueError('support dependency stopped or deadline exceeded')
                time.sleep(10)
            for job in jobs():
                guard()
                row, parent = state['graphs'][job['key']], output / job['key']
                cpu = output / row['cpu']
                verify_cpu(cpu, job, recipe.sources, lock['models']['text_encoder'])
                if 'compiled' not in row:
                    compiled = next_attempt(parent, 'htp')
                    print(job['key'] + ' compile', flush=True)
                    run([sys.executable, '-B', HERE / 'compile_flexible_text.py', '--probe', cpu,
                         '--sdk', args.sdk.resolve(), '--sdk-python', args.sdk_python.resolve(),
                         '--visual-studio', args.visual_studio.resolve(), '--output', compiled], parent / (compiled.name + '.log'))
                    report = verify_compiled(compiled, cpu, job)
                    row.update(compiled=str(compiled.relative_to(output)), compiled_report_sha256=digest(compiled / 'report.json'),
                               context_sha256=report['context_sha256'], context_bytes=report['context_bytes'])
                if digest(output / row['compiled'] / 'report.json') != row['compiled_report_sha256']:
                    raise ValueError('accepted compiled report changed')
                verify_compiled(output / row['compiled'], cpu, job)
                state['status'] = 'compiling_text_graphs'; write_state(state_path, state)
            state.update(status='text_graph_batch_compiled', graph_count=36, complete_model=False, device_executed=False)
            write_state(state_path, state)
        except BaseException as error:
            state.update(status='text_graph_batch_stopped', error=str(error)); write_state(state_path, state)
            raise


if __name__ == '__main__':
    main()
