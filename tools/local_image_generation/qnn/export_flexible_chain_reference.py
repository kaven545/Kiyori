"""生成连续DiT/VAE手机对照夹具；原始FP32公式，实际窄图边界，不执行采样。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import subprocess
import time

import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from anima_toolchain import REFERENCE_TORCH_VERSION, sha256, verify_file
from block_reference import AnimaBlockReference, load_block, load_tensors
from dit_reference import OUTER_NAMES, forward_dit
from model_recipe import load_recipe


VAE_HELPER = '''from pathlib import Path
import sys
sys.path.insert(0, sys.argv[1])
sys.path.insert(0, sys.argv[2])
root, tools, checkpoint, latent_path, output_path, height, width = sys.argv[1:]
sys.argv = ['kiyori-independent-vae', '--cpu', '--use-pytorch-cross-attention']
import comfy.options
comfy.options.enable_args_parsing()
import torch
from comfy.ldm.wan.vae import WanVAE
from block_reference import load_tensors
from anima_toolchain import read_safetensors
if torch.__version__ != '2.9.1+cu130':
    raise ValueError('requires the existing pinned ComfyUI Torch runtime')
torch.set_num_threads(8)
torch.use_deterministic_algorithms(True)
checkpoint = Path(checkpoint)
header = read_safetensors(checkpoint)
vae = WanVAE(dim=96, z_dim=16, dim_mult=[1, 2, 4, 4], num_res_blocks=2,
             attn_scales=[], temperal_downsample=[False, True, True], image_channels=3,
             conv_out_channels=3, dropout=0.)
vae.load_state_dict(load_tensors(checkpoint, header, None, [], list(header['tensors'])), strict=True, assign=True)
vae.eval()
height, width = int(height), int(width)
value = torch.from_file(latent_path, size=16*(height//8)*(width//8), dtype=torch.float32).reshape(1,16,1,height//8,width//8)
with torch.inference_mode():
    result = vae.decode(value)[:, :, 0]
if list(result.shape) != [1,3,height,width] or not bool(torch.isfinite(result).all()):
    raise ValueError('upstream VAE shape or finite check failed')
result.contiguous().numpy().astype('<f4').tofile(output_path)
print('upstream VAE FP32 complete')
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    recipe = parser.add_mutually_exclusive_group()
    recipe.add_argument('--base', type=Path)
    recipe.add_argument('--turbo', type=Path)
    parser.add_argument('--lora', type=Path)
    parser.add_argument('--mode', choices=('dit', 'vae'), required=True)
    parser.add_argument('--width', type=int, required=True)
    parser.add_argument('--height', type=int, required=True)
    parser.add_argument('--timestamp', type=float, default=.5)
    parser.add_argument('--seed', type=int, default=746)
    parser.add_argument('--vae', type=Path)
    parser.add_argument('--comfy-root', type=Path)
    parser.add_argument('--comfy-python', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if (args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION or
            not all(8 <= v <= 2048 and v % 8 == 0 for v in (args.width, args.height)) or
            not 0 <= args.timestamp <= 1 or
            (args.mode == 'dit' and (args.base is None) == (args.turbo is None)) or
            (args.mode == 'vae' and any(v is not None for v in (args.base, args.turbo, args.lora)))):
        raise ValueError('requires pinned Torch, new output and aligned canvas within 2048')
    torch.set_num_threads(8)
    torch.use_deterministic_algorithms(True)
    lock = json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8'))
    names = [Path(__file__), ANIMA / 'dit_reference.py', ANIMA / 'block_reference.py', ANIMA / 'source_lock.json']
    source_hashes = {path.name: sha256(path) for path in names}
    generator = torch.Generator().manual_seed(args.seed)
    latent = torch.randn(1, 16, args.height // 8, args.width // 8, generator=generator)
    args.output.mkdir(parents=True)
    records, artifacts = {}, {}
    def observe(name, value):
        if not bool(torch.isfinite(value).all()):
            raise ValueError('nonfinite reference activation: ' + name)
        records[name] = dict(shape=list(value.shape), absmax=float(value.abs().max()))
        (args.output / 'progress.json').write_text(json.dumps(records, indent=2) + '\n', encoding='utf8')
    def save(name, value):
        path = args.output / (name + '.raw')
        value.detach().contiguous().numpy().astype('<f4').tofile(path)
        artifacts[path.name] = dict(bytes=path.stat().st_size, sha256=sha256(path), shape=list(value.shape))
    started = time.perf_counter()
    with torch.inference_mode():
        if args.mode == 'dit':
            recipe = load_recipe(args, lock, distilled=True)
            context = torch.randn(1, 512, 1024, generator=generator)
            save('context', context)
            weights = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
            # 上游在patch之前循环补齐奇数latent边界；原参考只接收偶数尺寸，故在其入口外补齐。
            padded = F.pad(latent, (0, latent.shape[-1] % 2, 0, latent.shape[-2] % 2), mode='circular')
            def module(index):
                return AnimaBlockReference(load_block(recipe.path, recipe.header, args.lora, recipe.pairs, index)).eval()
            result = forward_dit(weights, module, padded, args.timestamp, context, observe)
            result = result[..., :latent.shape[-2], :latent.shape[-1]].contiguous()
            origin = dict(sources=recipe.sources, blocks=28, context_origin='synthetic_random',
                          reference='original FP32 AnimaBlockReference and outer formulas')
        else:
            if args.vae is None or args.comfy_root is None or args.comfy_python is None:
                raise ValueError('VAE requires --vae, --comfy-root and existing --comfy-python')
            verify_file(args.vae, lock['models']['vae'])
            for name, expected in lock['sampling_reference']['files'].items():
                if sha256(args.comfy_root / name) != expected:
                    raise ValueError('locked upstream source mismatch: ' + name)
            # 仓库入口仍在项目venv运行；外部ComfyUI验证工具使用其自有运行时，不安装或混入依赖。
            save('latent', latent)
            helper = args.output / 'upstream_vae_helper.py'
            helper.write_text(VAE_HELPER, encoding='utf8', newline='\n')
            reference = args.output / 'upstream.raw'
            with (args.output / 'upstream.log').open('xb') as log:
                subprocess.run([str(args.comfy_python.resolve()), '-B', str(helper.resolve()),
                                str(args.comfy_root.resolve()), str(ANIMA), str(args.vae.resolve()),
                                str((args.output / 'latent.raw').resolve()), str(reference.resolve()),
                                str(args.height), str(args.width)], stdout=log, stderr=subprocess.STDOUT,
                               check=True, timeout=600)
            if reference.stat().st_size != 3 * args.width * args.height * 4:
                raise ValueError('upstream VAE output bytes mismatch')
            result = torch.from_file(str(reference), size=3 * args.width * args.height,
                                     dtype=torch.float32).reshape(1, 3, args.height, args.width).clone()
            origin = dict(vae_source=lock['models']['vae'], upstream=lock['sampling_reference'],
                          latent_contract='already denormalized VAE input', reference='upstream WanVAE.decode FP32, no tiling',
                          helper_sha256=sha256(helper), runtime_sha256=sha256(args.comfy_python))
        observe('output', result)
        save('latent', latent)
        save('reference', result)
    if source_hashes != {path.name: sha256(path) for path in names}:
        raise ValueError('reference sources changed during execution')
    report = dict(status='flexible_chain_host_reference_completed', mode=args.mode, width=args.width, height=args.height,
                  timestamp=args.timestamp, seed=args.seed, origin=origin, artifacts=artifacts, activations=records,
                  seconds=time.perf_counter() - started, source_sha256=source_hashes,
                  device_executed=False, complete_image_generation=False,
                  limits=['Synthetic text context or latent; no tokenizer, prompt quality, sampling or mobile resource proof.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf8')
    print(json.dumps({key: report[key] for key in ('status', 'mode', 'width', 'height', 'seconds')}), flush=True)


if __name__ == '__main__':
    main()
