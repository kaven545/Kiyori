"""编译已对照的 token 局部 QKV/后处理图，严格核对真实 IO 与来源。"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

from compile_windows import digest
from sdk_onnx_converter import sdk_onnx_command
from prepare_sdk import ARCHIVE_SHA256


def expected_io(kind):
    if kind == 'qkv':
        return ({'hidden': [1, 512, 2048], 'shift': [1, 1, 2048], 'scale': [1, 1, 2048],
                 'cosine': [1, 512, 1, 64], 'sine': [1, 512, 1, 64]},
                {name: [1, 16, 512, 128] for name in ('query', 'key', 'value')})
    names = ('hidden', 'self_attention', 'self_gate', 'cross_shift', 'cross_scale', 'cross_gate',
             'text_key', 'text_value', 'mlp_shift', 'mlp_scale', 'mlp_gate')
    inputs = {name: [1, 512, 2048] if name == 'hidden' else
              [1, 16, 512, 128] if name in ('self_attention', 'text_key', 'text_value') else [1, 1, 2048]
              for name in names}
    return inputs, {'out_hidden': [1, 512, 2048]}


def validate_metadata(metadata, kind):
    info = metadata['info']
    if (info['socModel'] != 87 or info['backendId'] != 6 or
            info['contextMetadata']['info']['dspArch'] != 81 or len(info['graphs']) != 1):
        raise ValueError('requires one SM8850/v81 graph')
    graph = info['graphs'][0]['info']
    if graph['graphName'] != 'anima_token_' + kind:
        raise ValueError('token graph name mismatch')
    for field, expected in zip(('graphInputs', 'graphOutputs'), expected_io(kind)):
        tensors = [row['info'] for row in graph[field]]
        if (len(tensors) != len(expected) or
                {row['name']: row['dimensions'] for row in tensors} != expected or
                any(row['dataType'] != 'QNN_DATATYPE_FLOAT_32' for row in tensors)):
            raise ValueError('actual token IO mismatch: ' + field)
    return graph['graphBlobInfo']['info']['spillFillBufferSize']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('probe', 'sdk', 'sdk-python', 'visual-studio', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--htp-timeout-seconds', type=int, default=600)
    args = parser.parse_args()
    if args.htp_timeout_seconds < 1:
        raise ValueError('HTP timeout must be positive')
    root, tools = Path(__file__).resolve().parents[3], Path(__file__).resolve().parent
    probe, sdk, output = args.probe.resolve(), args.sdk.resolve(), args.output.resolve()
    cpu_report_hash = digest(probe / 'report.json')
    source = json.loads((probe / 'report.json').read_text(encoding='utf8'))
    kinds = {'token_qkv_host_verified': 'qkv', 'token_post_host_verified': 'post'}
    kind = kinds.get(source['status'])
    if kind is None or output.exists() or source['token_tile'] != 512 or source['block'] not in range(28):
        raise ValueError('requires new output and a verified token graph')
    stem = 'anima_token_' + kind
    def verify_source():
        if (digest(probe / 'report.json') != cpu_report_hash or
                digest(probe / (stem + '.onnx')) != source['onnx_sha256'] or
                any(digest(tools / name) != checksum for name, checksum in source['source_sha256'].items())):
            raise ValueError('verified token export identity changed')
    verify_source()
    audit = json.loads((sdk / 'source-audit.json').read_text(encoding='utf8'))
    files = {row['path']: row['sha256'] for row in audit['files']}
    converter, utility = ('bin/x86_64-windows-msvc/qnn-onnx-converter',
                          'bin/x86_64-windows-msvc/qnn-context-binary-utility.exe')
    if (audit['archive_sha256'] != ARCHIVE_SHA256 or
            any(digest(sdk / name) != files[name] for name in (converter, utility))):
        raise ValueError('fixed QAIRT SDK identity mismatch')
    if shutil.disk_usage(output.parent).free < 26 * 1024**3:
        raise ValueError('requires 6GiB stage allowance plus 20GiB protected free space')
    output.mkdir()
    env = dict(os.environ)
    env.update(QNN_SDK_ROOT=str(sdk), QAIRT_SDK_ROOT=str(sdk), PYTHONPATH=str(sdk / 'lib/python'))
    env['PATH'] = str(sdk / 'lib/x86_64-windows-msvc') + os.pathsep + env['PATH']
    layout = [value for name in expected_io(kind)[0] for value in ('--input_layout', name, 'NONTRIVIAL')] if kind == 'post' else []
    commands = [
        ('convert', [*sdk_onnx_command(args.sdk_python, sdk / converter), '--input_network', probe / (stem + '.onnx'),
                     '--output_path', output / 'qnn' / (stem + '.cpp'), '--float_bitwidth', '16',
                     '--preserve_io', *layout], env),
        ('compile', [sys.executable, '-B', tools / 'compile_windows.py', '--sdk', sdk,
                     '--model', output / 'qnn' / (stem + '.cpp'), '--visual-studio', args.visual_studio,
                     '--output', output / 'host', '--htp-timeout-seconds', str(args.htp_timeout_seconds)], None),
        ('metadata', [sdk / utility, '--context_binary', output / 'host/context' / (stem + '.bin'),
                      '--json_file', output / 'metadata.json'], env)]
    compiler_hash = digest(Path(__file__))
    started = time.perf_counter()
    for name, command, environment in commands:
        print(name, flush=True)
        with (output / (name + '.log')).open('xb') as stream:
            subprocess.run([str(value) for value in command], cwd=root, env=environment,
                           stdout=stream, stderr=subprocess.STDOUT, check=True)
    spill = validate_metadata(json.loads((output / 'metadata.json').read_text(encoding='utf8')), kind)
    verify_source()
    if digest(Path(__file__)) != compiler_hash:
        raise ValueError('compiler source changed during execution')
    binary = output / 'host/context' / (stem + '.bin')
    report = dict(status='token_' + kind + '_offline_compiled', block=source['block'], sources=source['sources'],
                  context_bytes=binary.stat().st_size, context_sha256=digest(binary), spill_fill_bytes=spill,
                  metadata_sha256=digest(output / 'metadata.json'), cpu_report_sha256=cpu_report_hash,
                  compiler_sha256=compiler_hash, seconds=time.perf_counter() - started, device_executed=False,
                  limits=['One token-local graph only; no complete model, import or sampling acceptance.'])
    (output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')
    print(json.dumps(report), flush=True)


if __name__ == '__main__':
    main()
