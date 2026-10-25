"""首个可安装 Anima 2B/MT6991/512 模型包的封闭文件与元数据合同。"""

from __future__ import annotations

import json
import re

from anima_toolchain import ContractError, HERE
from model_recipe import validate_sampling_sources

BRANCHES = ("self_attn.pre", "self_attn.post", "cross_attn.pre", "cross_attn.post", "mlp")
ENGINE = "anima2b_host_qk_v1"
GENERATION = {"width": 512, "height": 512, "steps": [8, 12], "cfg": 1,
              "sampler": "euler", "schedule": "simple_1000_shift3"}
TARGET = {"soc": "mt6991", "neuron_major": 8, "compiler_version": "8.2.30"}
LICENSE_NAME = "CircleStone Labs Non-Commercial License v1.2"
LORA_LICENSE_NAME = "CircleStone Labs Non-Commercial License v1.0"


def license_name(sources: dict) -> str:
    return LICENSE_NAME if "checkpoint" in sources else LICENSE_NAME + "; Turbo LoRA: " + LORA_LICENSE_NAME


def package_identity(sources: dict, revision: int = 1) -> tuple[str, str, str]:
    if type(revision) is not int or revision not in (1, 2):
        raise ContractError("unsupported package graph revision")
    recipe = validate_sampling_sources(sources, json.loads((HERE / "source_lock.json").read_text(encoding="utf-8")))
    if recipe == "anima-turbo-v1.1":
        return (f"anima-turbo11-mt6991-hostqk-512-r{revision}", "Anima Turbo v1.1 · W8A16 · 512×512",
                f"anima-turbo11-mt6991-512{'-r2' if revision == 2 else ''}.anima.zip")
    return (f"anima-base10-turbolora02-mt6991-hostqk-512-r{revision}", "Anima Base v1.0 + Turbo LoRA v0.2 · W8A16 · 512×512",
            f"anima-base10-turbolora02-mt6991-512{'-r2' if revision == 2 else ''}.anima.zip")


def file_bounds(sources: dict | None = None) -> dict[str, tuple[int, int]]:
    mb = 1024 ** 2
    bounds = {"dit/outer.bin": (74489856, 74489856),
        "qwen/embedding.bf16": (311164928, 311164928), "qwen/final-norm.f32": (4096, 4096),
        "adapter/embedding.bf16": (65798144, 65798144), "adapter/adapter-final.mnn": (mb, 16 * mb),
        "vae/vae.mnn": (mb, 256 * mb), "tokenizers/qwen.json": (1, 16 * mb), "tokenizers/t5.json": (1, 8 * mb),
        "source-lock.json": (1, 64 * 1024), "licenses/Anima-LICENSE.md": (18259, 18259),
        "licenses/Anima-README.md": (11846, 11846), "licenses/NVIDIA-Open-Model-License.pdf": (79005, 79005),
        "NOTICE.txt": (1, 16 * 1024)}
    if sources is not None and sources.get("turbo_lora") is not None:
        bounds["licenses/Turbo-LoRA-LICENSE.md"] = (17688, 17688)
        bounds["licenses/Turbo-LoRA-README.md"] = (218, 218)
    for index in range(28):
        bounds[f"qwen/qwen-layer-{index:02d}.mnn"] = (mb, 128 * mb)
        bounds[f"dit/block-{index:02d}/host.bin"] = (25167872, 25167872)
        for branch in BRANCHES:
            bounds[f"dit/block-{index:02d}/{branch}.dla"] = (1024, 256 * mb)
    for index in range(6):
        bounds[f"adapter/adapter-layer-{index:02d}.mnn"] = (mb, 128 * mb)
    return bounds


def validate_manifest(value: dict) -> None:
    expected_keys = {"format", "schema_version", "engine", "model_id", "title", "target", "generation",
                     "sources", "license", "verification", "files", "total_bytes"}
    if (not isinstance(value, dict) or set(value) != expected_keys or value.get("format") != "kiyori.anima.package" or
            type(value.get("schema_version")) is not int or value["schema_version"] != 1 or value.get("engine") != ENGINE or
            not isinstance(value.get("model_id"), str) or re.fullmatch(r"[a-z0-9][a-z0-9_-]{0,95}", value["model_id"]) is None or
            not isinstance(value.get("title"), str) or not 1 <= len(value["title"]) <= 128 or
            json.dumps(value.get("target"), sort_keys=True) != json.dumps(TARGET, sort_keys=True) or
            json.dumps(value.get("generation"), sort_keys=True) != json.dumps(GENERATION, sort_keys=True)):
        raise ContractError("unsupported Anima package identity or execution contract")
    model_id, title, _ = package_identity(value["sources"], 2 if value["model_id"].endswith("-r2") else 1)
    if value["model_id"] != model_id or value["title"] != title:
        raise ContractError("Anima package label differs from its checkpoint/LoRA recipe")
    if value["license"] != license_name(value["sources"]):
        raise ContractError("Anima package license differs from its checkpoint/LoRA recipe")
    verification = value.get("verification")
    # 第一版产物没有真机或质量放行，不能通过修改标签把编译成功包装成量产模型。
    if (not isinstance(verification, dict) or set(verification) != {"state", "device_executed", "quality_accepted", "evidence_sha256"} or
            verification["state"] != "experimental" or verification["device_executed"] is not False or
            verification["quality_accepted"] is not False or not isinstance(verification["evidence_sha256"], dict) or
            set(verification["evidence_sha256"]) != {"dit", "qwen", "adapter", "vae", "tokenizers"} or
            any(not isinstance(digest, str) or re.fullmatch("[0-9a-f]{64}", digest) is None
                for digest in verification["evidence_sha256"].values())):
        raise ContractError("unsupported Anima package verification claims")
    bounds, records = file_bounds(value["sources"]), value.get("files")
    if not isinstance(records, list) or len(records) != len(bounds):
        raise ContractError("Anima package file coverage mismatch")
    seen, total = set(), 0
    for record in records:
        if not isinstance(record, dict) or set(record) != {"path", "bytes", "sha256"}:
            raise ContractError("invalid Anima package file record")
        name, size, digest = record["path"], record["bytes"], record["sha256"]
        if (not isinstance(name, str) or name not in bounds or name in seen or type(size) is not int or
                not bounds[name][0] <= size <= bounds[name][1] or not isinstance(digest, str) or
                re.fullmatch("[0-9a-f]{64}", digest) is None):
            raise ContractError("invalid Anima package path, size or digest")
        seen.add(name)
        total += size
    if type(value.get("total_bytes")) is not int or value["total_bytes"] != total or total > 8 * 1024 ** 3:
        raise ContractError("Anima package total size mismatch")
