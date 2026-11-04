"""将空间query映射为共享KV的GQA头；独立参考成立后才导出单个融合探针。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

import numpy as np
import onnx
from onnx import TensorProto, helper
from onnx.reference import ReferenceEvaluator
from onnx.reference.op_run import OpRun
import torch

from compile_windows import digest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "anima"))
from anima_toolchain import REFERENCE_TORCH_VERSION
from flexible_canvas import KEY_CAPACITIES


class GroupQueryAttention(OpRun):
    """按公开GQA的S=1/cache合同实现ONNX参考，不模拟HTP数值或内核。"""
    op_domain = 'com.microsoft'

    def _run(self, query, key, value, past_key, past_value, seqlens_k, total_sequence_length,
             num_heads=None, kv_num_heads=None, do_rotary=0, scale=0.):
        if do_rotary or query.shape[:2] != (1, 1) or key.shape[:2] != (1, 1):
            raise ValueError('reference only supports pre-rotated single-sequence GQA')
        count = int(np.asarray(seqlens_k).reshape(-1)[0]) + 1
        if int(np.asarray(total_sequence_length).reshape(-1)[0]) != count or count < 1:
            raise ValueError('invalid active cache prefix')
        dimension = key.shape[-1] // kv_num_heads
        if num_heads % kv_num_heads or not 1 <= count <= past_key.shape[2] + 1:
            raise ValueError('invalid group or cache capacity')
        current_k, current_v = [tensor.reshape(1, kv_num_heads, 1, dimension) for tensor in (key, value)]
        keys = np.concatenate((past_key[:, :, :count - 1], current_k), axis=2)
        values = np.concatenate((past_value[:, :, :count - 1], current_v), axis=2)
        # 第g个执行头只访问floor(g/group_size)对应的KV头。全图query已在外部
        # 完成原二维RoPE；这里不把空间位置解释为语言序列或复用上一步图像缓存。
        queries = query.reshape(1, kv_num_heads, num_heads // kv_num_heads, dimension)
        scores = (queries * (scale or dimension ** -.5)) @ keys.swapaxes(-1, -2)
        probability = np.exp(scores - scores.max(axis=-1, keepdims=True))
        probability /= probability.sum(axis=-1, keepdims=True)
        present = []
        for cache, current in ((past_key, current_k), (past_value, current_v)):
            result = np.zeros((1, kv_num_heads, cache.shape[2] + 1, dimension), dtype=cache.dtype)
            result[:, :, :cache.shape[2]] = cache
            result[:, :, count - 1:count] = current
            present.append(result)
        return ((probability @ values).reshape(query.shape), *present)


def model(capacity, query_tile, heads=16, dimension=128):
    def tensor(name, dtype, shape):
        return helper.make_tensor_value_info(name, dtype, shape)
    inputs = [tensor('query', TensorProto.FLOAT, [1, 1, heads * query_tile * dimension]),
              *[tensor(name, TensorProto.FLOAT, [1, 1, heads * dimension]) for name in ('key', 'value')],
              *[tensor(name, TensorProto.FLOAT, [1, heads, capacity - 1, dimension])
                for name in ('past_key', 'past_value')],
              tensor('seqlens_k', TensorProto.INT32, [1]),
              tensor('total_sequence_length', TensorProto.INT32, [])]
    node = helper.make_node('GroupQueryAttention', [item.name for item in inputs],
                            ['out_attention', 'present_key', 'present_value'],
                            name='spatial_query_as_grouped_heads', domain='com.microsoft',
                            num_heads=heads * query_tile, kv_num_heads=heads, do_rotary=0,
                            scale=dimension ** -.5)
    graph = helper.make_graph([node], 'anima_attention_tile', inputs,
                             [tensor('out_attention', TensorProto.FLOAT, [1, 1, heads * query_tile * dimension]),
                              *[tensor(name, TensorProto.FLOAT, [1, heads, capacity, dimension])
                                for name in ('present_key', 'present_value')]])
    result = helper.make_model(graph, opset_imports=[helper.make_opsetid('', 17),
                                                    helper.make_opsetid('com.microsoft', 1)], ir_version=10)
    onnx.checker.check_model(result, full_check=True)
    return result


def inputs_for(query, key, value, count):
    if (query.ndim != 4 or key.ndim != 4 or key.shape != value.shape or
            key.shape[2] < 2 or not 1 <= count <= key.shape[2] or
            query.shape[:2] != key.shape[:2] or query.shape[0] != 1 or query.shape[-1] != key.shape[-1]):
        raise ValueError('invalid grouped spatial query input')
    heads, dimension = key.shape[1], key.shape[3]
    # 当前token承载最后一个有效key，cache只使用前count-1项；不会重复最后key，
    # 也不会把无效尾部算入全局softmax。cache物理容量固定，有效前缀由seqlens决定。
    return {'query': query.reshape(1, 1, -1),
            'key': key[:, :, count - 1].reshape(1, 1, heads * dimension),
            'value': value[:, :, count - 1].reshape(1, 1, heads * dimension),
            'past_key': key[:, :, :-1].copy(), 'past_value': value[:, :, :-1].copy(),
            'seqlens_k': np.array([count - 1], dtype=np.int32),
            'total_sequence_length': np.array(count, dtype=np.int32)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--capacity', type=int, choices=KEY_CAPACITIES, default=16384)
    parser.add_argument('--query-tile', type=int, choices=(1, 4, 8, 16, 32, 64, 128, 256), default=64)
    parser.add_argument('--vae', action='store_true')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires new output and pinned project Torch')
    args.output.mkdir(parents=True)
    before = {Path(__file__).name: digest(Path(__file__))}
    torch.set_num_threads(8)
    heads, dimension = (1, 384) if args.vae else (16, 128)
    path = args.output / 'anima_attention_tile.onnx'
    onnx.save(model(args.capacity, args.query_tile, heads, dimension), path)
    evaluator = ReferenceEvaluator(str(path), new_ops=[GroupQueryAttention])
    generator = np.random.default_rng(755)
    rows = []
    for count in (1, args.capacity - 1, args.capacity):
        query = generator.normal(size=(1, heads, args.query_tile, dimension)).astype(np.float32)
        key, value = [generator.normal(size=(1, heads, args.capacity, dimension)).astype(np.float32)
                      for _ in range(2)]
        key[:, :, count:] = 1000.; value[:, :, count:] = -1000.
        with torch.inference_mode():
            reference = torch.nn.functional.scaled_dot_product_attention(torch.from_numpy(query),
                torch.from_numpy(key[:, :, :count]), torch.from_numpy(value[:, :, :count])).numpy()
        actual = evaluator.run(None, inputs_for(query, key, value, count))[0].reshape(query.shape)
        np.testing.assert_allclose(actual, reference, rtol=2e-4, atol=2e-5)
        rows.append({'valid_keys': count, 'max_abs_error': float(np.max(np.abs(actual - reference)))})
    if before != {Path(__file__).name: digest(Path(__file__))}:
        raise ValueError('export source changed during verification')
    report = {'status': 'attention_tile_onnx_cpu_verified', 'operator': 'gqa_spatial_query_reindex',
              'source_sha256': before, 'capacity': args.capacity, 'query_tile': args.query_tile,
              'heads': heads, 'dimension': dimension, 'kv_io_dtype': 'float32', 'cache_outputs': True,
              'onnx_sha256': digest(path), 'onnx_bytes': path.stat().st_size,
              'records': rows, 'torch_version': torch.__version__, 'onnx_version': onnx.__version__,
              'device_executed': False, 'qnn_executed': False,
              'limits': ['Explicit custom ONNX GQA semantic reference, independently compared with Torch global SDPA.',
                         'Not Microsoft ORT execution, target GQA support or HTP numerical/performance evidence.',
                         'Original heads/coordinates/learned weights unchanged; only execution query-head indices regrouped.',
                         'Per-layer per-step image cache; never reuse a previous diffusion step.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8')
    print(json.dumps(report, allow_nan=False))


if __name__ == '__main__':
    main()
