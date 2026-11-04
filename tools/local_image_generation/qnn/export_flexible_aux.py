"""导出统一画布的外层、逐层调制及文本KV；权重归属唯一，不含手机执行声明。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import onnx
import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from anima_toolchain import REFERENCE_TORCH_VERSION, sha256
from block_reference import load_block, load_tensors
from dit_reference import OUTER_NAMES, time_embedding
from model_recipe import add_recipe_arguments, load_recipe
from fp16_math import RESIDUAL_SCALE, stable_layer_norm, stable_rms_norm
from half_bmm_reference import HalfBmmWithFp32Accumulator


MOD_NAMES = tuple(f'adaln_modulation_{branch}.{layer}.weight'
                  for branch in ('self_attn', 'cross_attn', 'mlp') for layer in (1, 2))
TEXT_NAMES = ('cross_attn.k_proj.weight', 'cross_attn.k_norm.weight', 'cross_attn.v_proj.weight')


def contract(kind):
    if kind == 'input':
        return {'patches': [1, 512, 68]}, {'out_hidden': [1, 512, 2048]}
    if kind == 'time':
        return {'time_features': [1, 1, 2048]}, {'embedding': [1, 1, 2048], 'adaln': [1, 1, 6144]}
    if kind == 'finish':
        return ({'hidden': [1, 512, 2048], 'embedding': [1, 1, 2048], 'adaln': [1, 1, 6144]},
                {'prediction_patches': [1, 512, 64]})
    if kind == 'modulation':
        return ({'embedding': [1, 1, 2048], 'adaln': [1, 1, 6144]},
                {branch + '_' + name: [1, 1, 2048]
                 for branch in ('self', 'cross', 'mlp') for name in ('shift', 'scale', 'gate')})
    if kind == 'text':
        return {'context': [1, 512, 1024]}, {'text_key': [1, 16, 512, 128], 'text_value': [1, 16, 512, 128]}
    raise ValueError('unsupported auxiliary graph')


def selected_names(kind):
    return {'input': OUTER_NAMES[:1], 'time': OUTER_NAMES[1:4], 'finish': OUTER_NAMES[4:],
            'modulation': MOD_NAMES, 'text': TEXT_NAMES}[kind]


class Auxiliary(torch.nn.Module):
    def __init__(self, kind, weights):
        super().__init__()
        self.kind = kind
        for name in selected_names(kind):
            self.register_buffer(name.replace('.', '__'), weights[name])

    def weight(self, name):
        return getattr(self, name.replace('.', '__'))

    def linear(self, value, name):
        return F.linear(value, self.weight(name))

    def forward(self, *inputs):
        kind = self.kind
        if kind == 'input':
            return self.linear(inputs[0], OUTER_NAMES[0]) / RESIDUAL_SCALE
        if kind == 'time':
            features, = inputs
            shared = self.linear(F.silu(self.linear(features, OUTER_NAMES[1])), OUTER_NAMES[2])
            return stable_rms_norm(features, self.weight(OUTER_NAMES[3])), shared
        if kind == 'finish':
            hidden, embedding, adaln = inputs
            combined = self.linear(self.linear(F.silu(embedding), OUTER_NAMES[4]), OUTER_NAMES[5])
            shift, scale = (combined + adaln[:, :, :4096]).chunk(2, -1)
            return self.linear(stable_layer_norm(hidden) * (1 + scale) + shift, OUTER_NAMES[6])
        if kind == 'modulation':
            embedding, adaln = inputs
            outputs = []
            for branch in ('self_attn', 'cross_attn', 'mlp'):
                value = self.linear(self.linear(F.silu(embedding), f'adaln_modulation_{branch}.1.weight'),
                                    f'adaln_modulation_{branch}.2.weight') + adaln
                outputs.extend(value.chunk(3, -1))
            return tuple(outputs)
        context, = inputs
        key = self.linear(context, TEXT_NAMES[0]).reshape(1, 512, 16, 128)
        key = stable_rms_norm(key, self.weight(TEXT_NAMES[1])).transpose(1, 2)
        value = self.linear(context, TEXT_NAMES[2]).reshape(1, 512, 16, 128).transpose(1, 2)
        return key, value


def independent(kind, weights, inputs):
    """原始FP32公式，归一化与缩放不复用被测实现。"""
    linear = lambda value, name: F.linear(value, weights[name])
    if kind == 'input':
        return (linear(inputs[0], OUTER_NAMES[0]) / 128.,)
    if kind == 'time':
        return (F.rms_norm(inputs[0], (2048,), weights[OUTER_NAMES[3]], eps=1e-6),
                linear(F.silu(linear(inputs[0], OUTER_NAMES[1])), OUTER_NAMES[2]))
    if kind == 'finish':
        hidden, embedding, adaln = inputs
        combined = linear(linear(F.silu(embedding), OUTER_NAMES[4]), OUTER_NAMES[5])
        shift, scale = (combined + adaln[..., :4096]).chunk(2, -1)
        return (linear(F.layer_norm(hidden * 128., (2048,), eps=1e-6) * (1 + scale) + shift, OUTER_NAMES[6]),)
    if kind == 'modulation':
        embedding, adaln = inputs
        return tuple(part for branch in ('self_attn', 'cross_attn', 'mlp') for part in
                     (linear(linear(F.silu(embedding), f'adaln_modulation_{branch}.1.weight'),
                             f'adaln_modulation_{branch}.2.weight') + adaln).chunk(3, -1))
    key = linear(inputs[0], TEXT_NAMES[0]).reshape(1, 512, 16, 128)
    value = linear(inputs[0], TEXT_NAMES[2]).reshape(1, 512, 16, 128)
    return (F.rms_norm(key, (128,), weights[TEXT_NAMES[1]], eps=1e-6).transpose(1, 2), value.transpose(1, 2))


def as_tuple(value):
    return value if isinstance(value, tuple) else (value,)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument('--kind', choices=('input', 'time', 'finish', 'modulation', 'text'), required=True)
    parser.add_argument('--block', type=int, choices=range(28))
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if (args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION or
            (args.block is not None) != (args.kind in ('modulation', 'text'))):
        raise ValueError('requires new output, pinned Torch and a block exactly for modulation/text')
    torch.set_num_threads(8)
    names = ('export_flexible_aux.py', 'fp16_math.py', 'half_bmm_reference.py')
    hashes = {name: sha256(Path(__file__).with_name(name)) for name in names}
    recipe = load_recipe(args, json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8')), distilled=True)
    if args.block is None:
        weights = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
    else:
        weights = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, args.block)
    # 调制检查采用真实时间embedding与shared；不是无约束随机gate假装真实范围。
    outer = (weights if args.block is None else
             load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES)))
    module = Auxiliary(args.kind, weights).eval()
    rounded = Auxiliary(args.kind, {name: value.half() for name, value in weights.items()}).eval()
    input_shapes, output_shapes = contract(args.kind)
    generator = torch.Generator().manual_seed(744)
    rows, accumulator = [], HalfBmmWithFp32Accumulator()
    with torch.inference_mode():
        for timestamp in (1., .5, .0625):
            features = time_embedding(timestamp)
            embedding, adaln = independent('time', outer, (features,))
            hidden = torch.randn(1, 512, 2048, generator=generator) * (1000 if timestamp == 1. else 1.)
            context = torch.randn(1, 512, 1024, generator=generator)
            inputs = {'input': (torch.randn(1, 512, 68, generator=generator),), 'time': (features,),
                      'finish': (hidden, embedding, adaln), 'modulation': (embedding, adaln),
                      'text': (context,)}[args.kind]
            reference = independent(args.kind, weights, inputs)
            actual = as_tuple(module(*inputs))
            with accumulator:
                half = as_tuple(rounded(*(value.half() for value in inputs)))
            errors = []
            for name, candidate, target, hvalue in zip(output_shapes, actual, reference, half, strict=True):
                torch.testing.assert_close(candidate, target, rtol=1e-3, atol=1e-4)
                relative = float((hvalue.double() - target.double()).square().mean().sqrt() /
                                 target.double().square().mean().sqrt().clamp_min(1e-30))
                if not bool(torch.isfinite(hvalue).all()) or relative > .03:
                    raise ValueError(f'{name} half nonfinite or inaccurate: {relative}')
                errors.append(dict(name=name, relative_rmse_half=relative,
                                   max_abs_fp32=float((candidate - target).abs().max())))
            rows.append(dict(timestamp=timestamp, outputs=errors))
        args.output.mkdir(parents=True)
        path = args.output / ('anima_aux_' + args.kind + '.onnx')
        torch.onnx.export(module, inputs, str(path), input_names=list(input_shapes), output_names=list(output_shapes),
                          dynamo=False, opset_version=17)
    onnx.checker.check_model(onnx.load(path), full_check=True)
    if hashes != {name: sha256(Path(__file__).with_name(name)) for name in names}:
        raise ValueError('auxiliary source changed during export')
    report = dict(status='flexible_aux_host_verified', kind=args.kind, block=args.block, sources=recipe.sources,
                  learned_tensors=list(selected_names(args.kind)), input_shapes=input_shapes, output_shapes=output_shapes,
                  records=rows, source_sha256=hashes, onnx_sha256=sha256(path), onnx_bytes=path.stat().st_size,
                  half_bmm_calls=accumulator.calls, qnn_compiled=False, device_executed=False,
                  limits=['FP32 independent formula and host half checks; no HTP execution or complete sampling.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf8')
    print(json.dumps(dict(status=report['status'], kind=args.kind, block=args.block, records=rows)), flush=True)


if __name__ == '__main__':
    main()
