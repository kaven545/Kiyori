"""核实来源后顺序编译一个无学习权重的注意力资源探针，不启动完整模型。"""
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


def validate_metadata(metadata, report):
    info = metadata['info']
    if (info['socModel'] != 87 or info['backendId'] != 6 or
            info['contextMetadata']['info']['dspArch'] != 81 or len(info['graphs']) != 1):
        raise ValueError('probe requires exactly one SM8850/v81 graph')
    graph = info['graphs'][0]['info']
    if graph['graphName'] != 'anima_attention_tile':
        raise ValueError('probe graph name mismatch')
    heads, dimension, cap, query = (report[name] for name in ('heads', 'dimension', 'capacity', 'query_tile'))
    half = report['kv_io_dtype'] == 'float16'
    kv_dtype = 'QNN_DATATYPE_FLOAT_16' if half else 'QNN_DATATYPE_FLOAT_32'
    expected = {
        'graphInputs': {'query': ([1, heads, query, dimension], 'QNN_DATATYPE_FLOAT_32'),
                        'key': ([1, heads, cap, dimension], kv_dtype),
                        'value': ([1, heads, cap, dimension], kv_dtype),
                        'valid_keys': ([1, 1, 1, cap], 'QNN_DATATYPE_BOOL_8')},
        'graphOutputs': {'out_attention': ([1, heads, query, dimension], 'QNN_DATATYPE_FLOAT_32')},
    }
    if report.get('partial_key_block'):
        expected['graphOutputs'].update({name: ([1, heads, query, 1], 'QNN_DATATYPE_FLOAT_32')
                                         for name in ('block_max', 'block_sum')})
    if report.get('flat_heads'):
        expected = {field: {name: (shape[1:], dtype) for name, (shape, dtype) in tensors.items()}
                    for field, tensors in expected.items()}
    if report.get('operator') == 'gqa_spatial_query_reindex':
        fp32 = 'QNN_DATATYPE_FLOAT_32'
        expected = {
            'graphInputs': {'query': ([1, 1, heads * query * dimension], fp32),
                            **{name: ([1, 1, heads * dimension], fp32) for name in ('key', 'value')},
                            **{name: ([1, heads, cap - 1, dimension], fp32)
                               for name in ('past_key', 'past_value')},
                            'seqlens_k': ([1], 'QNN_DATATYPE_INT_32'),
                            'total_sequence_length': ([], 'QNN_DATATYPE_INT_32')},
            'graphOutputs': {'out_attention': ([1, 1, heads * query * dimension], fp32)},
        }
        if report.get('cache_outputs'):
            expected['graphOutputs'].update({name: ([1, heads, cap, dimension], fp32)
                                             for name in ('present_key', 'present_value')})
    for field, tensors in expected.items():
        actual = [row['info'] for row in graph[field]]
        if (len(actual) != len(tensors) or
                {row['name']: (row['dimensions'], row['dataType']) for row in actual} != tensors):
            raise ValueError('actual context IO mismatch: ' + field)
    return graph['graphBlobInfo']['info']['spillFillBufferSize']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--probe', type=Path, required=True)
    parser.add_argument('--sdk', type=Path, required=True)
    parser.add_argument('--sdk-python', type=Path, required=True)
    parser.add_argument('--visual-studio', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--htp-timeout-seconds', type=int, default=600)
    parser.add_argument('--nontrivial-layout', action='store_true',
                        help='Keep attention axes as NONTRIVIAL instead of image layout conversion')
    args = parser.parse_args()
    if args.htp_timeout_seconds < 1:
        raise ValueError('HTP probe timeout must be positive')
    root, tools = Path(__file__).resolve().parents[3], Path(__file__).resolve().parent
    output, probe, sdk = args.output.resolve(), args.probe.resolve(), args.sdk.resolve()
    report = json.loads((probe / 'report.json').read_text(encoding='utf-8'))
    if (output.exists() or report['status'] != 'attention_tile_onnx_cpu_verified' or
            report['onnx_sha256'] != digest(probe / 'anima_attention_tile.onnx') or
            any(digest(tools / name) != value for name, value in report['source_sha256'].items())):
        raise ValueError('new output and current verified CPU probe required')
    source = json.loads((sdk / 'source-audit.json').read_text(encoding='utf-8'))
    source_files = {row['path']: row['sha256'] for row in source['files']}
    if source['archive_sha256'] != ARCHIVE_SHA256:
        raise ValueError('fixed SDK source mismatch')
    required = ('bin/x86_64-windows-msvc/qnn-onnx-converter',
                'bin/x86_64-windows-msvc/qnn-context-binary-utility.exe')
    if any(digest(sdk / name) != source_files[name] for name in required):
        raise ValueError('SDK tool identity mismatch')
    # 单图无学习权重探针的制作配额；不把这个小探针配额套到完整DiT。
    if shutil.disk_usage(output.parent).free < 22 * 1024**3:
        raise ValueError('probe needs 2GiB stage allowance plus 20GiB protected free space')
    output.mkdir()
    env = dict(os.environ)
    env.update({'QNN_SDK_ROOT': str(sdk), 'QAIRT_SDK_ROOT': str(sdk), 'PYTHONPATH': str(sdk / 'lib/python')})
    env['PATH'] = str(sdk / 'lib/x86_64-windows-msvc') + os.pathsep + env['PATH']
    # head/query/key不是图像的channel/height/width。显式声明轴没有空间布局，
    # 避免转换器在MatMul与Where之间反复搬运整份score；仍须核对实际IO与真机数值。
    input_names = (('query', 'key', 'value', 'past_key', 'past_value', 'seqlens_k', 'total_sequence_length')
                   if report.get('operator') == 'gqa_spatial_query_reindex'
                   else ('query', 'key', 'value', 'valid_keys'))
    layout = ([item for name in input_names
               for item in ('--input_layout', name, 'NONTRIVIAL')] if args.nontrivial_layout else [])
    commands = [
        ('convert', [*sdk_onnx_command(args.sdk_python, sdk / required[0]), '--input_network',
            probe / 'anima_attention_tile.onnx', '--output_path', output / 'qnn/anima_attention_tile.cpp',
            '--float_bitwidth', '16', '--preserve_io', *layout], env),
        ('compile', [sys.executable, '-B', tools / 'compile_windows.py', '--sdk', sdk,
            '--model', output / 'qnn/anima_attention_tile.cpp', '--visual-studio', args.visual_studio.resolve(),
            '--output', output / 'host', '--htp-timeout-seconds', args.htp_timeout_seconds,
            *(['--no-constants'] if report.get('operator') == 'gqa_spatial_query_reindex' else [])], None),
        ('metadata', [sdk / required[1], '--context_binary', output / 'host/context/anima_attention_tile.bin',
            '--json_file', output / 'metadata.json'], env),
    ]
    started = time.perf_counter()
    try:
        for name, command, environment in commands:
            print(name, flush=True)
            with (output / (name + '.log')).open('xb') as log:
                subprocess.run([str(arg) for arg in command], cwd=root, env=environment,
                               stdout=log, stderr=subprocess.STDOUT, check=True)
        metadata = json.loads((output / 'metadata.json').read_text(encoding='utf-8'))
        spill = validate_metadata(metadata, report)
        context = output / 'host/context/anima_attention_tile.bin'
        result = {'status': 'attention_tile_offline_compiled', 'cpu_report_sha256': digest(probe / 'report.json'),
                  'sdk_archive_sha256': ARCHIVE_SHA256, 'source_sha256': digest(Path(__file__)),
                  'capacity': report['capacity'], 'query_tile': report['query_tile'], 'heads': report['heads'],
                  'dimension': report['dimension'], 'kv_io_dtype': report['kv_io_dtype'],
                  'partial_key_block': report.get('partial_key_block', False),
                  'flat_heads': report.get('flat_heads', False),
                  'nontrivial_layout': args.nontrivial_layout,
                  'operator': report.get('operator', 'global_attention_matmul'),
                  'cache_outputs': report.get('cache_outputs', False),
                  'spill_fill_bytes': spill, 'context_bytes': context.stat().st_size,
                  'context_sha256': digest(context), 'metadata_sha256': digest(output / 'metadata.json'),
                  'seconds': time.perf_counter() - started, 'device_executed': False,
                  'limits': ['Offline compilation and exact IO verification only; no target numerical or performance result.',
                             'Excludes learned projections, other layers, VAE convolution and driver allocations.']}
        (output / 'report.json').write_text(json.dumps(result, indent=2, allow_nan=False) + '\n', encoding='utf-8')
        print(json.dumps(result, allow_nan=False), flush=True)
    except Exception as error:
        # 失败保留原始日志和受控输出；不能写成功报告或悄悄换配方重试。
        (output / 'failure.json').write_text(json.dumps({'status': 'failed', 'type': type(error).__name__,
            'seconds': time.perf_counter() - started, 'device_executed': False}) + '\n', encoding='utf-8')
        raise


if __name__ == '__main__':
    main()
