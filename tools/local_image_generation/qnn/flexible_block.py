"""真实权重、运行时画布与token局部投影的宿主研究参考，未接入Android。"""
from __future__ import annotations

import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from block_reference import AnimaBlockReference, rotate_split_half
from fp16_math import RESIDUAL_SCALE, stable_layer_norm, stable_rms_norm
from flexible_attention import tiled_attention
from flexible_canvas import Canvas, KEY_CAPACITIES


def patchify_canvas(latent, canvas: Canvas):
    if latent.shape != (1, 16, canvas.height // 8, canvas.width // 8):
        raise ValueError('latent shape does not match requested canvas')
    if not bool(torch.isfinite(latent).all()):
        raise ValueError('latent must be finite')
    value = latent
    if value.shape[-2] % 2:
        value = torch.cat((value, value[:, :, :1]), dim=-2)
    if value.shape[-1] % 2:
        value = torch.cat((value, value[:, :, :, :1]), dim=-1)
    height, width = value.shape[-2:]
    value = torch.cat((value, torch.zeros_like(value[:, :1])), dim=1)
    return value.reshape(1, 17, height // 2, 2, width // 2, 2).permute(
        0, 2, 4, 1, 3, 5).reshape(1, canvas.tokens, 68)


def unpatchify_canvas(tokens, canvas: Canvas):
    if tokens.shape != (1, canvas.tokens, 64) or not bool(torch.isfinite(tokens).all()):
        raise ValueError('prediction must be finite [1,N,64]')
    height, width = canvas.grid
    value = tokens.reshape(1, height, width, 2, 2, 16).permute(
        0, 5, 1, 3, 2, 4).reshape(1, 16, height * 2, width * 2)
    return value[:, :, :canvas.height // 8, :canvas.width // 8]


class FlexibleBlock(AnimaBlockReference):
    def __init__(self, weights, *, token_tile=512, query_tile=128):
        super().__init__(weights)
        if type(token_tile) is not int or token_tile < 1 or type(query_tile) is not int or query_tile < 1:
            raise ValueError('tile sizes must be positive integers')
        self.token_tile, self.query_tile = token_tile, query_tile

    def linear(self, value, name):
        # 调制与稠密投影都沿token独立；此处分批不切割注意力的全局K/V。
        return torch.cat([F.linear(value[:, start:start + self.token_tile], self.weight(name + '.weight'))
                          for start in range(0, value.shape[1], self.token_tile)], dim=1)

    def attention(self, value, context, name, cosine=None, sine=None):
        batch, tokens, _ = value.shape
        q = self.linear(value, name + '.q_proj').reshape(batch, tokens, self.heads, self.head_dimension)
        k = self.linear(context, name + '.k_proj').reshape(batch, context.shape[1], self.heads, self.head_dimension)
        v = self.linear(context, name + '.v_proj').reshape(batch, context.shape[1], self.heads, self.head_dimension)
        q = stable_rms_norm(q, self.weight(name + '.q_norm.weight'))
        k = stable_rms_norm(k, self.weight(name + '.k_norm.weight'))
        if cosine is not None:
            q, k = rotate_split_half(q, cosine, sine), rotate_split_half(k, cosine, sine)
        capacity = next((n for n in KEY_CAPACITIES if n >= context.shape[1]), None)
        if capacity is None:
            raise ValueError('attention exceeds configured maximum capacity')
        result = tiled_attention(q.transpose(1, 2), k.transpose(1, 2), v.transpose(1, 2),
                                query_tile=self.query_tile, key_capacity=capacity)
        return self.linear(result.transpose(1, 2).reshape(batch, tokens, self.dimension), name + '.output_proj')

    def forward(self, hidden, emb, context, adaln, cosine, sine):
        if (cosine.shape != (1, hidden.shape[1], 1, self.head_dimension // 2) or
                sine.shape != cosine.shape or not bool(torch.isfinite(cosine).all()) or
                not bool(torch.isfinite(sine).all())):
            raise ValueError('runtime RoPE shape or finite-value mismatch')
        for name in ('self_attn', 'cross_attn', 'mlp'):
            shift, scale, gate = self.modulation(emb, adaln, name)
            value = stable_layer_norm(hidden) * (1 + scale) + shift
            if name == 'mlp':
                branch = self.linear(F.gelu(self.linear(value, 'mlp.layer1')), 'mlp.layer2')
            else:
                branch = self.attention(value, value if name == 'self_attn' else context, name,
                    cosine if name == 'self_attn' else None, sine if name == 'self_attn' else None)
            hidden = hidden + (gate / RESIDUAL_SCALE) * branch
        return hidden
