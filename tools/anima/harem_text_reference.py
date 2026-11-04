"""以完整、固定身份的 Harem ATXW 权重验证实际 FP16 文本链（宿主 CPU）。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

import torch
from torch.nn import functional as F

from adapter_portable import AdapterFinal, AdapterLayer, auxiliary
from adapter_reference import AdapterReference
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import finite_stats
from harem_containers import read_atxw
from harem_text_contract import TEXT_SOURCE, tensor_contract, validate_index
from qwen_reference import QwenLayer, load_conditions, qwen_auxiliary


class HaremWeights:
    """只加载当前层/实际 embedding 行；完整摘要和前后身份防止混合文件。"""

    def __init__(self, path: Path):
        if sys.byteorder != "little" or path.stat().st_size != TEXT_SOURCE["size"]:
            raise ContractError("Harem text size or host byte order mismatch")
        self.path = path
        self.signature = self._signature()
        if sha256(path) != TEXT_SOURCE["sha256"]:
            raise ContractError("Harem text full SHA-256 mismatch")
        self.index = read_atxw(path)
        validate_index(self.index)
        self.tensors = {tensor.name: tensor for tensor in self.index.tensors}
        self.contract = tensor_contract()
        self.check_unchanged()

    def _signature(self) -> tuple[int, int, int, int]:
        value = self.path.stat()
        return value.st_size, value.st_mtime_ns, value.st_dev, value.st_ino

    def check_unchanged(self, *, full: bool = False) -> None:
        if self._signature() != self.signature or (full and sha256(self.path) != TEXT_SOURCE["sha256"]):
            raise ContractError("Harem text changed during verification")

    def _read(self, offset: int, size: int, shape: tuple[int, ...]) -> torch.Tensor:
        self.check_unchanged()
        with self.path.open("rb") as stream:
            stream.seek(self.index.payload_offset + offset)
            raw = bytearray(stream.read(size))
        if len(raw) != size:
            raise ContractError("Harem text tensor truncated")
        result = torch.frombuffer(raw, dtype=torch.float16).float().reshape(shape)
        finite_stats(result)
        self.check_unchanged()
        return result

    def tensor(self, name: str) -> torch.Tensor:
        if name not in self.tensors:
            raise ContractError("unknown Harem text tensor")
        tensor = self.tensors[name]
        return self._read(tensor.offset, tensor.size, tensor.shape)

    def embeddings(self, name: str, ids: torch.Tensor) -> torch.Tensor:
        if name not in ("q.embed", "a.embed"):
            raise ContractError("unknown Harem embedding")
        tensor = self.tensors[name]
        limit = 512 if name == "q.embed" else 256
        validate_ids(ids, tensor.shape[0], limit)
        return torch.stack([self._read(tensor.offset + token * 2048, 2048, (1024,))
                            for token in ids.flatten().tolist()]).unsqueeze(0)

    def weights(self, prefix: str) -> dict[str, torch.Tensor]:
        return {canonical.removeprefix(prefix): self.tensor(name)
                for name, (canonical, _) in self.contract.items() if canonical.startswith(prefix)}


def validate_ids(ids: torch.Tensor, vocabulary: int, limit: int) -> None:
    if (ids.device.type != "cpu" or ids.dtype != torch.int64 or ids.ndim != 2 or ids.shape[0] != 1 or
            not 1 <= ids.shape[1] <= limit or int(ids.min()) < 0 or int(ids.max()) >= vocabulary):
        raise ContractError("Harem token shape/dtype/device/length/vocabulary mismatch")


def context_256(output: torch.Tensor, ids: torch.Tensor, weights: torch.Tensor) -> torch.Tensor:
    validate_ids(ids, 32128, 256)
    if (output.dtype != torch.float32 or output.device.type != "cpu" or output.shape != (1, ids.shape[1], 1024) or
            weights.dtype != torch.float32 or weights.device.type != "cpu" or weights.shape != (1, ids.shape[1], 1) or
            int(ids[0, -1]) != 1 or float(weights[0, -1, 0]) != 1.0):
        raise ContractError("Harem context requires aligned FP32 values and terminal EOS weight 1")
    finite_stats(output)
    finite_stats(weights)
    value = output * weights
    finite_stats(value)
    # 图合同为 256；禁止以裁剪隐藏 tokenizer 或长提示词的错误。
    return F.pad(value, (0, 0, 0, 256 - ids.shape[1]))


def qwen(weights: HaremWeights, ids: torch.Tensor) -> torch.Tensor:
    validate_ids(ids, 151936, 512)
    auxiliary_inputs = qwen_auxiliary(ids)
    value = weights.embeddings("q.embed", ids)
    for index in range(28):
        layer = QwenLayer(weights.weights(f"model.layers.{index}.")).eval()
        value = layer(value, *auxiliary_inputs)
        finite_stats(value)
        del layer
    result = value * torch.rsqrt(value.square().mean(dim=-1, keepdim=True) + 1e-6) * weights.tensor("q.norm")
    finite_stats(result)
    return result


def adapter(weights: HaremWeights, source: torch.Tensor, ids: torch.Tensor) -> torch.Tensor:
    validate_ids(ids, 32128, 256)
    if (source.dtype != torch.float32 or source.device.type != "cpu" or source.ndim != 3 or
            source.shape[0] != 1 or source.shape[2] != 1024 or not 1 <= source.shape[1] <= 512):
        raise ContractError("Harem Adapter source boundary mismatch")
    finite_stats(source)
    value = weights.embeddings("a.embed", ids)
    positions = (*auxiliary(ids.shape[1]), *auxiliary(source.shape[1]))
    for index in range(6):
        layer = AdapterLayer(weights.weights(f"blocks.{index}.")).eval()
        value = layer(value, source, *positions)
        finite_stats(value)
        del layer
    final = AdapterFinal({canonical: weights.tensor(name) for name, (canonical, _) in weights.contract.items()
                          if name in ("a.out", "a.outb", "a.norm")}).eval()
    return final(value)


def compare(actual: torch.Tensor, expected: torch.Tensor, relative_limit: float) -> dict:
    if actual.shape != expected.shape:
        raise ContractError("Harem reference output shape mismatch")
    finite_stats(actual)
    finite_stats(expected)
    delta = actual.double() - expected.double()
    relative = float(delta.norm() / expected.double().norm().clamp_min(1e-30))
    maximum = float(delta.abs().max())
    if relative > relative_limit or maximum > 1e-2:
        raise ContractError(f"Harem text reference mismatch: relative={relative}, maximum={maximum}")
    return {"relative_rmse": relative, "max_absolute_error": maximum, "passed": True}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--text", type=Path, required=True)
    parser.add_argument("--conditions", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or args.output.exists():
        raise ContractError("requires pinned reference torch and new output directory")
    torch.set_num_threads(8)
    torch.use_deterministic_algorithms(True)
    tracked = ("harem_text_reference.py", "harem_text_contract.py", "harem_containers.py", "qwen_reference.py",
               "adapter_portable.py", "adapter_reference.py", "block_reference.py", "anima_toolchain.py", "source_lock.json")
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    condition_hash = sha256(args.conditions / "report.json")
    _, conditions = load_conditions(args.conditions, lock)
    text = HaremWeights(args.text)
    args.output.mkdir(parents=True)
    cases, artifacts, intermediate = [], {}, []
    with torch.inference_mode():
        for condition in conditions:
            path = args.conditions / condition["file"]
            fixture = torch.load(path, map_location="cpu", weights_only=True)
            if sha256(path) != condition["sha256"]:
                raise ContractError("Harem condition fixture changed")
            hidden = qwen(text, condition["ids"])
            qwen_comparison = compare(hidden, condition["expected"], 1e-5)
            output = adapter(text, hidden, fixture["t5_ids"])
            context = context_256(output, fixture["t5_ids"], fixture["t5_weights"])
            intermediate.append((condition, fixture, hidden, output, context, qwen_comparison))
            print(json.dumps({"qwen_verified": condition["file"], **qwen_comparison}), flush=True)
        # 独立实现使用 fused RMSNorm/另一条 attention 路径，同样读取 Harem 实际 118 个权重。
        independent = AdapterReference({canonical: text.tensor(name) for name, (canonical, _) in text.contract.items()
                                        if name.startswith("a.")}).eval()
        for index, (condition, fixture, hidden, output, context, qwen_comparison) in enumerate(intermediate):
            expected = independent(hidden, fixture["t5_ids"])
            comparison = compare(output, expected, 1e-5)
            weighted = expected * fixture["t5_weights"]
            compare(context[:, :expected.shape[1]], weighted, 1e-5)
            if bool(context[:, expected.shape[1]:].count_nonzero()):
                raise ContractError("Harem context padding is not zero")
            target = args.output / f"condition-{index:02d}.pt"
            torch.save({"qwen_ids": condition["ids"], "t5_ids": fixture["t5_ids"], "t5_weights": fixture["t5_weights"],
                        "qwen_hidden": hidden, "adapter_output": output, "context": context}, target)
            artifacts[target.name] = {"size": target.stat().st_size, "sha256": sha256(target)}
            cases.append({"condition": condition["file"], "qwen_tokens": hidden.shape[1], "target_tokens": output.shape[1],
                          "context_tokens": 256, "qwen": qwen_comparison, "adapter": comparison})
    text.check_unchanged(full=True)
    if (fingerprints != {name: sha256(HERE / name) for name in tracked} or
            sha256(args.conditions / "report.json") != condition_hash or
            any(sha256(args.conditions / item["file"]) != item["sha256"] for item in conditions)):
        raise ContractError("Harem verification sources/conditions changed")
    report = {"schema_version": 1, "status": "harem_text_fp32_cpu_verified", "text_source": TEXT_SOURCE,
              "tensor_count": 428, "context_shape": [1, 256, 1024], "source_sha256": fingerprints,
              "condition_report_sha256": condition_hash, "torch_version": torch.__version__, "cases": cases,
              "artifacts": artifacts, "device_executed": False,
              "limits": ["FP16 storage converted to FP32 CPU mathematics, not NPU execution.",
                         "Adapter independently checks mathematics with actual Harem weights; no closed-engine output reference.",
                         "Tokenizer fixtures supplied by verified upstream CPU reference; no Android Harem installation contract."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "cases": cases}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
