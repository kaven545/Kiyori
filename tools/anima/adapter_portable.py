"""Adapter 的可导出 FP32 算子；位置编码由调用方按真实 token 数提供。"""

from __future__ import annotations

import torch
from torch import nn
from torch.nn import functional as F

from anima_toolchain import ContractError
from block_reference import finite_stats, rotate_split_half


def auxiliary(tokens: int) -> tuple[torch.Tensor, torch.Tensor]:
    if not 1 <= tokens <= 512:
        raise ContractError("adapter token length must be 1..512")
    frequency = 1 / (10000.0 ** (torch.arange(0, 64, 2, dtype=torch.float32) / 64))
    angle = (torch.arange(tokens, dtype=torch.float32)[:, None] * frequency).reshape(1, tokens, 1, 32)
    return angle.cos(), angle.sin()


class Weights(nn.Module):
    def __init__(self, weights: dict[str, torch.Tensor]):
        super().__init__()
        for name, value in weights.items():
            if value.dtype != torch.float32 or value.device.type != "cpu":
                raise ContractError("portable adapter weights must be CPU FP32")
            finite_stats(value)
            self.register_buffer(name.replace(".", "__"), value)

    def weight(self, name):
        return getattr(self, name.replace(".", "__"))

    def linear(self, value, name, bias=False):
        return F.linear(value, self.weight(name + ".weight"), self.weight(name + ".bias") if bias else None)

    def norm(self, value, name):
        return value * torch.rsqrt(value.square().mean(dim=-1, keepdim=True) + 1e-6) * self.weight(name + ".weight")


class AdapterLayer(Weights):
    def __init__(self, weights):
        if len(weights) != 19:
            raise ContractError("portable adapter layer requires 19 weights")
        super().__init__(weights)

    def attention(self, value, context, name, query_cos, query_sin, key_cos, key_sin):
        q = self.linear(value, name + ".q_proj").reshape(1, value.shape[1], 16, 64)
        k = self.linear(context, name + ".k_proj").reshape(1, context.shape[1], 16, 64)
        v = self.linear(context, name + ".v_proj").reshape(1, context.shape[1], 16, 64)
        q = rotate_split_half(self.norm(q, name + ".q_norm"), query_cos, query_sin).transpose(1, 2)
        k = rotate_split_half(self.norm(k, name + ".k_norm"), key_cos, key_sin).transpose(1, 2)
        v = v.transpose(1, 2)
        scores = (q @ k.transpose(-1, -2)) * (64 ** -0.5)
        attended = (scores.softmax(dim=-1) @ v).transpose(1, 2).reshape(1, value.shape[1], 1024)
        return self.linear(attended, name + ".o_proj")

    def forward(self, value, source, target_cos, target_sin, source_cos, source_sin):
        normalized = self.norm(value, "norm_self_attn")
        value = value + self.attention(normalized, normalized, "self_attn", target_cos, target_sin, target_cos, target_sin)
        value = value + self.attention(self.norm(value, "norm_cross_attn"), source, "cross_attn",
                                       target_cos, target_sin, source_cos, source_sin)
        hidden = self.linear(self.norm(value, "norm_mlp"), "mlp.0", bias=True)
        return value + self.linear(F.gelu(hidden, approximate="none"), "mlp.2", bias=True)


class AdapterFinal(Weights):
    def __init__(self, weights):
        if set(weights) != {"out_proj.weight", "out_proj.bias", "norm.weight"}:
            raise ContractError("portable adapter final requires projection and norm weights")
        super().__init__(weights)

    def forward(self, value):
        return self.norm(self.linear(value, "out_proj", bias=True), "norm")
