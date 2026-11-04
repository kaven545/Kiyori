"""Anima 2B 的 T=1 DiT block FP32 宿主参考与静态图导出，不执行手机推理。"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import time

import torch
from torch import nn
from torch.nn import functional as F

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from model_recipe import add_recipe_arguments, load_recipe


def finite_stats(value: torch.Tensor) -> dict:
    if not value.numel() or not bool(torch.isfinite(value).all()):
        raise ContractError("empty or non-finite activation")
    # 统计使用 double，避免仅统计平方就因 FP32 大残差溢出。
    return {"shape": list(value.shape), "absmax": float(value.abs().max()),
            "rms": float(value.double().square().mean().sqrt())}


def rotate_split_half(value: torch.Tensor, cosine: torch.Tensor, sine: torch.Tensor) -> torch.Tensor:
    first, second = value.chunk(2, dim=-1)
    return torch.cat((first * cosine - second * sine, first * sine + second * cosine), dim=-1)


def attention_math(query: torch.Tensor, key: torch.Tensor, value: torch.Tensor) -> torch.Tensor:
    """显式 math 形式便于后续拆成 NPU 基础算子，维度为 B,H,N,D。"""
    scores = (query @ key.transpose(-1, -2)) * (query.shape[-1] ** -0.5)
    return scores.softmax(dim=-1) @ value


class AnimaBlockReference(nn.Module):
    def __init__(self, weights: dict[str, torch.Tensor], heads: int = 16, gelu_approximate: str = "none") -> None:
        super().__init__()
        if gelu_approximate not in ("none", "tanh"):
            raise ContractError("unsupported explicit GELU approximation")
        self.gelu_approximate = gelu_approximate
        self.heads = heads
        self.dimension = weights["self_attn.q_proj.weight"].shape[0]
        self.head_dimension = self.dimension // heads
        if self.dimension % heads or self.head_dimension % 2:
            raise ContractError("block requires an even head dimension")
        self.capture = False
        self.activation_stats: dict[str, dict] = {}
        for name, value in weights.items():
            self.register_buffer(name.replace(".", "__"), value)

    def weight(self, name: str) -> torch.Tensor:
        return getattr(self, name.replace(".", "__"))

    def observe(self, name: str, value: torch.Tensor) -> None:
        if self.capture:
            detached = value.detach()
            if not bool(torch.isfinite(detached).all()):
                raise ContractError(f"non-finite activation: {name}")
            self.activation_stats[name] = {
                "shape": list(value.shape), "absmax": float(detached.abs().max()),
                "rms": float(detached.square().mean().sqrt()),
            }

    def linear(self, value: torch.Tensor, name: str) -> torch.Tensor:
        self.observe(name + ".input", value)
        return F.linear(value, self.weight(name + ".weight"))

    def modulation(self, embedding: torch.Tensor, adaln: torch.Tensor, name: str) -> tuple:
        hidden = self.linear(F.silu(embedding), "adaln_modulation_" + name + ".1")
        combined = self.linear(hidden, "adaln_modulation_" + name + ".2") + adaln
        return combined.chunk(3, dim=-1)

    def attention(self, value: torch.Tensor, context: torch.Tensor, name: str,
                  cosine: torch.Tensor | None = None, sine: torch.Tensor | None = None) -> torch.Tensor:
        batch, tokens, _ = value.shape
        context_tokens = context.shape[1]
        query = self.linear(value, name + ".q_proj").reshape(batch, tokens, self.heads, self.head_dimension)
        key = self.linear(context, name + ".k_proj").reshape(batch, context_tokens, self.heads, self.head_dimension)
        values = self.linear(context, name + ".v_proj").reshape(batch, context_tokens, self.heads, self.head_dimension)
        query = F.rms_norm(query, (self.head_dimension,), self.weight(name + ".q_norm.weight"), eps=1e-6)
        key = F.rms_norm(key, (self.head_dimension,), self.weight(name + ".k_norm.weight"), eps=1e-6)
        if cosine is not None:
            query = rotate_split_half(query, cosine, sine)
            key = rotate_split_half(key, cosine, sine)
        self.observe(name + ".q_normalized", query)
        self.observe(name + ".k_normalized", key)
        result = attention_math(query.transpose(1, 2), key.transpose(1, 2), values.transpose(1, 2))
        result = result.transpose(1, 2).reshape(batch, tokens, self.dimension)
        return self.linear(result, name + ".output_proj")

    def forward(self, image: torch.Tensor, embedding: torch.Tensor, context: torch.Tensor,
                adaln: torch.Tensor, cosine: torch.Tensor, sine: torch.Tensor) -> torch.Tensor:
        shift, scale, gate = self.modulation(embedding, adaln, "self_attn")
        value = F.layer_norm(image, (self.dimension,), eps=1e-6) * (1 + scale) + shift
        image = image + gate * self.attention(value, value, "self_attn", cosine, sine)
        self.observe("self_residual", image)
        shift, scale, gate = self.modulation(embedding, adaln, "cross_attn")
        value = F.layer_norm(image, (self.dimension,), eps=1e-6) * (1 + scale) + shift
        image = image + gate * self.attention(value, context, "cross_attn")
        self.observe("cross_residual", image)
        shift, scale, gate = self.modulation(embedding, adaln, "mlp")
        value = F.layer_norm(image, (self.dimension,), eps=1e-6) * (1 + scale) + shift
        value = self.linear(F.gelu(self.linear(value, "mlp.layer1"), approximate=self.gelu_approximate), "mlp.layer2")
        result = image + gate * value
        self.observe("block_output", result)
        return result


def load_tensors(base_path: Path, base: dict, lora_path: Path | None,
                 pairs: list[dict], names: list[str]) -> dict[str, torch.Tensor]:
    """按需读取同一套 BF16/预合并规则；完整 DiT 不同时持有全部 FP32 权重。"""
    if not names or len(set(names)) != len(names) or any(name not in base["tensors"] for name in names):
        raise ContractError("tensor selection must be nonempty, unique and present in source")
    mapped_pairs = {pair["target"]: pair for pair in pairs}
    if lora_path is None and any(name in mapped_pairs for name in names):
        raise ContractError("selected LoRA target requires its source file")
    def load(stream, tensor: dict) -> torch.Tensor:
        start, end = tensor["data_offsets"]
        stream.seek(tensor["file_offset"])
        raw = bytearray(stream.read(end - start))
        if len(raw) != end - start or tensor["dtype"] != "BF16":
            raise ContractError("truncated or non-BF16 tensor source")
        result = torch.frombuffer(raw, dtype=torch.bfloat16).reshape(tensor["shape"]).float()
        if not bool(torch.isfinite(result).all()):
            raise ContractError("non-finite source tensor")
        return result
    result = {}
    with base_path.open("rb") as base_stream:
        lora_stream = lora_path.open("rb") if lora_path else None
        try:
            for name in names:
                tensor = base["tensors"][name]
                weight = load(base_stream, tensor)
                if name in mapped_pairs:
                    pair = mapped_pairs[name]
                    weight = weight + load(lora_stream, pair["b"]) @ load(lora_stream, pair["a"])
                if not bool(torch.isfinite(weight).all()):
                    raise ContractError("non-finite merged tensor")
                result[name] = weight
        finally:
            if lora_stream is not None:
                lora_stream.close()
    return result


def load_block(base_path: Path, base: dict, lora_path: Path | None, pairs: list[dict], block: int) -> dict:
    prefix = f"net.blocks.{block}."
    names = [name for name in base["tensors"] if name.startswith(prefix)]
    if not 0 <= block < 28 or len(names) != 20:
        raise ContractError("expected 20 tensors in official Anima 2B block")
    return {name.removeprefix(prefix): tensor
            for name, tensor in load_tensors(base_path, base, lora_path, pairs, names).items()}


def fixture_inputs(grid: int, context_tokens: int, seed: int) -> tuple:
    generator = torch.Generator(device="cpu").manual_seed(seed)
    random = lambda *shape: torch.randn(shape, generator=generator, dtype=torch.float32)
    # T=1 的三轴 split-half RoPE：44 temporal、42 height、42 width，共 128 维。
    spatial = torch.arange(0, 42, 2, dtype=torch.float32) / 42
    temporal = torch.zeros((grid, grid, 22), dtype=torch.float32)
    frequencies = 10000.0 ** -spatial
    y = torch.arange(grid, dtype=torch.float32)[:, None, None] * frequencies
    x = torch.arange(grid, dtype=torch.float32)[None, :, None] * frequencies
    angle = torch.cat((temporal, y.expand(grid, grid, 21), x.expand(grid, grid, 21)), dim=-1)
    angle = angle.reshape(1, grid * grid, 1, 64)
    return (random(1, grid * grid, 2048), random(1, 1, 2048), random(1, context_tokens, 1024),
            random(1, 1, 6144), angle.cos(), angle.sin())


def quantize_weights(module: AnimaBlockReference) -> dict:
    errors = {}
    for name, tensor in list(module.named_buffers()):
        if tensor.ndim != 2:
            continue
        scale = tensor.abs().amax(dim=1, keepdim=True) / 127
        scale = torch.where(scale > 0, scale, torch.ones_like(scale))
        # 与 C++ lround 相同的 nearest/half-away-from-zero，不使用 bankers rounding。
        normalized = tensor / scale
        quantized = normalized.sign() * (normalized.abs() + 0.5).floor()
        dequantized = quantized.clamp(-127, 127) * scale
        errors[name.replace("__", ".")] = float(((tensor - dequantized).square().sum() / tensor.square().sum()).sqrt())
        setattr(module, name, dequantized)
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--block", type=int, choices=range(28), default=0)
    parser.add_argument("--grid", type=int, choices=(2, 4, 8, 16, 32), default=32)
    parser.add_argument("--context-tokens", type=int, choices=(16, 128, 512), default=512)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--threads", type=int, default=min(8, os.cpu_count() or 1))
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--export", action="store_true", help="Save a static torch.export program for later lowering")
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 64:
        raise ContractError(f"requires pinned torch {REFERENCE_TORCH_VERSION} and 1..64 CPU threads")
    if args.output.exists():
        raise ContractError("reference output already exists")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    module = AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, args.block)).eval()
    inputs = fixture_inputs(args.grid, args.context_tokens, args.seed)
    args.output.mkdir(parents=True)
    module.capture = True
    started = time.perf_counter()
    with torch.inference_mode():
        expected = module(*inputs)
    elapsed = time.perf_counter() - started
    activations = dict(module.activation_stats)
    module.capture = False
    module.activation_stats = {}
    torch.save({"inputs": inputs, "output": expected}, args.output / "reference.pt")
    operations = []
    if args.export:
        exported = torch.export.export(module, inputs, strict=True)
        torch.export.save(exported, args.output / "block.pt2")
        operations = sorted({str(node.target) for node in exported.graph.nodes if node.op == "call_function"})
        with torch.inference_mode():
            actual = exported.module()(*inputs)
        torch.testing.assert_close(actual, expected, atol=1e-5, rtol=1e-5)
    with torch.inference_mode():
        weight_errors = quantize_weights(module)
        simulated = module(*inputs)
    if not bool(torch.isfinite(simulated).all()):
        raise ContractError("non-finite quantized-weight block output")
    relative_rmse = float(((simulated - expected).square().sum() / expected.square().sum()).sqrt())
    report = {
        "schema_version": 1, "sources": sources, "torch_version": torch.__version__,
        "reference_source_sha256": sha256(Path(__file__)), "block": args.block,
        "grid": args.grid, "context_tokens": args.context_tokens, "seed": args.seed,
        "threads": args.threads, "host_reference_seconds": elapsed,
        "activation_stats": activations, "weight_quantization_errors": weight_errors,
        "weight_only_block_output_relative_rmse": relative_rmse, "exported_operators": operations,
        "artifacts": {p.name: {"size": p.stat().st_size, "sha256": sha256(p)} for p in args.output.iterdir() if p.is_file()},
        "device_executed": False, "activation_calibrated_for_generation": False,
        "limits": ["Synthetic block inputs; not an image quality or real-prompt calibration result.",
                   "Weight-only dequantized FP32 simulation; not W8A16 NPU numerical validation.",
                   "Static torch.export is an intermediate graph, not a Neuron model."],
    }
    (args.output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "host_reference_seconds": elapsed,
                      "weight_only_relative_rmse": relative_rmse, "exported_operators": operations}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
