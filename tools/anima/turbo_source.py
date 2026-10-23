"""核验锁定的 Turbo v1.1，并显式映射其官方 checkpoint 命名；不合并额外 LoRA。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from anima_toolchain import ContractError, HERE, read_safetensors, verify_anima, verify_file


def canonical_turbo_header(header: dict) -> dict:
    prefix = "model.diffusion_model."
    tensors = {}
    for name, value in header["tensors"].items():
        if not name.startswith(prefix):
            raise ContractError("Turbo v1.1 requires the explicit model.diffusion_model prefix")
        target = "net." + name[len(prefix):]
        if target in tensors:
            raise ContractError("duplicate canonical Turbo tensor")
        tensors[target] = dict(value)
    result = {**header, "tensors": tensors}
    verify_anima(result)
    return result


def canonicalize_turbo(header: dict, base: dict) -> dict:
    result = canonical_turbo_header(header)
    signature = lambda model: {name: (value["dtype"], value["shape"]) for name, value in model["tensors"].items()}
    if signature(result) != signature(base):
        raise ContractError("Turbo v1.1 tensor names, dtypes or shapes differ from the locked 2B structure")
    # file_offset 继续指向原文件；不重写 4 GB checkpoint，不改变权重值。
    return result


def inspect_turbo(path: Path, base_path: Path, lock: dict) -> tuple[dict, dict]:
    verify_file(path, lock["models"]["turbo"])
    verify_file(base_path, lock["models"]["base"])
    canonical = canonicalize_turbo(read_safetensors(path), read_safetensors(base_path))
    report = {"schema_version": 1, "status": "locked_turbo_source_verified", "source": lock["models"]["turbo"],
              "tensor_count": len(canonical["tensors"]), "dtype": "BF16", "blocks": 28,
              "canonical_prefix": "model.diffusion_model. -> net.", "structure_matches_locked_base": True,
              "quantized": False, "lora_applied": False, "device_executed": False,
              "verification_pending": ["Turbo-specific text/adapter parity", "sampling and calibration",
                                       "MT6991 AOT and Android execution"]}
    return report, canonical


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--turbo", type=Path, required=True)
    parser.add_argument("--base", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    if args.report.exists():
        raise ContractError("Turbo source report already exists")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    report, _ = inspect_turbo(args.turbo, args.base, lock)
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
