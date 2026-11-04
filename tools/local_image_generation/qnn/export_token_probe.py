"""真实权重token局部QKV探针：运行时RoPE，不绑定横竖比例，不是完整模型。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import onnx
import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from block_reference import load_block, rotate_split_half
from dit_reference import image_rope
from model_recipe import add_recipe_arguments, load_recipe
from anima_toolchain import REFERENCE_TORCH_VERSION, sha256
from fp16_math import stable_layer_norm, stable_rms_norm


class TokenQkv(torch.nn.Module):
    def __init__(self, weights):
        super().__init__()
        for name in ('q_proj.weight', 'k_proj.weight', 'v_proj.weight', 'q_norm.weight', 'k_norm.weight'):
            self.register_buffer(name.replace('.', '__'), weights['self_attn.' + name])

    def forward(self, hidden, shift, scale, cosine, sine):
        value = stable_layer_norm(hidden) * (1 + scale) + shift
        q = F.linear(value, self.q_proj__weight).reshape(1, hidden.shape[1], 16, 128)
        k = F.linear(value, self.k_proj__weight).reshape(1, hidden.shape[1], 16, 128)
        v = F.linear(value, self.v_proj__weight).reshape(1, hidden.shape[1], 16, 128)
        q = stable_rms_norm(q, self.q_norm__weight)
        k = stable_rms_norm(k, self.k_norm__weight)
        return (rotate_split_half(q, cosine, sine).transpose(1, 2),
                rotate_split_half(k, cosine, sine).transpose(1, 2), v.transpose(1, 2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument('--block', type=int, choices=range(28), default=0)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires new output and pinned project Torch')
    args.output.mkdir(parents=True)
    torch.set_num_threads(8)
    names = ('export_token_probe.py', 'fp16_math.py')
    before = {name: sha256(Path(__file__).with_name(name)) for name in names}
    recipe = load_recipe(args, json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf-8')), distilled=True)
    weights = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, args.block)
    module = TokenQkv(weights).eval()
    generator = torch.Generator().manual_seed(736)
    hidden = torch.randn(1, 512, 2048, generator=generator) * 1000
    shift, scale = [torch.randn(1, 1, 2048, generator=generator) for _ in range(2)]
    cosine, sine = image_rope(16, 32)
    with torch.inference_mode():
        actual = module(hidden, shift, scale, cosine, sine)
        normalized = F.layer_norm(hidden * 128, (2048,), eps=1e-6) * (1 + scale) + shift
        expected = []
        for name in ('q', 'k', 'v'):
            value = F.linear(normalized, weights[f'self_attn.{name}_proj.weight']).reshape(1, 512, 16, 128)
            if name in ('q', 'k'):
                value = F.rms_norm(value, (128,), weights[f'self_attn.{name}_norm.weight'], eps=1e-6)
                value = rotate_split_half(value, cosine, sine)
            expected.append(value.transpose(1, 2))
        errors = []
        for candidate, reference in zip(actual, expected):
            torch.testing.assert_close(candidate, reference, rtol=5e-4, atol=2e-5)
            errors.append(float((candidate - reference).abs().max()))
        path = args.output / 'anima_token_qkv.onnx'
        torch.onnx.export(module, (hidden, shift, scale, cosine, sine), str(path),
            input_names=['hidden', 'shift', 'scale', 'cosine', 'sine'], output_names=['query', 'key', 'value'],
            dynamo=False, opset_version=17)
    graph = onnx.load(path)
    onnx.checker.check_model(graph, full_check=True)
    if before != {name: sha256(Path(__file__).with_name(name)) for name in names}:
        raise ValueError('sources changed during token export')
    report = {'status': 'token_qkv_host_verified', 'sources': recipe.sources, 'block': args.block,
              'source_sha256': before, 'token_tile': 512, 'max_abs_errors': errors,
              'onnx_sha256': sha256(path), 'onnx_bytes': path.stat().st_size,
              'qnn_compiled': False, 'device_executed': False,
              'limits': ['Real weights with synthetic modulation and scaled hidden; not complete layer or diffusion.',
                         'FP32 Torch comparison and ONNX structural validation only; ONNX and HTP numerics remain separate.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8')
    print(json.dumps({'status': report['status'], 'onnx_bytes': report['onnx_bytes'], 'max_abs_errors': errors}))


if __name__ == '__main__':
    main()
