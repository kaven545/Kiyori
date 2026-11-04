"""导出单个可复用全局query图并独立对照ONNX CPU；不导出完整模型。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper
from onnx.reference import ReferenceEvaluator
import torch

from compile_windows import digest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "anima"))
from anima_toolchain import REFERENCE_TORCH_VERSION
from flexible_attention import AttentionPartialTile, AttentionTile, validate_inputs
from flexible_canvas import KEY_CAPACITIES


def model(capacity: int, query_tile: int, heads: int = 16, dimension: int = 128,
          kv_half: bool = False, partial: bool = False, flat_heads: bool = False):
    def tensor(name, dtype, shape):
        return helper.make_tensor_value_info(name, dtype, shape)
    kv_dtype = TensorProto.FLOAT16 if kv_half else TensorProto.FLOAT
    # rank3把固定batch=1合入head轴，保留相同内存顺序和全局语义；
    # 用于探查转换器为rank4插入的大score NCHW/NHWC转换，不自动改变生产接口。
    query_shape = [heads, query_tile, dimension] if flat_heads else [1, heads, query_tile, dimension]
    key_shape = [heads, capacity, dimension] if flat_heads else [1, heads, capacity, dimension]
    mask_shape = [1, 1, capacity] if flat_heads else [1, 1, 1, capacity]
    inputs = [tensor('query', TensorProto.FLOAT, query_shape), tensor('key', kv_dtype, key_shape),
              tensor('value', kv_dtype, key_shape), tensor('valid_keys', TensorProto.BOOL, mask_shape)]
    # 半精度KV只改变缓存/传输格式，独立ONNX CPU计算仍显式为FP32；
    # HTP的内部舍入和Cast消除必须另行实测，不能从CPU结果推断。
    nodes = ([helper.make_node('Cast', ['key'], ['key_math'], to=TensorProto.FLOAT),
              helper.make_node('Cast', ['value'], ['value_math'], to=TensorProto.FLOAT)] if kv_half else [])
    key_name, value_name = ('key_math', 'value_math') if kv_half else ('key', 'value')
    nodes += [helper.make_node('Mul', ['query', 'scale'], ['scaled_query']),
             helper.make_node('Transpose', [key_name], ['transposed_key'], perm=[0, 2, 1] if flat_heads else [0, 1, 3, 2]),
             helper.make_node('MatMul', ['scaled_query', 'transposed_key'], ['scores']),
             helper.make_node('Where', ['valid_keys', 'scores', 'excluded'], ['masked_scores']),
             helper.make_node('Softmax', ['masked_scores'], ['probability'], axis=-1),
             helper.make_node('MatMul', ['probability', value_name], ['out_attention'])]
    # 标量排除值避免导出一份[heads,queries,keys]的大常量。
    initializers = [numpy_helper.from_array(np.array(dimension ** -.5, dtype=np.float32), 'scale'),
                    numpy_helper.from_array(np.array(-np.inf, dtype=np.float32), 'excluded')]
    outputs = [tensor('out_attention', TensorProto.FLOAT, query_shape)]
    if partial:
        nodes += [helper.make_node('ReduceMax', ['masked_scores'], ['block_max'], axes=[-1], keepdims=1),
                  helper.make_node('ReduceMax', ['probability'], ['peak_probability'], axes=[-1], keepdims=1),
                  helper.make_node('Reciprocal', ['peak_probability'], ['block_sum'])]
        stat_shape = [heads, query_tile, 1] if flat_heads else [1, heads, query_tile, 1]
        outputs += [tensor(name, TensorProto.FLOAT, stat_shape) for name in ('block_max', 'block_sum')]
    graph = helper.make_graph(nodes, 'anima_attention_tile', inputs, outputs, initializers)
    result = helper.make_model(graph, opset_imports=[helper.make_opsetid('', 17)], ir_version=10)
    onnx.checker.check_model(result, full_check=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--capacity', type=int, choices=(*KEY_CAPACITIES, 32768, 65536), default=16384)
    parser.add_argument('--query-tile', type=int, choices=(32, 64, 128, 256), default=128)
    parser.add_argument('--vae', action='store_true', help='Probe official VAE middle attention: one head, dimension 384')
    parser.add_argument('--kv-half', action='store_true', help='Explicit half KV transport experiment; not a production precision change')
    parser.add_argument('--partial', action='store_true', help='Output one key-block statistics for global online merge')
    parser.add_argument('--flat-heads', action='store_true', help='Explicit rank3 layout experiment; not production IO')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if (args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION or (not args.vae and args.capacity > 16384)
            or (args.partial and args.capacity > 8192)):
        raise ValueError('requires new output and pinned project Torch')
    args.output.mkdir(parents=True)
    source_paths = [Path(__file__), Path(__file__).with_name('flexible_attention.py'),
                    Path(__file__).with_name('flexible_canvas.py')]
    before = {p.name: digest(p) for p in source_paths}
    torch.set_num_threads(8)
    path = args.output / 'anima_attention_tile.onnx'
    heads, dimension = (1, 384) if args.vae else (16, 128)
    onnx.save(model(args.capacity, args.query_tile, heads, dimension, args.kv_half, args.partial, args.flat_heads), path)
    session = ReferenceEvaluator(str(path))
    generator = torch.Generator().manual_seed(735)
    records = []
    with torch.inference_mode():
        for valid_count in (1, args.capacity - 1, args.capacity):
            query = torch.randn(1, heads, args.query_tile, dimension, generator=generator)
            key, value = [torch.randn(1, heads, args.capacity, dimension, generator=generator) for _ in range(2)]
            if args.kv_half:
                key, value = key.half(), value.half()
            # 对抗尾部无效K/V，证明排除语义实际生效；所有输入仍有限。
            key[:, :, valid_count:] = 1000.; value[:, :, valid_count:] = -1000.
            mask = (torch.arange(args.capacity) < valid_count).reshape(1, 1, 1, args.capacity)
            validate_inputs(query, key.float(), value.float(), mask)
            expected = torch.nn.functional.scaled_dot_product_attention(
                query, key[:, :, :valid_count].float(), value[:, :, :valid_count].float())
            actual_torch = AttentionTile()(query, key.float(), value.float(), mask)
            started = time.perf_counter()
            results = session.run(None, {name: (tensor.squeeze(0) if args.flat_heads else tensor).numpy() for name, tensor in
                zip(('query', 'key', 'value', 'valid_keys'), (query, key, value, mask))})
            if args.flat_heads:
                results = [array[None] for array in results]
            actual = torch.from_numpy(results[0])
            seconds = time.perf_counter() - started
            torch.testing.assert_close(actual, expected, rtol=1e-4, atol=1e-5)
            torch.testing.assert_close(actual_torch, expected, rtol=1e-4, atol=1e-5)
            if args.partial:
                maximum, total, mean = AttentionPartialTile()(query, key.float(), value.float(), mask)
                for value_onnx, value_torch in zip(results, (mean, maximum, total)):
                    torch.testing.assert_close(torch.from_numpy(value_onnx), value_torch, rtol=1e-4, atol=1e-5)
            records.append({'valid_keys': valid_count, 'max_abs_error': float((actual - expected).abs().max()),
                            'onnx_cpu_seconds': seconds})
    if before != {p.name: digest(p) for p in source_paths}:
        raise ValueError('probe sources changed during execution')
    report = {'status': 'attention_tile_onnx_cpu_verified', 'source_sha256': before,
              'capacity': args.capacity, 'query_tile': args.query_tile, 'heads': heads, 'dimension': dimension,
              'kv_io_dtype': 'float16' if args.kv_half else 'float32',
              'partial_key_block': args.partial,
              'flat_heads': args.flat_heads,
              'onnx_sha256': digest(path), 'onnx_bytes': path.stat().st_size,
              'torch_version': torch.__version__, 'onnx_version': onnx.__version__,
              'onnx_cpu_evaluator': 'onnx.reference.ReferenceEvaluator', 'records': records,
              'qnn_executed': False, 'device_executed': False,
              'limits': ['Synthetic QKV tests one query tile, not a complete diffusion or VAE model.',
                         'Inf is an intentional masked-logit sentinel, not an input or final output.',
                         'Partial-key mode requires global FP32 online merge and must not be treated as independent local attention.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8')
    print(json.dumps(report, allow_nan=False))


if __name__ == '__main__':
    main()
