"""Anima LLMAdapter 的自有 FP32 参考，文本编码输入由独立工具提供。"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import torch
from torch import nn
from torch.nn import functional as F

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import attention_math, finite_stats, load_tensors, rotate_split_half
from model_recipe import add_recipe_arguments, load_recipe


class AdapterReference(nn.Module):
    def __init__(self, weights: dict[str, torch.Tensor], layers: int = 6, heads: int = 16) -> None:
        super().__init__()
        self.layers, self.heads = layers, heads
        self.dimension = weights["embed.weight"].shape[1]
        self.head_dimension = self.dimension // heads
        if self.dimension % heads or self.head_dimension % 2 or layers < 1:
            raise ContractError("adapter requires positive layers and even head dimension")
        for name, value in weights.items():
            self.register_buffer(name.replace(".", "__"), value)

    def weight(self, name: str) -> torch.Tensor:
        return getattr(self, name.replace(".", "__"))

    def linear(self, value: torch.Tensor, name: str, bias: bool = False) -> torch.Tensor:
        return F.linear(value, self.weight(name + ".weight"), self.weight(name + ".bias") if bias else None)

    def norm(self, value: torch.Tensor, name: str) -> torch.Tensor:
        return F.rms_norm(value, (value.shape[-1],), self.weight(name + ".weight"), eps=1e-6)

    def rope(self, tokens: int) -> tuple[torch.Tensor, torch.Tensor]:
        frequency = 1 / (10000 ** (torch.arange(0, self.head_dimension, 2, dtype=torch.float32) / self.head_dimension))
        angle = (torch.arange(tokens, dtype=torch.float32)[:, None] * frequency).reshape(1, tokens, 1, -1)
        return angle.cos(), angle.sin()

    def attention(self, value: torch.Tensor, context: torch.Tensor, name: str) -> torch.Tensor:
        query = self.linear(value, name + ".q_proj").reshape(1, value.shape[1], self.heads, self.head_dimension)
        key = self.linear(context, name + ".k_proj").reshape(1, context.shape[1], self.heads, self.head_dimension)
        values = self.linear(context, name + ".v_proj").reshape(1, context.shape[1], self.heads, self.head_dimension)
        query = rotate_split_half(self.norm(query, name + ".q_norm"), *self.rope(value.shape[1]))
        key = rotate_split_half(self.norm(key, name + ".k_norm"), *self.rope(context.shape[1]))
        output = attention_math(query.transpose(1, 2), key.transpose(1, 2), values.transpose(1, 2))
        return self.linear(output.transpose(1, 2).reshape(1, value.shape[1], self.dimension), name + ".o_proj")

    def forward(self, source: torch.Tensor, target_ids: torch.Tensor) -> torch.Tensor:
        if (source.ndim != 3 or source.shape[0] != 1 or source.shape[-1] != self.dimension or
                not 1 <= source.shape[1] <= 512 or source.dtype != torch.float32 or source.device.type != "cpu" or
                target_ids.ndim != 2 or target_ids.shape[0] != 1 or not 1 <= target_ids.shape[1] <= 512 or
                target_ids.dtype != torch.int64 or target_ids.device.type != "cpu" or
                int(target_ids.min()) < 0 or int(target_ids.max()) >= self.weight("embed.weight").shape[0]):
            raise ContractError("adapter requires unmasked FP32 source and valid int64 target IDs, batch 1, lengths 1..512")
        finite_stats(source)
        value = F.embedding(target_ids, self.weight("embed.weight"))
        for index in range(self.layers):
            name = f"blocks.{index}"
            normalized = self.norm(value, name + ".norm_self_attn")
            value = value + self.attention(normalized, normalized, name + ".self_attn")
            value = value + self.attention(self.norm(value, name + ".norm_cross_attn"), source, name + ".cross_attn")
            hidden = self.linear(self.norm(value, name + ".norm_mlp"), name + ".mlp.0", bias=True)
            value = value + self.linear(F.gelu(hidden, approximate="none"), name + ".mlp.2", bias=True)
            finite_stats(value)
        result = self.norm(self.linear(value, "out_proj", bias=True), "norm")
        finite_stats(result)
        return result


def weighted_context(adapter_output: torch.Tensor, weights: torch.Tensor) -> torch.Tensor:
    if (adapter_output.ndim != 3 or adapter_output.shape[0] != 1 or not 1 <= adapter_output.shape[1] <= 512 or
            weights.shape != (1, adapter_output.shape[1], 1) or weights.dtype != torch.float32 or
            adapter_output.dtype != torch.float32 or adapter_output.device.type != "cpu" or weights.device.type != "cpu"):
        raise ContractError("T5 weights must align exactly with adapter target tokens")
    finite_stats(weights)
    result = adapter_output * weights
    finite_stats(result)
    return F.pad(result, (0, 0, 0, 512 - result.shape[1]))


def load_verified_context(root: Path, index: int, sources: dict) -> tuple[torch.Tensor, dict]:
    report = json.loads((root / "report.json").read_text(encoding="utf-8"))
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    comparisons = report.get("comparisons", [])
    if (report.get("status") != "adapter_verified" or report.get("sources") != sources or
            report.get("text_encoder") != lock["models"]["text_encoder"] or
            not 1 <= len(comparisons) <= 32 or not 0 <= index < len(comparisons) or
            any(item.get("passed") is not True or not math.isfinite(item["relative_rmse"]) or
                not 0 <= item["relative_rmse"] <= 1e-5 for item in comparisons)):
        raise ContractError("context requires successful independent adapter verification with matching sources")
    filename = comparisons[index]["file"]
    if Path(filename).name != filename or sha256(root / filename) != report["artifacts"][filename]["sha256"]:
        raise ContractError("verified context fixture name/hash mismatch")
    fixture = torch.load(root / filename, map_location="cpu", weights_only=True)
    context = fixture["context"]
    if context.shape != (1, 512, 1024) or context.dtype != torch.float32:
        raise ContractError("verified context must be FP32 [1,512,1024]")
    finite_stats(context)
    return context, {"type": "verified_adapter_real_prompt", "index": index,
        "adapter_report_sha256": sha256(root / "report.json"),
        "context_sha256": report["artifacts"][filename]["sha256"],
        "condition_report_sha256": report["condition_report_sha256"], "text_encoder": report["text_encoder"]}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--conditions", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or args.output.exists():
        raise ContractError("requires pinned reference torch and new output directory")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    origin = json.loads((args.conditions / "report.json").read_text(encoding="utf-8"))
    if (origin["sources"] != sources or origin["text_encoder"] != lock["models"]["text_encoder"] or
            origin.get("text_reference") != lock["text_reference"]):
        raise ContractError("condition source identity mismatch")
    records = origin.get("conditions", [])
    if not 1 <= len(records) <= 32 or len({item["file"] for item in records}) != len(records):
        raise ContractError("condition manifest requires 1..32 unique fixtures")
    args.output.mkdir(parents=True)
    torch.set_num_threads(8)
    torch.use_deterministic_algorithms(True)
    prefix = "net.llm_adapter."
    names = [name for name in base["tensors"] if name.startswith(prefix)]
    if len(names) != 118:
        raise ContractError("expected 118 official adapter tensors")
    module = AdapterReference({name.removeprefix(prefix): value for name, value in
        load_tensors(recipe.path, base, args.lora, pairs, names).items()}).eval()
    comparisons, artifacts = [], {}
    with torch.inference_mode():
        for record in records:
            filename = record["file"]
            if Path(filename).name != filename or sha256(args.conditions / filename) != record["sha256"]:
                raise ContractError("condition fixture name/hash mismatch")
            fixture = torch.load(args.conditions / filename, map_location="cpu", weights_only=True)
            output = module(fixture["qwen_hidden"], fixture["t5_ids"])
            context = weighted_context(output, fixture["t5_weights"])
            expected = fixture["adapter_output"]
            relative = float(((output.double() - expected.double()).square().sum() / expected.double().square().sum()).sqrt())
            maximum = float((output - expected).abs().max())
            comparisons.append({"file": filename, "relative_rmse": relative, "max_absolute_error": maximum,
                                "passed": relative <= 1e-5})
            if relative > 1e-5 or not torch.isfinite(torch.tensor(relative)):
                raise ContractError("independent adapter reference mismatch")
            torch.testing.assert_close(context, fixture["context"], atol=1e-4, rtol=1e-4)
            target = args.output / filename
            torch.save({"context": context}, target)
            artifacts[filename] = {"size": target.stat().st_size, "sha256": sha256(target)}
    report = {"schema_version": 1, "status": "adapter_verified", "sources": sources,
        "text_encoder": origin["text_encoder"], "condition_report_sha256": sha256(args.conditions / "report.json"),
        "source_sha256": sha256(Path(__file__)), "torch_version": torch.__version__,
        "comparisons": comparisons, "relative_rmse_limit": 1e-5,
        "artifacts": artifacts, "device_executed": False,
        "limits": ["Qwen hidden states supplied by ComfyUI CPU reference; not an Android text encoder.",
                   "Adapter FP32 reference only; no W8A16 or NPU execution."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "comparisons": comparisons}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
