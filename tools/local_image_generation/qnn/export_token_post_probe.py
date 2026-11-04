"""真实权重的token局部self输出/cross/MLP研究图；不导出完整模型。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import onnx
import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from block_reference import load_block
from model_recipe import add_recipe_arguments, load_recipe
from anima_toolchain import REFERENCE_TORCH_VERSION, sha256
from fp16_math import RESIDUAL_SCALE, stable_layer_norm, stable_rms_norm
from half_bmm_reference import HalfBmmWithFp32Accumulator


class TokenPost(torch.nn.Module):
    names = ('self_attn.output_proj.weight', 'cross_attn.q_proj.weight',
             'cross_attn.q_norm.weight', 'cross_attn.output_proj.weight',
             'mlp.layer1.weight', 'mlp.layer2.weight')

    def __init__(self, weights):
        super().__init__()
        for name in self.names:
            self.register_buffer(name.replace('.', '__'), weights[name])

    def linear(self, value, name):
        return F.linear(value, getattr(self, name.replace('.', '__') + '__weight'))

    def forward(self, hidden, self_attention, self_gate, cross_shift, cross_scale,
                cross_gate, text_key, text_value, mlp_shift, mlp_scale, mlp_gate):
        count = hidden.shape[1]
        value = self_attention.transpose(1, 2).reshape(1, count, 2048)
        hidden = hidden + (self_gate / RESIDUAL_SCALE) * self.linear(value, 'self_attn.output_proj')
        value = stable_layer_norm(hidden) * (1 + cross_scale) + cross_shift
        query = self.linear(value, 'cross_attn.q_proj').reshape(1, count, 16, 128)
        query = stable_rms_norm(query, self.cross_attn__q_norm__weight).transpose(1, 2)
        # 文本K/V在请求内按层计算一次；不在每个token批次重复投影或复制其权重。
        scores = (query * (128 ** -.5)) @ text_key.transpose(-1, -2)
        attended = (scores.softmax(-1) @ text_value).transpose(1, 2).reshape(1, count, 2048)
        hidden = hidden + (cross_gate / RESIDUAL_SCALE) * self.linear(attended, 'cross_attn.output_proj')
        value = stable_layer_norm(hidden) * (1 + mlp_scale) + mlp_shift
        # 两个MLP投影在同一token批次内完成，不输出全画布8192通道的扩张特征。
        branch = self.linear(F.gelu(self.linear(value, 'mlp.layer1')), 'mlp.layer2')
        return hidden + (mlp_gate / RESIDUAL_SCALE) * branch


def independent_post(weights, inputs):
    hidden, self_attention, self_gate, c_shift, c_scale, c_gate, key, value, m_shift, m_scale, m_gate = inputs
    count = hidden.shape[1]
    original = hidden * RESIDUAL_SCALE
    original = original + self_gate * F.linear(self_attention.transpose(1, 2).reshape(1, count, 2048),
                                               weights['self_attn.output_proj.weight'])
    normalized = F.layer_norm(original, (2048,), eps=1e-6) * (1 + c_scale) + c_shift
    query = F.linear(normalized, weights['cross_attn.q_proj.weight']).reshape(1, count, 16, 128)
    query = F.rms_norm(query, (128,), weights['cross_attn.q_norm.weight'], eps=1e-6).transpose(1, 2)
    attended = F.scaled_dot_product_attention(query, key, value).transpose(1, 2).reshape(1, count, 2048)
    original = original + c_gate * F.linear(attended, weights['cross_attn.output_proj.weight'])
    normalized = F.layer_norm(original, (2048,), eps=1e-6) * (1 + m_scale) + m_shift
    original = original + m_gate * F.linear(F.gelu(F.linear(normalized, weights['mlp.layer1.weight'])),
                                             weights['mlp.layer2.weight'])
    return original / RESIDUAL_SCALE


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
    names = ('export_token_post_probe.py', 'fp16_math.py', 'half_bmm_reference.py')
    before = {name: sha256(Path(__file__).with_name(name)) for name in names}
    recipe = load_recipe(args, json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf-8')), distilled=True)
    weights = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, args.block)
    module = TokenPost(weights).eval()
    generator = torch.Generator().manual_seed(738)
    random = lambda *shape: torch.randn(*shape, generator=generator)
    base_hidden, attention = random(1, 512, 2048), random(1, 16, 512, 128)
    gates = [random(1, 1, 2048) * 32 for _ in range(3)]
    shifts_scales = [random(1, 1, 2048) for _ in range(4)]
    context = random(1, 512, 1024)
    key = F.linear(context, weights['cross_attn.k_proj.weight']).reshape(1, 512, 16, 128)
    key = F.rms_norm(key, (128,), weights['cross_attn.k_norm.weight'], eps=1e-6).transpose(1, 2)
    value = F.linear(context, weights['cross_attn.v_proj.weight']).reshape(1, 512, 16, 128).transpose(1, 2)
    input_names = ['hidden', 'self_attention', 'self_gate', 'cross_shift', 'cross_scale', 'cross_gate',
                   'text_key', 'text_value', 'mlp_shift', 'mlp_scale', 'mlp_gate']
    rows, accumulator = [], HalfBmmWithFp32Accumulator()
    with torch.inference_mode():
        for amplitude in (.01, 1., 1000.):
            inputs = (base_hidden * amplitude, attention, gates[0], shifts_scales[0], shifts_scales[1], gates[1],
                      key, value, shifts_scales[2], shifts_scales[3], gates[2])
            reference, actual = independent_post(weights, inputs), module(*inputs)
            torch.testing.assert_close(actual, reference, rtol=1e-3, atol=5e-5)
            with accumulator:
                half = TokenPost({name: tensor.half() for name, tensor in weights.items()}).eval()(
                    *(tensor.half() for tensor in inputs))
            error = lambda candidate: float((candidate.double() - reference.double()).square().mean().sqrt() /
                reference.double().square().mean().sqrt().clamp_min(1e-30))
            if not bool(torch.isfinite(half).all()) or error(half) > .03:
                raise ValueError('post half reference nonfinite or inaccurate')
            rows.append({'hidden_amplitude': amplitude, 'relative_rmse_fp32': error(actual),
                         'relative_rmse_half': error(half), 'half_absmax': float(half.abs().max())})
        path = args.output / 'anima_token_post.onnx'
        torch.onnx.export(module, inputs, str(path), input_names=input_names,
                          output_names=['out_hidden'], dynamo=False, opset_version=17)
    onnx.checker.check_model(onnx.load(path), full_check=True)
    if before != {name: sha256(Path(__file__).with_name(name)) for name in names}:
        raise ValueError('post sources changed during verification')
    report = {'status': 'token_post_host_verified', 'sources': recipe.sources, 'block': args.block,
              'source_sha256': before, 'token_tile': 512, 'records': rows, 'half_bmm_calls': accumulator.calls,
              'learned_tensors': list(TokenPost.names), 'onnx_sha256': sha256(path), 'onnx_bytes': path.stat().st_size,
              'qnn_compiled': False, 'device_executed': False,
              'limits': ['Real weights with synthetic modulation/context and incoming attention; not full diffusion.',
                         'Half BMM uses FP32 accumulation and half rounding; no HTP numerical simulation.',
                         'ONNX structural verification only; ONNX and target numerics need separate evidence.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8')
    print(json.dumps({'status': report['status'], 'onnx_bytes': report['onnx_bytes'], 'records': rows}))


if __name__ == '__main__':
    main()
