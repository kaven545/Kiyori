"""Anima 2B 的完整 28 层 FP32 去噪前向参考；不执行文本编码、采样或 VAE。"""

from __future__ import annotations

import argparse
from collections.abc import Callable
import json
import math
import os
from pathlib import Path
import time

import torch
from torch.nn import functional as F

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import AnimaBlockReference, finite_stats, load_block, load_tensors
from model_recipe import add_recipe_arguments, load_recipe


OUTER_NAMES = (
    "net.x_embedder.proj.1.weight", "net.t_embedder.1.linear_1.weight",
    "net.t_embedder.1.linear_2.weight", "net.t_embedding_norm.weight",
    "net.final_layer.adaln_modulation.1.weight", "net.final_layer.adaln_modulation.2.weight",
    "net.final_layer.linear.weight",
)


def patchify(latent: torch.Tensor) -> torch.Tensor:
    if (latent.ndim != 4 or latent.shape[0:2] != (1, 16) or
            min(latent.shape[2:]) < 2 or any(size % 2 for size in latent.shape[2:]) or
            latent.dtype != torch.float32 or latent.device.type != "cpu"):
        raise ContractError("reference requires CPU FP32 latent [1,16,even H,even W]")
    finite_stats(latent)
    _, _, height, width = latent.shape
    padded = torch.cat((latent, torch.zeros_like(latent[:, :1])), dim=1)
    # 输入 patch 是 channel-major；不能直接复用输出的 patch-major 排列。
    return padded.reshape(1, 17, height // 2, 2, width // 2, 2).permute(
        0, 2, 4, 1, 3, 5).reshape(1, height * width // 4, 68)


def unpatchify(tokens: torch.Tensor, height: int, width: int) -> torch.Tensor:
    if height < 1 or width < 1 or tokens.shape != (1, height * width, 64):
        raise ContractError("output patches require [1,H*W,2*2*16]")
    return tokens.reshape(1, height, width, 2, 2, 16).permute(
        0, 5, 1, 3, 2, 4).reshape(1, 16, height * 2, width * 2)


def time_embedding(timestep: float, dimension: int = 2048) -> torch.Tensor:
    if not math.isfinite(timestep) or not 0 <= timestep <= 1 or dimension < 2 or dimension % 2:
        raise ContractError("Anima flow timestep must be finite in [0,1], with even embedding dimension")
    exponent = -math.log(10000) * torch.arange(dimension // 2, dtype=torch.float32) / (dimension // 2)
    angle = timestep * exponent.exp()
    return torch.cat((angle.cos(), angle.sin())).reshape(1, 1, dimension)


def image_rope(height: int, width: int) -> tuple[torch.Tensor, torch.Tensor]:
    if height < 1 or width < 1:
        raise ContractError("RoPE grid must be positive")
    # 官方 2B 配置：head=128，T/H/W=44/42/42，H/W NTK 外推比例为 4。
    spatial_range = torch.arange(0, 42, 2, dtype=torch.float32) / 42
    frequency = 1 / ((10000 * 4 ** (42 / 40)) ** spatial_range)
    temporal = torch.zeros(height, width, 22)
    rows = torch.arange(height, dtype=torch.float32)[:, None, None] * frequency
    columns = torch.arange(width, dtype=torch.float32)[None, :, None] * frequency
    angle = torch.cat((temporal, rows.expand(height, width, 21),
                       columns.expand(height, width, 21)), dim=-1).reshape(1, height * width, 1, 64)
    return angle.cos(), angle.sin()


def prepare_dit_inputs(weights: dict[str, torch.Tensor], latent: torch.Tensor,
                       timestep: float, context: torch.Tensor) -> tuple:
    """共享完全相同的前处理，允许校准按层遍历多个真实采样输入。"""
    if (context.ndim != 3 or context.shape[0] != 1 or context.shape[2] != 1024 or
            not 1 <= context.shape[1] <= 512 or context.dtype != torch.float32 or context.device.type != "cpu"):
        raise ContractError("reference context requires CPU FP32 [1,1..512,1024]")
    finite_stats(context)
    height, width = latent.shape[-2] // 2, latent.shape[-1] // 2
    image = F.linear(patchify(latent), weights[OUTER_NAMES[0]])
    dimension = image.shape[-1]
    sample = time_embedding(timestep, dimension)
    shared = F.linear(F.silu(F.linear(sample, weights[OUTER_NAMES[1]])), weights[OUTER_NAMES[2]])
    # AdaLN LoRA 模式返回原始正弦 embedding；linear_1 hidden 只用于 shared AdaLN。
    embedding = F.rms_norm(sample, (dimension,), weights[OUTER_NAMES[3]], eps=1e-6)
    cosine, sine = image_rope(height, width)
    return image, embedding, context, shared, cosine, sine


def finish_dit(weights: dict[str, torch.Tensor], image: torch.Tensor, embedding: torch.Tensor,
               shared: torch.Tensor, height: int, width: int) -> torch.Tensor:
    dimension = image.shape[-1]
    combined = F.linear(F.linear(F.silu(embedding), weights[OUTER_NAMES[4]]), weights[OUTER_NAMES[5]])
    shift, scale = (combined + shared[:, :, :2 * dimension]).chunk(2, dim=-1)
    image = F.layer_norm(image, (dimension,), eps=1e-6) * (1 + scale) + shift
    return unpatchify(F.linear(image, weights[OUTER_NAMES[6]]), height, width)


def forward_dit(weights: dict[str, torch.Tensor], load_module: Callable,
                latent: torch.Tensor, timestep: float, context: torch.Tensor,
                observe: Callable[[str, torch.Tensor], None]) -> torch.Tensor:
    image, embedding, context, shared, cosine, sine = prepare_dit_inputs(weights, latent, timestep, context)
    for name, value in (("patch_embedding", image), ("time_embedding", embedding), ("shared_adaln", shared)):
        observe(name, value)
    for index in range(28):
        module = load_module(index)
        image = module(image, embedding, context, shared, cosine, sine)
        observe(f"block_{index:02d}", image)
        del module
    result = finish_dit(weights, image, embedding, shared, latent.shape[-2] // 2, latent.shape[-1] // 2)
    observe("prediction", result)
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--latent-height", type=int, choices=(8, 16, 32, 64), default=64)
    parser.add_argument("--latent-width", type=int, choices=(8, 16, 32, 64), default=64)
    parser.add_argument("--context-tokens", type=int, choices=(16, 128, 512), default=512)
    parser.add_argument("--conditions", type=Path, help="Verified AdapterReference output directory")
    parser.add_argument("--condition-index", type=int, default=0)
    parser.add_argument("--timestep", type=float, default=0.5)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--threads", type=int, default=min(8, os.cpu_count() or 1))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 64:
        raise ContractError(f"requires pinned torch {REFERENCE_TORCH_VERSION} and 1..64 CPU threads")
    time_embedding(args.timestep)
    if args.output.exists():
        raise ContractError("reference output already exists")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    args.output.mkdir(parents=True)
    generator = torch.Generator().manual_seed(args.seed)
    latent = torch.randn(1, 16, args.latent_height, args.latent_width, generator=generator)
    context_origin = {"type": "synthetic_random"}
    if args.conditions is not None:
        from adapter_reference import load_verified_context
        context, context_origin = load_verified_context(args.conditions, args.condition_index, sources)
    else:
        if args.condition_index != 0:
            raise ContractError("condition index requires a verified conditions directory")
        context = torch.randn(1, args.context_tokens, 1024, generator=generator)
    stats, block_stats, timings = {}, {}, {}
    def observe(name: str, value: torch.Tensor) -> None:
        stats[name] = finite_stats(value)
        # 失败也保留已完成层的证据，但没有最终成功报告。
        (args.output / "progress.json").write_text(json.dumps(stats, indent=2) + "\n", encoding="utf-8", newline="\n")
        print(json.dumps({"activation": name, **stats[name]}), flush=True)
    def load_module(index: int) -> Callable:
        started = time.perf_counter()
        module = AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, index)).eval()
        module.capture = True
        timings[str(index)] = {"load_seconds": time.perf_counter() - started}
        def execute(*inputs):
            started = time.perf_counter()
            output = module(*inputs)
            timings[str(index)]["forward_seconds"] = time.perf_counter() - started
            block_stats[str(index)] = module.activation_stats
            return output
        return execute
    started = time.perf_counter()
    with torch.inference_mode():
        weights = load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES))
        prediction = forward_dit(weights, load_module, latent, args.timestep, context, observe)
    elapsed = time.perf_counter() - started
    fixture = args.output / "reference.pt"
    torch.save({"latent": latent, "context": context, "timestep": args.timestep, "prediction": prediction}, fixture)
    report = {
        "schema_version": 1, "status": "host_reference_completed", "sources": sources,
        "source_sha256": {name: sha256(HERE / name) for name in ("dit_reference.py", "block_reference.py", "anima_toolchain.py")},
        "torch_version": torch.__version__, "threads": args.threads, "seed": args.seed,
        "timestep": args.timestep, "blocks_executed": 28, "gelu": "erf", "precision": "fp32",
        "spatial_rope_extrapolation_ratio": 4, "latent_downscale": 8, "patch_spatial": 2,
        "context_origin": context_origin, "host_seconds_including_weight_load": elapsed,
        "activations": stats, "block_activations": block_stats, "block_timings": timings,
        "artifacts": {fixture.name: {"size": fixture.stat().st_size, "sha256": sha256(fixture)}},
        "device_executed": False, "verification_pending": ["independent upstream full-model parity",
            "text encoder and adapter Android execution", "sampling and VAE image generation",
            "all-layer W8A16 calibration and device numerical execution"],
    }
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "host_seconds": elapsed, "blocks_executed": 28}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
