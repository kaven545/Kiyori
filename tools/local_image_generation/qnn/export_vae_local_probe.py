"""导出锁定WanVAE首帧局部段；逐卷积屏蔽真实图外区域，不把整幅VAE切成独立图片。"""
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


def channel_norm(value, gamma):
    """先缩放再求L2范数，保留原1e-12下界，并处理FP16下该常量变零的全零行。"""
    magnitude = value.abs().amax(1, keepdim=True)
    divisor = torch.where(magnitude > 0, magnitude, torch.ones_like(magnitude))
    unit = value / divisor
    length = unit.square().sum(1, keepdim=True).sqrt()
    length = torch.maximum(length, torch.full_like(divisor, 1e-12) / divisor)
    # 在FP32中这一步只处理原本就为零的输出；FP16可表示的非零数均大于1e-12，
    # 下界常量舍入为零时也不能让0/0穿过随后卷积，故显式选择安全分母。
    length = torch.where(length > 0, length, torch.ones_like(length))
    return (unit / length) * (value.shape[1] ** .5) * gamma.reshape(1, -1, 1, 1)


class VaeLocal(torch.nn.Module):
    def __init__(self, weights, kind, prefix):
        super().__init__()
        self.kind, self.prefix = kind, prefix
        for name, value in weights.items():
            # 首帧T=1、无feat_cache时只有卷积核最后时间平面接触输入，其余平面乘零。
            if value.ndim == 5:
                value = value[:, :, -1].contiguous()
            self.register_buffer(name.replace('.', '__'), value)

    def weight(self, name):
        return getattr(self, name.replace('.', '__'))

    def conv(self, value, prefix, mask):
        weight = self.weight(prefix + '.weight')
        return F.conv2d(value, weight, self.weight(prefix + '.bias'), padding=weight.shape[-1] // 2) * mask

    def norm(self, value, prefix):
        return channel_norm(value, self.weight(prefix + '.gamma'))

    def forward(self, feature, valid_mask):
        value, prefix = feature * valid_mask, self.prefix
        if self.kind == 'stem':
            value = self.conv(value, 'conv2', valid_mask)
            return self.conv(value, 'decoder.conv1', valid_mask)
        if self.kind == 'residual':
            shortcut = (self.conv(value, prefix + '.shortcut', valid_mask)
                        if hasattr(self, (prefix + '.shortcut.weight').replace('.', '__')) else value)
            value = self.conv(F.silu(self.norm(value, prefix + '.residual.0')),
                              prefix + '.residual.2', valid_mask)
            value = self.conv(F.silu(self.norm(value, prefix + '.residual.3')),
                              prefix + '.residual.6', valid_mask)
            return (value + shortcut) * valid_mask
        if self.kind == 'upsample':
            # 整数2倍nearest与nearest-exact均逐像素重复；不扩展到任意比例Resize。
            value = F.interpolate(value, scale_factor=2., mode='nearest')
            mask = F.interpolate(valid_mask, scale_factor=2., mode='nearest')
            return self.conv(value, prefix + '.resample.1', mask)
        if self.kind == 'head':
            return self.conv(F.silu(self.norm(value, 'decoder.head.0')), 'decoder.head.2', valid_mask)
        raise ValueError('unsupported locked local VAE stage')


def selection(header, kind, prefix):
    tensors = header['tensors']
    if kind == 'stem':
        names = ['conv2.weight', 'conv2.bias', 'decoder.conv1.weight', 'decoder.conv1.bias']
        return names, 16, 1, 1
    if kind == 'head':
        names = ['decoder.head.0.gamma', 'decoder.head.2.weight', 'decoder.head.2.bias']
        return names, 96, 1, 1
    if kind == 'residual':
        names = [prefix + '.residual.' + suffix for suffix in
                 ('0.gamma', '2.weight', '2.bias', '3.gamma', '6.weight', '6.bias')]
        names += [prefix + '.shortcut.' + suffix for suffix in ('weight', 'bias')
                  if prefix + '.shortcut.' + suffix in tensors]
        return names, tensors[names[0]]['shape'][0], 2, 1
    if kind == 'upsample':
        names = [prefix + '.resample.1.' + suffix for suffix in ('weight', 'bias')]
        return names, tensors[names[0]]['shape'][1], 1, 2
    raise ValueError('unsupported stage')


def independent(weights, value, kind, prefix):
    """原始3D卷积与F.normalize参考；不复用被测2D降维、稳定归一化或mask。"""
    def conv(x, name):
        weight, bias = weights[name + '.weight'], weights[name + '.bias']
        if weight.ndim == 4:
            return F.conv2d(x[:, :, 0], weight, bias, padding=weight.shape[-1] // 2).unsqueeze(2)
        temporal = weight.shape[2] - 1
        padded = F.pad(x, (0, 0, 0, 0, temporal, 0))
        return F.conv3d(padded, weight, bias, padding=(0, weight.shape[-2] // 2, weight.shape[-1] // 2))
    def norm(x, name):
        return F.normalize(x, dim=1, eps=1e-12) * (x.shape[1] ** .5) * weights[name + '.gamma'].reshape(1, -1, 1, 1, 1)
    if kind == 'stem':
        return conv(conv(value, 'conv2'), 'decoder.conv1')
    if kind == 'residual':
        shortcut = conv(value, prefix + '.shortcut') if prefix + '.shortcut.weight' in weights else value
        branch = conv(F.silu(norm(value, prefix + '.residual.0')), prefix + '.residual.2')
        branch = conv(F.silu(norm(branch, prefix + '.residual.3')), prefix + '.residual.6')
        return shortcut + branch
    if kind == 'upsample':
        value = F.interpolate(value[:, :, 0], scale_factor=2., mode='nearest-exact').unsqueeze(2)
        return conv(value, prefix + '.resample.1')
    if kind == 'head':
        return conv(F.silu(norm(value, 'decoder.head.0')), 'decoder.head.2')
    raise ValueError('unsupported stage')


def tiled(module, value, *, core, halo, scale, invalid_value=777.):
    height, width = value.shape[-2:]
    rows = []
    for y in range(0, height, core):
        columns = []
        for x in range(0, width, core):
            side = core + 2 * halo
            tile = torch.full((1, value.shape[1], side, side), invalid_value, dtype=value.dtype)
            mask = torch.zeros(1, 1, side, side, dtype=value.dtype)
            y0, y1 = max(0, y - halo), min(height, y + core + halo)
            x0, x1 = max(0, x - halo), min(width, x + core + halo)
            ty, tx = y0 - y + halo, x0 - x + halo
            tile[..., ty:ty + y1 - y0, tx:tx + x1 - x0] = value[..., y0:y1, x0:x1]
            mask[..., ty:ty + y1 - y0, tx:tx + x1 - x0] = 1.
            result = module(tile, mask)
            columns.append(result[..., halo * scale:(halo + min(core, height - y)) * scale,
                                  halo * scale:(halo + min(core, width - x)) * scale])
        rows.append(torch.cat(columns, -1))
    return torch.cat(rows, -2)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--vae', type=Path, required=True)
    parser.add_argument('--kind', choices=('stem', 'residual', 'upsample', 'head'), required=True)
    parser.add_argument('--prefix', default='decoder.middle.0')
    parser.add_argument('--core', type=int, choices=(16, 32), default=32)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ValueError('requires new output and pinned project Torch')
    source_hash = sha256(Path(__file__))
    lock = json.loads((ANIMA / 'source_lock.json').read_text(encoding='utf8'))
    verify_file(args.vae, lock['models']['vae'])
    header = read_safetensors(args.vae)
    if len(header['tensors']) != 194:
        raise ValueError('requires locked official 194-tensor VAE')
    names, channels, halo, scale = selection(header, args.kind, args.prefix)
    weights = load_tensors(args.vae, header, None, [], names)
    module = VaeLocal(weights, args.kind, args.prefix).eval()
    half = VaeLocal({key: value.half() for key, value in weights.items()}, args.kind, args.prefix).eval()
    torch.set_num_threads(8)
    rows = []
    with torch.inference_mode():
        for height, width, amplitude in ((1, 1, 0.), (1, 17, 1e-5), (17, 1, 1.), (35, 39, 1.), (7, 11, 1000.)):
            value = torch.randn(1, channels, height, width, generator=torch.Generator().manual_seed(739)) * amplitude
            reference = independent(weights, value.unsqueeze(2), args.kind, args.prefix)[:, :, 0]
            actual = tiled(module, value, core=args.core, halo=halo, scale=scale)
            rounded = tiled(half, value.half(), core=args.core, halo=halo, scale=scale).float()
            error = lambda candidate: float((candidate.double() - reference.double()).square().mean().sqrt() /
                reference.double().square().mean().sqrt().clamp_min(1e-30))
            maximum = float((actual - reference).abs().max())
            if (not bool(torch.isfinite(actual).all()) or not bool(torch.isfinite(rounded).all()) or
                    error(actual) > 1e-4 or maximum > .005 or error(rounded) > .03):
                raise ValueError(f'local stage differs: {height=} {width=} {amplitude=} {error(actual)=} {error(rounded)=} {maximum=}')
            rows.append({'height': height, 'width': width, 'amplitude': amplitude,
                         'relative_rmse_fp32': error(actual), 'max_abs_error_fp32': maximum,
                         'relative_rmse_half': error(rounded)})
        args.output.mkdir(parents=True)
        side = args.core + 2 * halo
        feature = torch.randn(1, channels, side, side, generator=torch.Generator().manual_seed(740))
        mask = torch.ones(1, 1, side, side)
        path = args.output / 'anima_vae_local.onnx'
        torch.onnx.export(module, (feature, mask), str(path), input_names=['feature', 'valid_mask'],
                          output_names=['out_feature'], dynamo=False, opset_version=17)
    onnx.checker.check_model(onnx.load(path), full_check=True)
    if source_hash != sha256(Path(__file__)):
        raise ValueError('source changed during verification')
    report = {'status': 'vae_local_host_verified', 'source_sha256': {Path(__file__).name: source_hash},
              'vae_source': lock['models']['vae'], 'kind': args.kind, 'prefix': args.prefix,
              'learned_tensors': names, 'core': args.core, 'halo': halo, 'scale': scale,
              'channels': channels, 'input_shape': list(feature.shape), 'mask_shape': list(mask.shape),
              'output_shape': list(module(feature, mask).shape), 'records': rows,
              'onnx_sha256': sha256(path), 'onnx_bytes': path.stat().st_size,
              'device_executed': False, 'qnn_compiled': False,
              'limits': ['Locked first-frame T=1 without temporal cache; local stage only, global middle attention remains separate.',
                         'Independent full 3D FP32 mathematical reference; half CPU is not HTP numerical simulation.',
                         'Original image boundary is masked after each biased convolution; adversarial padding is excluded.',
                         'Not complete VAE, 2K image quality, mobile peak memory or generation performance.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf8')
    print(json.dumps(report, allow_nan=False))


if __name__ == '__main__':
    main()
