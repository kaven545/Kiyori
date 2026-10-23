"""唯一的显式 checkpoint/LoRA 来源选择；完整 Turbo 不叠加 Turbo LoRA。"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

from anima_toolchain import ContractError, inspect, read_safetensors, verify_file
from turbo_source import canonical_turbo_header


@dataclass(frozen=True)
class ModelRecipe:
    path: Path
    sources: dict
    header: dict
    pairs: list[dict]


def add_recipe_arguments(parser) -> None:
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--base", type=Path, help="Locked Base v1.0 checkpoint")
    group.add_argument("--turbo", type=Path, help="Locked complete Turbo v1.1 checkpoint; no extra Turbo LoRA")
    parser.add_argument("--lora", type=Path, help="Locked Turbo LoRA v0.2, only with --base")


def turbo_sources(lock: dict) -> dict:
    return {"schema_version": 2, "source_verified": True, "recipe": "anima-turbo-v1.1",
            "checkpoint": lock["models"]["turbo"], "checkpoint_tensor_count": 685,
            "dtype_counts": {"BF16": 685}, "canonical_prefix": "model.diffusion_model. -> net.",
            "turbo_lora": None, "lora_target_count": 0, "lora_ranks": [],
            "limits": ["Locked complete Turbo checkpoint; not generation quality or Android execution."]}


def load_recipe(args, lock: dict, *, distilled: bool = False) -> ModelRecipe:
    if (args.base is None) == (args.turbo is None):
        raise ContractError("select exactly one explicit --base or --turbo checkpoint")
    if args.turbo is not None:
        if args.lora is not None:
            raise ContractError("complete Turbo v1.1 cannot be combined with the Turbo LoRA recipe")
        verify_file(args.turbo, lock["models"]["turbo"])
        header = canonical_turbo_header(read_safetensors(args.turbo))
        if len(header["tensors"]) != 685 or any(t["dtype"] != "BF16" for t in header["tensors"].values()):
            raise ContractError("locked Turbo v1.1 requires exactly 685 BF16 tensors")
        return ModelRecipe(args.turbo, turbo_sources(lock), header, [])
    if distilled and args.lora is None:
        raise ContractError("8/12-step recipe requires Base + Turbo LoRA or complete Turbo v1.1")
    sources, header, pairs = inspect(args.base, args.lora, lock)
    return ModelRecipe(args.base, sources, header, pairs)


def validate_sampling_sources(sources: dict, lock: dict) -> str:
    if not isinstance(sources, dict):
        raise ContractError("sampling sources must be an explicit recipe object")
    if "recipe" in sources or "checkpoint" in sources:
        if "turbo" not in lock["models"] or sources != turbo_sources(lock):
            raise ContractError("sampling source differs from the locked complete Turbo recipe")
        return "anima-turbo-v1.1"
    if (sources.get("base") != lock["models"]["base"] or
            sources.get("turbo_lora") != lock["models"]["turbo_lora"] or
            sources.get("source_verified") is False):
        raise ContractError("sampling source differs from the locked Base + Turbo LoRA recipe")
    return "anima-base-v1.0+turbo-lora-v0.2"
