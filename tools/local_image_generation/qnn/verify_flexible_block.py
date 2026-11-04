"""用真实权重重放小画布28层，核对动态RoPE及token分批，不能证明设备或2K质量。"""
from __future__ import annotations

import argparse
from contextlib import nullcontext
import json
from pathlib import Path
import time

import torch
from torch.nn import functional as F

from export_global_block import ANIMA
import block_reference
from block_reference import AnimaBlockReference, load_block, load_tensors
from dit_reference import OUTER_NAMES, prepare_dit_inputs
from model_recipe import add_recipe_arguments, load_recipe
from anima_toolchain import REFERENCE_TORCH_VERSION, sha256
from fp16_math import PRECISION, RESIDUAL_SCALE
from half_bmm_reference import HalfBmmWithFp32Accumulator
from flexible_block import FlexibleBlock, patchify_canvas
from flexible_canvas import Canvas


def relative_error(actual, expected):
    delta = actual.double() - expected.double()
    return float(delta.square().mean().sqrt() / expected.double().square().mean().sqrt().clamp_min(1e-30))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument('--fixture', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires new output and pinned project Torch')
    torch.set_num_threads(8)
    args.output.mkdir(parents=True)
    names = ('verify_flexible_block.py', 'flexible_block.py', 'flexible_canvas.py',
             'flexible_attention.py', 'fp16_math.py', 'half_bmm_reference.py')
    before = {name: sha256(Path(__file__).with_name(name)) for name in names}
    recipe = load_recipe(args, json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf-8')), distilled=True)
    context = torch.load(args.fixture, weights_only=True, map_location='cpu')['context']
    if context.shape != (1, 512, 1024) or not bool(torch.isfinite(context).all()):
        raise ValueError('requires finite independent full text context')
    outer = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
    cases = []
    block_reference.attention_math = F.scaled_dot_product_attention
    started = time.perf_counter()
    with torch.inference_mode():
        for width, height, timestamp in ((136, 128, 1.), (128, 136, 1.),
                                        (136, 128, .0625), (128, 136, .0625),
                                        (8, 512, 1.), (512, 8, 1.), (8, 8, 1.)):
            canvas = Canvas(width, height)
            latent = torch.randn(1, 16, height // 8, width // 8, generator=torch.Generator().manual_seed(42))
            patches = patchify_canvas(latent, canvas)
            # 独立旧FP32参考从原latent做circular padding；不借用被测patch索引。
            padded = F.pad(latent, (0, (width // 8) % 2, 0, (height // 8) % 2), mode='circular')
            ref, emb, _, adaln, cosine, sine = prepare_dit_inputs(outer, padded, timestamp, context)
            candidate = F.linear(patches, outer[OUTER_NAMES[0]] / RESIDUAL_SCALE)
            torch.testing.assert_close(candidate, ref / RESIDUAL_SCALE, rtol=1e-5, atol=1e-6)
            cases.append({'width': width, 'height': height, 'timestamp': timestamp, 'tokens': canvas.tokens,
                          'reference': ref, 'candidate': candidate, 'emb': emb, 'adaln': adaln,
                          'cosine': cosine, 'sine': sine, 'blocks': []})
        accumulator = HalfBmmWithFp32Accumulator()
        for index in range(28):
            weights = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, index)
            reference = AnimaBlockReference(weights).eval()
            # 小tile主动覆盖尾部；生产候选的tile大小另由资源/调用探针决定。
            candidate = FlexibleBlock(weights, token_tile=31, query_tile=17).eval()
            half_module = FlexibleBlock({name: value.half() for name, value in weights.items()},
                                       token_tile=31, query_tile=17).eval() if index in (0, 12, 27) else None
            for case in cases:
                args_common = (case['emb'], context, case['adaln'], case['cosine'], case['sine'])
                previous = case['reference']
                ref = reference(previous, *args_common)
                actual = candidate(case['candidate'], *args_common)
                if not bool(torch.isfinite(actual).all()) or not bool(torch.isfinite(ref).all()):
                    raise ValueError(f'nonfinite real-weight FP32 block {index}')
                error = relative_error(actual * RESIDUAL_SCALE, ref)
                if error > 5e-4:
                    raise ValueError(f'FP32 real-weight relative RMSE {error} at block {index}')
                row = {'block': index, 'relative_rmse_fp32': error, 'reference_absmax': float(ref.abs().max())}
                if half_module is not None:
                    with accumulator:
                        half = half_module((previous / RESIDUAL_SCALE).half(),
                            *(value.half() for value in args_common))
                    if not bool(torch.isfinite(half).all()):
                        raise ValueError(f'nonfinite explicit half block {index}')
                    half_error = relative_error(half.float() * RESIDUAL_SCALE, ref)
                    if half_error > .05:
                        raise ValueError(f'explicit half relative RMSE {half_error} at block {index}')
                    row['relative_rmse_explicit_half'] = half_error
                case['reference'], case['candidate'] = ref, actual
                case['blocks'].append(row)
            print(json.dumps({'block': index, 'cases': len(cases), 'finite': True}), flush=True)
            del reference, candidate, weights, half_module
        records = [{key: value for key, value in case.items() if key in
                    ('width', 'height', 'timestamp', 'tokens', 'blocks')} for case in cases]
    if before != {name: sha256(Path(__file__).with_name(name)) for name in names}:
        raise ValueError('verification sources changed')
    report = {'status': 'flexible_real_weight_host_verified', 'source_sha256': before,
              'sources': recipe.sources, 'fixture_sha256': sha256(args.fixture),
              'precision_contract': PRECISION, 'records': records,
              'half_bmm_calls': accumulator.calls, 'seconds': time.perf_counter() - started,
              'qnn_executed': False, 'device_executed': False,
              'limits': ['Small deterministic latent and independent text context, not image quality or full 2K verification.',
                         'FP32 covers all 28 layers; half checks individual blocks 0,12,27 from FP32 inputs, not cumulative half diffusion.',
                         'CPU half BMM explicitly uses FP32 accumulation then half rounding, not an HTP simulator.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8')
    print(json.dumps({'status': report['status'], 'cases': len(records), 'seconds': report['seconds']}), flush=True)


if __name__ == '__main__':
    main()
