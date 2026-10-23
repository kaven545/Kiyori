"""固定 Anima Qwen3 0.6B 的独立 FP32 层数学与有界 embedding 读取。"""

from __future__ import annotations

import json
from pathlib import Path

import torch
from torch import nn
from torch.nn import functional as F

from anima_toolchain import ContractError, sha256
from block_reference import finite_stats, rotate_split_half


QWEN_SHAPES = {
    "input_layernorm.weight": (1024,), "post_attention_layernorm.weight": (1024,),
    "self_attn.q_proj.weight": (2048, 1024), "self_attn.k_proj.weight": (1024, 1024),
    "self_attn.v_proj.weight": (1024, 1024), "self_attn.o_proj.weight": (1024, 2048),
    "self_attn.q_norm.weight": (128,), "self_attn.k_norm.weight": (128,),
    "mlp.gate_proj.weight": (3072, 1024), "mlp.up_proj.weight": (3072, 1024),
    "mlp.down_proj.weight": (1024, 3072),
}


class QwenLayer(nn.Module):
    def __init__(self, weights: dict[str, torch.Tensor]):
        super().__init__()
        if set(weights) != set(QWEN_SHAPES):
            raise ContractError("Qwen layer requires exactly 11 fixed tensors")
        for name, shape in QWEN_SHAPES.items():
            value = weights[name]
            if tuple(value.shape) != shape or value.dtype != torch.float32 or value.device.type != "cpu":
                raise ContractError("Qwen tensor shape/dtype/device mismatch")
            finite_stats(value)
            self.register_buffer(name.replace(".", "__"), value)

    def weight(self, name: str) -> torch.Tensor:
        return getattr(self, name.replace(".", "__"))

    def norm(self, value, name):
        # 显式基础算子可导出至固定 MNN；与上游 fused FP32 RMSNorm 的差异单独核验。
        return value * torch.rsqrt(value.square().mean(dim=-1, keepdim=True) + 1e-6) * self.weight(name)

    def linear(self, value, name):
        return F.linear(value, self.weight(name))

    def forward(self, hidden, bias, cosine, sine):
        count = hidden.shape[1]
        value = self.norm(hidden, "input_layernorm.weight")
        q = self.linear(value, "self_attn.q_proj.weight").reshape(1, count, 16, 128).transpose(1, 2)
        k = self.linear(value, "self_attn.k_proj.weight").reshape(1, count, 8, 128).transpose(1, 2)
        v = self.linear(value, "self_attn.v_proj.weight").reshape(1, count, 8, 128).transpose(1, 2)
        q = rotate_split_half(self.norm(q, "self_attn.q_norm.weight"), cosine, sine)
        k = rotate_split_half(self.norm(k, "self_attn.k_norm.weight"), cosine, sine)
        # GQA 每个 KV 头对应连续两个 Q 头；不能误用循环拼接的头序。
        k = k.repeat_interleave(2, dim=1)
        v = v.repeat_interleave(2, dim=1)
        scores = (q @ k.transpose(-1, -2)) * (128 ** -0.5) + bias
        attended = (scores.softmax(dim=-1) @ v).transpose(1, 2).reshape(1, count, 2048)
        value = hidden + self.linear(attended, "self_attn.o_proj.weight")
        normalized = self.norm(value, "post_attention_layernorm.weight")
        gate = F.silu(self.linear(normalized, "mlp.gate_proj.weight"))
        return value + self.linear(gate * self.linear(normalized, "mlp.up_proj.weight"), "mlp.down_proj.weight")


def qwen_auxiliary(ids: torch.Tensor) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor]:
    if (ids.dtype != torch.int64 or ids.ndim != 2 or ids.shape[0] != 1 or not 1 <= ids.shape[1] <= 512 or
            int(ids.min()) < 0 or int(ids.max()) >= 151936 or bool((ids == 151643).any())):
        raise ContractError("Qwen experiment requires batch 1, 1..512 non-padding vocabulary IDs")
    count = ids.shape[1]
    bias = torch.full((1, 1, count, count), torch.finfo(torch.float32).min / 4).triu(1)
    frequency = 1 / (1000000.0 ** (torch.arange(0, 128, 2, dtype=torch.float32) / 128))
    angle = (torch.arange(count, dtype=torch.float32)[:, None] * frequency).reshape(1, 1, count, 64)
    return bias, angle.cos(), angle.sin()


def selected_embeddings(path: Path, header: dict, ids: torch.Tensor) -> torch.Tensor:
    qwen_auxiliary(ids)
    row = header["tensors"]["model.embed_tokens.weight"]
    if row["dtype"] != "BF16" or row["shape"] != [151936, 1024]:
        raise ContractError("expected fixed BF16 Qwen embedding table")
    values = []
    with path.open("rb") as stream:
        for token in ids.flatten().tolist():
            stream.seek(row["file_offset"] + token * 2048)
            raw = bytearray(stream.read(2048))
            if len(raw) != 2048:
                raise ContractError("Qwen embedding row truncated")
            values.append(torch.frombuffer(raw, dtype=torch.bfloat16).float())
    result = torch.stack(values).unsqueeze(0)
    finite_stats(result)
    return result


def load_conditions(root: Path, lock: dict) -> tuple[dict, list[dict]]:
    origin = json.loads((root / "report.json").read_text(encoding="utf-8"))
    if (origin.get("status") != "upstream_conditions_exported" or origin.get("device") != "cpu" or
            origin.get("text_encoder") != lock["models"]["text_encoder"] or
            origin.get("text_reference") != lock["text_reference"]):
        raise ContractError("Qwen condition reference identity mismatch")
    records = origin.get("conditions", [])
    if not 1 <= len(records) <= 32 or len({row["file"] for row in records}) != len(records):
        raise ContractError("Qwen requires 1..32 unique condition fixtures")
    loaded = []
    for row in records:
        path = root / row["file"]
        if Path(row["file"]).name != row["file"] or path.stat().st_size != row["size"] or sha256(path) != row["sha256"]:
            raise ContractError("Qwen condition fixture file mismatch")
        value = torch.load(path, weights_only=True, map_location="cpu")
        ids = torch.tensor([row["qwen_token_ids"]], dtype=torch.int64)
        qwen_auxiliary(ids)
        hidden = value["qwen_hidden"]
        if hidden.shape != (1, ids.shape[1], 1024) or hidden.dtype != torch.float32:
            raise ContractError("Qwen reference hidden boundary mismatch")
        finite_stats(hidden)
        loaded.append({"file": row["file"], "sha256": row["sha256"], "ids": ids, "expected": hidden})
    return origin, loaded
