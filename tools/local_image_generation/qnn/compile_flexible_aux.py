"""编译来源已核验的统一画布辅助图，拒绝实际设备/IO与导出合同不符的context。"""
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
from export_flexible_aux import contract


def validate_metadata(metadata, kind):
    info = metadata['info']
    if (info['socModel'] != 87 or info['backendId'] != 6 or
            info['contextMetadata']['info']['dspArch'] != 81 or len(info['graphs']) != 1):
        raise ValueError('requires one SM8850/v81 graph')
    graph = info['graphs'][0]['info']
    if graph['graphName'] != 'anima_aux_' + kind:
        raise ValueError('auxiliary graph name mismatch')
    for field, expected in zip(('graphInputs', 'graphOutputs'), contract(kind), strict=True):
        tensors = [row['info'] for row in graph[field]]
        if (len(tensors) != len(expected) or
                {row['name']: row['dimensions'] for row in tensors} != expected or
                any(row['dataType'] != 'QNN_DATATYPE_FLOAT_32' for row in tensors)):
            raise ValueError('actual auxiliary IO mismatch: ' + field)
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
    source_hash = digest(probe / 'report.json')
    report = json.loads((probe / 'report.json').read_text(encoding='utf8'))
    kind = report['kind']
    stem = 'anima_aux_' + kind
    if (report['status'] != 'flexible_aux_host_verified' or output.exists() or
            (report['input_shapes'], report['output_shapes']) != contract(kind)):
        raise ValueError('requires new output and a verified auxiliary graph')
    def verify_source():
        if (digest(probe / 'report.json') != source_hash or
                digest(probe / (stem + '.onnx')) != report['onnx_sha256'] or
                any(digest(tools / name) != checksum for name, checksum in report['source_sha256'].items())):
            raise ValueError('verified auxiliary export identity changed')
    verify_source()
    audit = json.loads((sdk / 'source-audit.json').read_text(encoding='utf8'))
    files = {row['path']: row['sha256'] for row in audit['files']}
    converter, utility = ('bin/x86_64-windows-msvc/qnn-onnx-converter',
                          'bin/x86_64-windows-msvc/qnn-context-binary-utility.exe')
    if (audit['archive_sha256'] != ARCHIVE_SHA256 or
            any(digest(sdk / name) != files[name] for name in (converter, utility))):
        raise ValueError('fixed QAIRT SDK identity mismatch')
    if shutil.disk_usage(output.parent).free < 26 * 1024**3:
        raise ValueError('requires 6GiB stage allowance plus 20GiB protected space')
    output.mkdir()
    env = dict(os.environ)
    env.update(QNN_SDK_ROOT=str(sdk), QAIRT_SDK_ROOT=str(sdk), PYTHONPATH=str(sdk / 'lib/python'))
    env['PATH'] = str(sdk / 'lib/x86_64-windows-msvc') + os.pathsep + env['PATH']
    layouts = [item for name in contract(kind)[0] for item in ('--input_layout', name, 'NONTRIVIAL')]
    commands = [
        ('convert', [*sdk_onnx_command(args.sdk_python, sdk / converter), '--input_network', probe / (stem + '.onnx'),
                     '--output_path', output / 'qnn' / (stem + '.cpp'), '--float_bitwidth', '16',
                     '--preserve_io', *layouts], env),
        ('compile', [sys.executable, '-B', tools / 'compile_windows.py', '--sdk', sdk,
                     '--model', output / 'qnn' / (stem + '.cpp'), '--visual-studio', args.visual_studio,
                     '--output', output / 'host', '--htp-timeout-seconds', str(args.htp_timeout_seconds)], None),
        ('metadata', [sdk / utility, '--context_binary', output / 'host/context' / (stem + '.bin'),
                      '--json_file', output / 'metadata.json'], env)]
    hashes = {name: digest(tools / name) for name in ('compile_flexible_aux.py', 'compile_windows.py')}
    started = time.perf_counter()
    for name, command, environment in commands:
        print(name, flush=True)
        with (output / (name + '.log')).open('xb') as stream:
            subprocess.run([str(value) for value in command], cwd=root, env=environment,
                           stdout=stream, stderr=subprocess.STDOUT, check=True)
    spill = validate_metadata(json.loads((output / 'metadata.json').read_text(encoding='utf8')), kind)
    verify_source()
    if hashes != {name: digest(tools / name) for name in hashes}:
        raise ValueError('compiler sources changed during execution')
    binary = output / 'host/context' / (stem + '.bin')
    result = dict(status='flexible_aux_offline_compiled', kind=kind, block=report['block'], sources=report['sources'],
                  context_bytes=binary.stat().st_size, context_sha256=digest(binary), spill_fill_bytes=spill,
                  metadata_sha256=digest(output / 'metadata.json'), cpu_report_sha256=source_hash,
                  source_sha256=hashes, seconds=time.perf_counter() - started, device_executed=False)
    (output / 'report.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print(json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
