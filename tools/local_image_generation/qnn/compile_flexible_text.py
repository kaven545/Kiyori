"""编译来源已核验的单个文本阶段，严格检查SM8850/v81及实际FP32 IO。"""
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
from flexible_text_math import contract


ROOT = Path(__file__).resolve().parents[3]


def validate_metadata(metadata, kind):
    info = metadata['info']
    if (info['socModel'] != 87 or info['backendId'] != 6 or
            info['contextMetadata']['info']['dspArch'] != 81 or len(info['graphs']) != 1):
        raise ValueError('text requires exactly one SM8850/v81 graph')
    graph = info['graphs'][0]['info']
    if graph['graphName'] != 'anima_text_' + kind:
        raise ValueError('text graph name mismatch')
    for field, expected in zip(('graphInputs', 'graphOutputs'), contract(kind), strict=True):
        rows = [tensor['info'] for tensor in graph[field]]
        if (len(rows) != len(expected) or {row['name']: row['dimensions'] for row in rows} != expected or
                any(row['dataType'] != 'QNN_DATATYPE_FLOAT_32' for row in rows)):
            raise ValueError('text IO contract mismatch: ' + field)
    return graph['graphBlobInfo']['info']['spillFillBufferSize']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('probe', 'sdk', 'sdk-python', 'visual-studio', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--convert-only', action='store_true', help='Validate converter lowering while another HTP job is active')
    args = parser.parse_args()
    probe, sdk = args.probe.resolve(), args.sdk.resolve()
    report = json.loads((probe / 'report.json').read_text(encoding='utf8'))
    checksum = digest(probe / 'report.json')
    kind = report['kind']
    stem = 'anima_text_' + kind
    inputs, outputs = contract(kind)
    if (args.output.exists() or report['status'] != 'flexible_text_host_verified' or
            report['input_shapes'] != inputs or report['output_shapes'] != outputs):
        raise ValueError('requires a new output and verified CPU text stage')
    def guard():
        if (digest(probe / 'report.json') != checksum or digest(probe / (stem + '.onnx')) != report['onnx_sha256'] or
                any(digest(ROOT / name) != expected for name, expected in report['source_sha256'].items())):
            raise ValueError('verified text source changed')
    guard()
    audit = json.loads((sdk / 'source-audit.json').read_text(encoding='utf8'))
    files = {row['path']: row['sha256'] for row in audit['files']}
    converter = 'bin/x86_64-windows-msvc/qnn-onnx-converter'
    utility = 'bin/x86_64-windows-msvc/qnn-context-binary-utility.exe'
    if audit['archive_sha256'] != ARCHIVE_SHA256 or any(digest(sdk / name) != files[name] for name in (converter, utility)):
        raise ValueError('fixed official SDK identity changed')
    if shutil.disk_usage(args.output.parent).free < 26 * 1024**3:
        raise ValueError('requires 6GiB stage allowance plus 20GiB protected space')
    args.output.mkdir()
    environment = dict(os.environ, QNN_SDK_ROOT=str(sdk), QAIRT_SDK_ROOT=str(sdk), PYTHONPATH=str(sdk / 'lib/python'))
    environment['PATH'] = str(sdk / 'lib/x86_64-windows-msvc') + os.pathsep + environment['PATH']
    here = Path(__file__).resolve().parent
    source_hashes = {name: digest(here / name) for name in ('compile_flexible_text.py', 'compile_windows.py')}
    layouts = [item for name in inputs for item in ('--input_layout', name, 'NONTRIVIAL')]
    commands = [
        ('convert', [*sdk_onnx_command(args.sdk_python, sdk / converter), '--input_network', probe / (stem + '.onnx'),
                     '--output_path', args.output / 'qnn' / (stem + '.cpp'), '--float_bitwidth', '16', '--preserve_io', *layouts], environment),
        ('compile', [sys.executable, '-B', here / 'compile_windows.py', '--sdk', sdk,
                     '--model', args.output / 'qnn' / (stem + '.cpp'), '--visual-studio', args.visual_studio,
                     '--output', args.output / 'host', '--htp-timeout-seconds', '600'], None),
        ('metadata', [sdk / utility, '--context_binary', args.output / 'host/context' / (stem + '.bin'),
                      '--json_file', args.output / 'metadata.json'], environment)]
    started = time.perf_counter()
    for stage, command, env in commands:
        print(stage, flush=True)
        with (args.output / (stage + '.log')).open('xb') as log:
            subprocess.run([str(value) for value in command], cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT, check=True)
        if args.convert_only:
            guard()
            if source_hashes != {name: digest(here / name) for name in source_hashes}:
                raise ValueError('text converter source changed')
            cpp = args.output / 'qnn' / (stem + '.cpp')
            result = dict(status='flexible_text_converted', kind=kind, index=report['index'],
                          cpu_report_sha256=checksum, source_sha256=source_hashes,
                          generated={path.name: digest(path) for path in (cpp, cpp.with_suffix('.bin'))},
                          htp_compiled=False, device_executed=False)
            (args.output / 'conversion.json').write_text(json.dumps(result, indent=2)+'\n', encoding='utf8')
            print(json.dumps(result), flush=True)
            return
    spill = validate_metadata(json.loads((args.output / 'metadata.json').read_text(encoding='utf8')), kind)
    guard()
    if source_hashes != {name: digest(here / name) for name in source_hashes}:
        raise ValueError('text compiler source changed during execution')
    binary = args.output / 'host/context' / (stem + '.bin')
    result = dict(status='flexible_text_offline_compiled', kind=kind, index=report['index'], sources=report['sources'],
                  context_bytes=binary.stat().st_size, context_sha256=digest(binary), spill_fill_bytes=spill,
                  metadata_sha256=digest(args.output / 'metadata.json'), cpu_report_sha256=checksum,
                  source_sha256=source_hashes, seconds=time.perf_counter() - started, device_executed=False)
    (args.output / 'report.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print(json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
