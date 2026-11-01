"""为统一模型制作59个辅助图和21个VAE局部图；等待权重队列结束后才串行HTP编译。"""
from __future__ import annotations

import argparse
import json
import msvcrt
from pathlib import Path
import shutil
import subprocess
import sys
import time

from build_flexible_token_graphs import next_attempt, source_hashes, write_state
from compile_windows import digest
from compile_flexible_aux import validate_metadata as validate_aux
from compile_vae_local_probe import validate_metadata as validate_vae
from export_global_block import ANIMA
from model_recipe import add_recipe_arguments, load_recipe
from anima_toolchain import verify_file


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SUPPORT_SOURCES = ('build_flexible_support_graphs.py', 'export_flexible_aux.py', 'compile_flexible_aux.py',
                   'export_vae_local_probe.py', 'export_vae_attention_local.py', 'compile_vae_local_probe.py')


def jobs():
    result = [dict(key='aux-' + kind, family='aux', kind=kind, block=None) for kind in ('input', 'time', 'finish')]
    for index in range(28):
        result.extend(dict(key=f'aux-b{index:02d}-{kind}', family='aux', kind=kind, block=index)
                      for kind in ('modulation', 'text'))
    stages = [('stem', ''), ('residual', 'decoder.middle.0'), ('attention_qkv', 'decoder.middle.1'),
              ('attention_post', 'decoder.middle.1'), ('residual', 'decoder.middle.2')]
    stages.extend(('upsample' if index in (3, 7, 11) else 'residual', f'decoder.upsamples.{index}')
                  for index in range(15))
    stages.append(('head', ''))
    result.extend(dict(key=f'vae-{index:02d}-{kind}', family='vae', kind=kind, prefix=prefix)
                  for index, (kind, prefix) in enumerate(stages))
    return result


def hashes():
    return source_hashes() | {str((HERE / name).relative_to(ROOT)).replace('\\', '/'): digest(HERE / name)
                             for name in SUPPORT_SOURCES}


def verify_cpu(path, job, sources, vae_source):
    report = json.loads((path / 'report.json').read_text(encoding='utf8'))
    aux = job['family'] == 'aux'
    stem = 'anima_aux_' + job['kind'] if aux else 'anima_vae_local'
    if (report['status'] != ('flexible_aux_host_verified' if aux else 'vae_local_host_verified') or
            report['kind'] != job['kind'] or
            (report['sources'] != sources or report['block'] != job['block'] if aux else
             report['vae_source'] != vae_source or report['prefix'] != job['prefix'] or report['core'] != 32) or
            digest(path / (stem + '.onnx')) != report['onnx_sha256'] or
            any(digest(HERE / name) != checksum for name, checksum in report['source_sha256'].items())):
        raise ValueError('support CPU identity mismatch: ' + job['key'])
    return report


def verify_compiled(path, cpu, job, sources):
    source = json.loads((cpu / 'report.json').read_text(encoding='utf8'))
    report = json.loads((path / 'report.json').read_text(encoding='utf8'))
    aux = job['family'] == 'aux'
    stem = 'anima_aux_' + job['kind'] if aux else 'anima_vae_local'
    if (report['status'] != ('flexible_aux_offline_compiled' if aux else 'vae_local_offline_compiled') or
            report['cpu_report_sha256'] != digest(cpu / 'report.json') or
            digest(path / ('host/context/' + stem + '.bin')) != report['context_sha256'] or
            digest(path / 'metadata.json') != report['metadata_sha256'] or
            (aux and (report['sources'] != sources or report['kind'] != job['kind'] or report['block'] != job['block']))):
        raise ValueError('support context identity mismatch: ' + job['key'])
    metadata = json.loads((path / 'metadata.json').read_text(encoding='utf8'))
    (validate_aux(metadata, job['kind']) if aux else validate_vae(metadata, source))
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    for name in ('vae', 'sdk', 'sdk-python', 'visual-studio', 'token-job', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--resume', action='store_true')
    args = parser.parse_args()
    output = args.output.resolve()
    if output.exists() and not args.resume:
        raise ValueError('existing support job requires --resume')
    lock = json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8'))
    recipe = load_recipe(args, lock, distilled=True)
    verify_file(args.vae, lock['models']['vae'])
    token_job = args.token_job.resolve()
    dependency = json.loads((token_job / 'progress.json').read_text(encoding='utf8'))
    if dependency['identity']['sources'] != recipe.sources or dependency['identity']['interval'] != [0, 28]:
        raise ValueError('requires the matching full token job')
    identity = dict(sources=recipe.sources, vae_source=lock['models']['vae'], source_sha256=hashes(),
                    token_job=str(token_job), token_identity=dependency['identity'],
                    sdk_audit_sha256=digest(args.sdk / 'source-audit.json'), jobs=jobs())
    output.mkdir(parents=True, exist_ok=True)
    with (output / 'job.lock').open('a+b') as job_lock:
        job_lock.seek(0)
        if not job_lock.read(1):
            job_lock.write(b'0'); job_lock.flush()
        job_lock.seek(0)
        msvcrt.locking(job_lock.fileno(), msvcrt.LK_NBLCK, 1)
        state_path = output / 'progress.json'
        state = json.loads(state_path.read_text(encoding='utf8')) if state_path.exists() else dict(identity=identity, graphs={})
        if state['identity'] != identity:
            raise ValueError('support resume identity changed')
        recipe_args = ['--base', str(args.base.resolve())] if args.base else ['--turbo', str(args.turbo.resolve())]
        if args.lora:
            recipe_args += ['--lora', str(args.lora.resolve())]
        def guard():
            if hashes() != identity['source_sha256']:
                raise ValueError('support source changed during job')
            if shutil.disk_usage(output).free < 26 * 1024**3:
                raise ValueError('requires 6GiB stage allowance plus 20GiB protected space')
        def run_stage(command, path, log):
            with log.open('xb') as stream:
                subprocess.run([str(value) for value in command], cwd=ROOT, stdout=stream,
                               stderr=subprocess.STDOUT, check=True)
            guard()
        try:
            # CPU导出与现有单一HTP队列独立；不同时启动第二个HTP编译器。
            for job in jobs():
                guard()
                key, aux = job['key'], job['family'] == 'aux'
                parent = output / key
                parent.mkdir(exist_ok=True)
                row = state['graphs'].setdefault(key, {})
                if 'cpu' not in row:
                    cpu = next_attempt(parent, 'cpu')
                    exporter = ('export_flexible_aux.py' if aux else 'export_vae_attention_local.py'
                                if job['kind'].startswith('attention_') else 'export_vae_local_probe.py')
                    command = [sys.executable, '-B', HERE / exporter, '--kind', job['kind'], '--output', cpu]
                    command += recipe_args if aux else ['--vae', args.vae.resolve(), '--core', '32']
                    if aux and job['block'] is not None:
                        command += ['--block', job['block']]
                    if not aux and not job['kind'].startswith('attention_'):
                        command += ['--prefix', job['prefix']]
                    print(key + ' export', flush=True)
                    run_stage(command, cpu, parent / (cpu.name + '.log'))
                    verify_cpu(cpu, job, recipe.sources, lock['models']['vae'])
                    row.update(cpu=str(cpu.relative_to(output)), cpu_report_sha256=digest(cpu / 'report.json'))
                cpu = output / row['cpu']
                if digest(cpu / 'report.json') != row['cpu_report_sha256']:
                    raise ValueError('accepted CPU report changed')
                verify_cpu(cpu, job, recipe.sources, lock['models']['vae'])
                state['status'] = 'exporting_support_graphs'
                write_state(state_path, state)
            state['status'] = 'waiting_for_token_job'
            write_state(state_path, state)
            print('support CPU exports complete; waiting for the single token HTP queue', flush=True)
            deadline = time.monotonic() + 8 * 3600
            while True:
                guard()
                dependency = json.loads((token_job / 'progress.json').read_text(encoding='utf8'))
                if dependency['identity'] != identity['token_identity']:
                    raise ValueError('token dependency identity changed')
                if dependency['status'] == 'token_graph_batch_compiled':
                    if dependency['graph_count'] != 56:
                        raise ValueError('full token dependency graph count mismatch')
                    break
                if dependency['status'] != 'building_token_graphs' or time.monotonic() > deadline:
                    raise ValueError('token dependency stopped or wait deadline exceeded')
                time.sleep(10)
            for job in jobs():
                guard()
                key, aux = job['key'], job['family'] == 'aux'
                row, parent = state['graphs'][key], output / key
                cpu = output / row['cpu']
                verify_cpu(cpu, job, recipe.sources, lock['models']['vae'])
                if 'compiled' not in row:
                    compiled = next_attempt(parent, 'htp')
                    command = [sys.executable, '-B', HERE / ('compile_flexible_aux.py' if aux else 'compile_vae_local_probe.py'),
                               '--probe', cpu, '--sdk', args.sdk.resolve(), '--sdk-python', args.sdk_python.resolve(),
                               '--visual-studio', args.visual_studio.resolve(), '--output', compiled]
                    print(key + ' compile', flush=True)
                    run_stage(command, compiled, parent / (compiled.name + '.log'))
                    report = verify_compiled(compiled, cpu, job, recipe.sources)
                    row.update(compiled=str(compiled.relative_to(output)), compiled_report_sha256=digest(compiled / 'report.json'),
                               context_sha256=report['context_sha256'], context_bytes=report['context_bytes'])
                compiled = output / row['compiled']
                if digest(compiled / 'report.json') != row['compiled_report_sha256']:
                    raise ValueError('accepted support compiled report changed')
                verify_compiled(compiled, cpu, job, recipe.sources)
                state['status'] = 'compiling_support_graphs'
                write_state(state_path, state)
                print(json.dumps(dict(graph=key, status='compiled', context_bytes=row['context_bytes'])), flush=True)
            state.update(status='support_graph_batch_compiled', graph_count=len(state['graphs']), complete_model=False,
                         device_executed=False)
            write_state(state_path, state)
        except BaseException as error:
            state.update(status='support_graph_batch_stopped', error=str(error))
            write_state(state_path, state)
            raise


if __name__ == '__main__':
    main()
