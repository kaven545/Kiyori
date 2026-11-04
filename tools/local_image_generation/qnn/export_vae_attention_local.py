"""锁定VAE全局注意力两端的逐位置投影；中间全局注意力由独立内核处理。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import onnx
import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from anima_toolchain import REFERENCE_TORCH_VERSION, read_safetensors, sha256, verify_file
from block_reference import load_tensors
from export_vae_local_probe import channel_norm, tiled


PREFIX = 'decoder.middle.1.'


class AttentionLocal(torch.nn.Module):
    def __init__(self, weights, kind):
        super().__init__()
        self.kind = kind
        for name, value in weights.items():
            self.register_buffer(name.removeprefix(PREFIX).replace('.', '__'), value)

    def forward(self, feature, valid_mask):
        value = feature * valid_mask
        if self.kind == 'attention_qkv':
            value = channel_norm(value, self.norm__gamma)
            return F.conv2d(value, self.to_qkv__weight, self.to_qkv__bias) * valid_mask
        return (value[:, 384:] + F.conv2d(value[:, :384], self.proj__weight, self.proj__bias)) * valid_mask


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--vae', type=Path, required=True)
    parser.add_argument('--kind', choices=('attention_qkv', 'attention_post'), required=True)
    parser.add_argument('--core', type=int, choices=(16, 32), default=32)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires new output and pinned Torch')
    files = ('export_vae_attention_local.py', 'export_vae_local_probe.py')
    hashes = {name: sha256(Path(__file__).with_name(name)) for name in files}
    lock = json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8'))
    verify_file(args.vae, lock['models']['vae'])
    names = [PREFIX + suffix for suffix in
             (('norm.gamma', 'to_qkv.weight', 'to_qkv.bias') if args.kind == 'attention_qkv' else
              ('proj.weight', 'proj.bias'))]
    weights = load_tensors(args.vae, read_safetensors(args.vae), None, [], names)
    module = AttentionLocal(weights, args.kind).eval()
    half = AttentionLocal({name: value.half() for name, value in weights.items()}, args.kind).eval()
    channels = 384 if args.kind == 'attention_qkv' else 768
    torch.set_num_threads(8)
    rows = []
    with torch.inference_mode():
        for height, width, amplitude in ((1, 1, 0.), (1, 17, 1e-5), (17, 1, 1.), (35, 39, 1.), (7, 11, 1000.)):
            value = torch.randn(1, channels, height, width, generator=torch.Generator().manual_seed(745)) * amplitude
            if args.kind == 'attention_qkv':
                normalized = F.normalize(value, dim=1, eps=1e-12) * (384 ** .5) * weights[PREFIX + 'norm.gamma']
                reference = F.conv2d(normalized, weights[PREFIX + 'to_qkv.weight'], weights[PREFIX + 'to_qkv.bias'])
            else:
                reference = value[:, 384:] + F.conv2d(value[:, :384], weights[PREFIX + 'proj.weight'], weights[PREFIX + 'proj.bias'])
            actual = tiled(module, value, core=args.core, halo=0, scale=1)
            rounded = tiled(half, value.half(), core=args.core, halo=0, scale=1)
            error = lambda candidate: float((candidate.double() - reference.double()).square().mean().sqrt() /
                                            reference.double().square().mean().sqrt().clamp_min(1e-30))
            maximum = float((actual - reference).abs().max())
            if (not bool(torch.isfinite(rounded).all()) or error(actual) > 1e-4 or maximum > .005 or error(rounded) > .03):
                raise ValueError('VAE attention projection differs from independent pointwise reference')
            rows.append(dict(height=height, width=width, amplitude=amplitude,
                             relative_rmse_fp32=error(actual), max_abs_error_fp32=maximum,
                             relative_rmse_half=error(rounded)))
        args.output.mkdir(parents=True)
        feature = torch.randn(1, channels, args.core, args.core)
        mask = torch.ones(1, 1, args.core, args.core)
        path = args.output / 'anima_vae_local.onnx'
        torch.onnx.export(module, (feature, mask), str(path), input_names=['feature', 'valid_mask'],
                          output_names=['out_feature'], dynamo=False, opset_version=17)
    onnx.checker.check_model(onnx.load(path), full_check=True)
    if hashes != {name: sha256(Path(__file__).with_name(name)) for name in files}:
        raise ValueError('source changed during verification')
    report = dict(status='vae_local_host_verified', source_sha256=hashes, vae_source=lock['models']['vae'],
                  kind=args.kind, prefix=PREFIX.rstrip('.'), learned_tensors=names, core=args.core, halo=0, scale=1,
                  channels=channels, input_shape=list(feature.shape), mask_shape=list(mask.shape),
                  output_shape=list(module(feature, mask).shape), records=rows, onnx_sha256=sha256(path),
                  onnx_bytes=path.stat().st_size, device_executed=False, qnn_compiled=False,
                  limits=['Pointwise QKV or output projection only; every global query must still access all keys.',
                          'Input attention_post concatenates attended then original feature along channels.',
                          'CPU comparisons do not prove HTP execution, complete VAE or final image quality.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf8')
    print(json.dumps(dict(status=report['status'], kind=args.kind, records=rows)), flush=True)


if __name__ == '__main__':
    main()
