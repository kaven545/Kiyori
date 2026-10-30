"""锁定WanVAE T=1的逐段空间数学参考；不是手机缓冲调度或通用VAE适配器。"""
from __future__ import annotations

import torch
from flexible_attention import streamed_attention


def local_stage(module, value, *, halo: int, scale: int = 1, core: int = 32):
    if (value.ndim != 5 or value.shape[2] != 1 or halo < 0 or scale not in (1, 2) or core < 1):
        raise ValueError('local reference requires T=1 and explicit valid halo/scale')
    height, width = value.shape[-2:]
    rows = []
    for y in range(0, height, core):
        y_end, y0, y1 = min(y + core, height), max(y - halo, 0), min(y + core + halo, height)
        columns = []
        for x in range(0, width, core):
            x_end, x0, x1 = min(x + core, width), max(x - halo, 0), min(x + core + halo, width)
            # 原始全图边界保留模块自有零填充；内部tile边界由halo覆盖。
            tile = module(value[..., y0:y1, x0:x1])
            if tile.shape[-2:] != ((y1 - y0) * scale, (x1 - x0) * scale):
                raise ValueError('local module changed undeclared spatial scale')
            columns.append(tile[..., (y - y0) * scale:(y_end - y0) * scale,
                                (x - x0) * scale:(x_end - x0) * scale])
        rows.append(torch.cat(columns, dim=-1))
    return torch.cat(rows, dim=-2)


def global_middle_attention(module, value, *, query_tile=64, key_tile=4096):
    if value.ndim != 5 or value.shape[:3] != (1, 384, 1) or query_tile < 1:
        raise ValueError('locked VAE middle attention requires [1,384,1,H,W]')
    height, width = value.shape[-2:]
    normalized = module.norm(value[:, :, 0])
    tensors = module.to_qkv(normalized).chunk(3, dim=1)
    query, key, values = [x.flatten(2).transpose(1, 2).unsqueeze(1) for x in tensors]
    # query与key均分批；在线合并各key块，使每个query最终访问全图K/V。
    attended = streamed_attention(query, key, values, query_tile=query_tile, key_tile=key_tile)
    attended = attended.squeeze(1).transpose(1, 2).reshape(1, 384, height, width)
    return value + module.proj(attended).unsqueeze(2)


def decode_spatial_reference(vae, latent, *, core=32, query_tile=64, key_tile=4096):
    if latent.ndim != 5 or latent.shape[:3] != (1, 16, 1):
        raise ValueError('reference accepts only locked official T=1 VAE latent')
    value = local_stage(vae.conv2, latent, halo=0, core=core)
    value = local_stage(vae.decoder.conv1, value, halo=1, core=core)
    for module in vae.decoder.middle:
        name = type(module).__name__
        if name == 'ResidualBlock':
            value = local_stage(module, value, halo=2, core=core)
        elif name == 'AttentionBlock':
            value = global_middle_attention(module, value, query_tile=query_tile, key_tile=key_tile)
        else:
            raise ValueError('unexpected locked VAE middle module')
    for module in vae.decoder.upsamples:
        name = type(module).__name__
        if name == 'ResidualBlock':
            value = local_stage(module, value, halo=2, core=core)
        elif name == 'Resample' and module.mode in ('upsample2d', 'upsample3d'):
            # T=1官方路径无feat_cache，upsample3d的time_conv不会执行。
            value = local_stage(module, value, halo=1, scale=2, core=core)
        else:
            raise ValueError('unexpected locked VAE upsample module')
    for module in vae.decoder.head:
        name = type(module).__name__
        if name == 'CausalConv3d':
            value = local_stage(module, value, halo=1, core=core)
        elif name in ('RMS_norm', 'SiLU'):
            value = local_stage(module, value, halo=0, core=core)
        else:
            raise ValueError('unexpected locked VAE head module')
    return value
