"""可恢复地逐图制作28层的局部QKV/后处理，不将局部图批次冒充完整模型包。"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import msvcrt
import os
from pathlib import Path
import shutil
import subprocess
import sys

from compile_windows import digest
from compile_token_probe import validate_metadata
from export_global_block import ANIMA
from model_recipe import add_recipe_arguments, load_recipe


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
GRAPH_SOURCES = ('export_token_probe.py', 'export_token_post_probe.py', 'export_global_block.py',
                 'fp16_math.py', 'half_bmm_reference.py', 'compile_windows.py', 'compile_token_probe.py',
                 'build_flexible_token_graphs.py')


def source_hashes():
    files = [HERE / name for name in GRAPH_SOURCES] + sorted(ANIMA.glob('*.py')) + [ANIMA / 'source_lock.json']
    return {str(path.relative_to(ROOT)).replace('\\', '/'): digest(path) for path in files}


def write_state(path, state):
    temporary = path.with_suffix('.tmp')
    with temporary.open('w', encoding='utf8', newline='\n') as stream:
        json.dump(state, stream, indent=2, allow_nan=False)
        stream.write('\n')
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(temporary, path)


def next_attempt(parent, stage):
    for index in range(1000):
        candidate = parent / f'{stage}-{index:03d}'
        if not candidate.exists():
            return candidate
    raise ValueError('too many preserved attempts')


def verify_cpu(directory, kind, block, sources):
    report = json.loads((directory / 'report.json').read_text(encoding='utf8'))
    if (report['status'] != f'token_{kind}_host_verified' or report['block'] != block or
            report['sources'] != sources or report['token_tile'] != 512 or
            digest(directory / f'anima_token_{kind}.onnx') != report['onnx_sha256'] or
            any(digest(HERE / name) != checksum for name, checksum in report['source_sha256'].items())):
        raise ValueError('CPU graph identity mismatch')
    return report


def verify_compiled(directory, cpu, kind, block, sources):
    report = json.loads((directory / 'report.json').read_text(encoding='utf8'))
    if (report['status'] != f'token_{kind}_offline_compiled' or report['block'] != block or
            report['sources'] != sources or digest(cpu / 'report.json') != report['cpu_report_sha256'] or
            digest(directory / f'host/context/anima_token_{kind}.bin') != report['context_sha256'] or
            digest(directory / 'metadata.json') != report['metadata_sha256']):
        raise ValueError('compiled graph identity mismatch')
    validate_metadata(json.loads((directory / 'metadata.json').read_text(encoding='utf8')), kind)
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    for name in ('sdk', 'sdk-python', 'visual-studio', 'output'):
        parser.add_argument('--' + name, required=True, type=Path)
    parser.add_argument('--start-block', type=int, default=0)
    parser.add_argument('--stop-block', type=int, default=28)
    parser.add_argument('--resume', action='store_true')
    args = parser.parse_args()
    if not 0 <= args.start_block < args.stop_block <= 28:
        raise ValueError('requires a nonempty block interval in 0..28')
    output = args.output.resolve()
    if output.exists() and not args.resume:
        raise ValueError('existing job requires explicit --resume')
    output.mkdir(parents=True, exist_ok=True)
    # OS文件锁随进程关闭而释放；异常退出不留下需要猜测PID的过期锁。
    with (output / 'job.lock').open('a+b') as lock:
        lock.seek(0)
        if not lock.read(1):
            lock.write(b'0')
            lock.flush()
        lock.seek(0)
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        recipe = load_recipe(args, json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8')), distilled=True)
        hashes = source_hashes()
        identity = dict(schema=1, sources=recipe.sources, source_sha256=hashes,
                        sdk_audit_sha256=digest(args.sdk / 'source-audit.json'),
                        interval=[args.start_block, args.stop_block], token_tile=512)
        state_path = output / 'progress.json'
        if state_path.exists():
            state = json.loads(state_path.read_text(encoding='utf8'))
            if state['identity'] != identity:
                raise ValueError('resume identity changed; preserve this job and start a new one')
        else:
            state = dict(status='building_token_graphs', identity=identity, graphs={})
        recipe_args = ['--base', str(args.base.resolve())] if args.base else ['--turbo', str(args.turbo.resolve())]
        if args.lora:
            recipe_args += ['--lora', str(args.lora.resolve())]
        write_state(state_path, state)
        try:
            for block in range(args.start_block, args.stop_block):
                for kind in ('qkv', 'post'):
                    if source_hashes() != hashes:
                        raise ValueError('graph source changed while job was running')
                    if shutil.disk_usage(output).free < 26 * 1024**3:
                        raise ValueError('requires 6GiB next-stage allowance plus 20GiB protected space')
                    key = f'b{block:02d}-{kind}'
                    parent = output / key
                    parent.mkdir(exist_ok=True)
                    row = state['graphs'].setdefault(key, {})
                    if 'cpu' in row:
                        cpu = output / row['cpu']
                        if digest(cpu / 'report.json') != row['cpu_report_sha256']:
                            raise ValueError('accepted CPU report changed')
                    else:
                        cpu = next_attempt(parent, 'cpu')
                        exporter = 'export_token_probe.py' if kind == 'qkv' else 'export_token_post_probe.py'
                        command = [sys.executable, '-B', HERE / exporter, *recipe_args,
                                   '--block', str(block), '--output', cpu]
                        print(f'{key} export', flush=True)
                        with (parent / (cpu.name + '.log')).open('xb') as stream:
                            subprocess.run([str(x) for x in command], cwd=ROOT, stdout=stream,
                                           stderr=subprocess.STDOUT, check=True)
                        verify_cpu(cpu, kind, block, recipe.sources)
                        row.update(cpu=str(cpu.relative_to(output)), cpu_report_sha256=digest(cpu / 'report.json'))
                        write_state(state_path, state)
                    verify_cpu(cpu, kind, block, recipe.sources)
                    if 'compiled' in row:
                        compiled = output / row['compiled']
                        if digest(compiled / 'report.json') != row['compiled_report_sha256']:
                            raise ValueError('accepted compiled report changed')
                    else:
                        compiled = next_attempt(parent, 'htp')
                        command = [sys.executable, '-B', HERE / 'compile_token_probe.py', '--probe', cpu,
                                   '--sdk', args.sdk.resolve(), '--sdk-python', args.sdk_python.resolve(),
                                   '--visual-studio', args.visual_studio.resolve(), '--output', compiled]
                        print(f'{key} compile', flush=True)
                        with (parent / (compiled.name + '.log')).open('xb') as stream:
                            subprocess.run([str(x) for x in command], cwd=ROOT, stdout=stream,
                                           stderr=subprocess.STDOUT, check=True)
                        report = verify_compiled(compiled, cpu, kind, block, recipe.sources)
                        row.update(compiled=str(compiled.relative_to(output)),
                                   compiled_report_sha256=digest(compiled / 'report.json'),
                                   context_sha256=report['context_sha256'], context_bytes=report['context_bytes'])
                    verify_compiled(compiled, cpu, kind, block, recipe.sources)
                    if source_hashes() != hashes:
                        raise ValueError('graph source changed during stage execution')
                    state.update(status='building_token_graphs', updated_at=datetime.now(timezone.utc).isoformat())
                    write_state(state_path, state)
                    print(json.dumps(dict(graph=key, status='compiled', context_bytes=row['context_bytes'])), flush=True)
            state.update(status='token_graph_batch_compiled', complete_model=False, device_executed=False,
                         graph_count=len(state['graphs']))
            write_state(state_path, state)
            print(json.dumps(dict(status=state['status'], graph_count=state['graph_count'], complete_model=False)), flush=True)
        except BaseException as error:
            state.update(status='token_graph_batch_stopped', error=str(error),
                         updated_at=datetime.now(timezone.utc).isoformat())
            write_state(state_path, state)
            raise


if __name__ == '__main__':
    main()
