"""顺序编译已验证的 VAE 局部执行图，核对来源、真实 IO 和设备架构。"""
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


def validate_metadata(metadata, source):
    info = metadata['info']
    if (info['socModel'] != 87 or info['backendId'] != 6 or
            info['contextMetadata']['info']['dspArch'] != 81 or len(info['graphs']) != 1):
        raise ValueError('requires one SM8850/v81 graph')
    graph = info['graphs'][0]['info']
    if graph['graphName'] != 'anima_vae_local':
        raise ValueError('VAE graph name mismatch')
    expected = {'graphInputs': {'feature': source['input_shape'], 'valid_mask': source['mask_shape']},
                'graphOutputs': {'out_feature': source['output_shape']}}
    for field, tensors in expected.items():
        actual = [row['info'] for row in graph[field]]
        if (len(actual) != len(tensors) or
                {row['name']: row['dimensions'] for row in actual} != tensors or
                any(row['dataType'] != 'QNN_DATATYPE_FLOAT_32' for row in actual)):
            raise ValueError('actual VAE context IO mismatch: ' + field)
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
    report = json.loads((probe / 'report.json').read_text(encoding='utf8'))
    if (output.exists() or report['status'] != 'vae_local_host_verified' or
            digest(probe / 'anima_vae_local.onnx') != report['onnx_sha256'] or
            any(digest(tools / name) != value for name, value in report['source_sha256'].items())):
        raise ValueError('requires new output and current verified VAE export')
    audit = json.loads((sdk / 'source-audit.json').read_text(encoding='utf8'))
    files = {row['path']: row['sha256'] for row in audit['files']}
    required = ('bin/x86_64-windows-msvc/qnn-onnx-converter',
                'bin/x86_64-windows-msvc/qnn-context-binary-utility.exe')
    if audit['archive_sha256'] != ARCHIVE_SHA256 or any(digest(sdk / name) != files[name] for name in required):
        raise ValueError('fixed SDK identity mismatch')
    if shutil.disk_usage(output.parent).free < 22 * 1024**3:
        raise ValueError('requires 2GiB stage allowance plus 20GiB protected free space')
    output.mkdir()
    env = dict(os.environ)
    env.update(QNN_SDK_ROOT=str(sdk), QAIRT_SDK_ROOT=str(sdk), PYTHONPATH=str(sdk / 'lib/python'))
    env['PATH'] = str(sdk / 'lib/x86_64-windows-msvc') + os.pathsep + env['PATH']
    commands = [
        ('convert', [*sdk_onnx_command(args.sdk_python, sdk / required[0]), '--input_network', probe / 'anima_vae_local.onnx',
                     '--output_path', output / 'qnn/anima_vae_local.cpp', '--float_bitwidth', '16',
                     '--preserve_io', '--input_layout', 'feature', 'NCHW', '--input_layout', 'valid_mask', 'NCHW'], env),
        ('compile', [sys.executable, '-B', tools / 'compile_windows.py', '--sdk', sdk,
                     '--model', output / 'qnn/anima_vae_local.cpp', '--visual-studio', args.visual_studio,
                     '--output', output / 'host', '--htp-timeout-seconds', str(args.htp_timeout_seconds)], None),
        ('metadata', [sdk / required[1], '--context_binary', output / 'host/context/anima_vae_local.bin',
                      '--json_file', output / 'metadata.json'], env),
    ]
    started = time.perf_counter()
    for stage, command, environment in commands:
        print(stage, flush=True)
        with (output / (stage + '.log')).open('xb') as log:
            subprocess.run([str(value) for value in command], cwd=root, env=environment,
                           stdout=log, stderr=subprocess.STDOUT, check=True)
    spill = validate_metadata(json.loads((output / 'metadata.json').read_text(encoding='utf8')), report)
    # 避免导出物在编译期间被替换后，仍沿用原 CPU 核验结论。
    if (digest(probe / 'report.json') != cpu_report_hash or
            digest(probe / 'anima_vae_local.onnx') != report['onnx_sha256'] or
            any(digest(tools / name) != value for name, value in report['source_sha256'].items())):
        raise ValueError('verified export changed during compilation')
    binary = output / 'host/context/anima_vae_local.bin'
    result = {'status': 'vae_local_offline_compiled', 'context_bytes': binary.stat().st_size,
              'context_sha256': digest(binary), 'spill_fill_bytes': spill,
              'metadata_sha256': digest(output / 'metadata.json'), 'cpu_report_sha256': cpu_report_hash,
              'compiler_sha256': digest(Path(__file__)), 'seconds': time.perf_counter() - started,
              'device_executed': False}
    (output / 'report.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print(json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
