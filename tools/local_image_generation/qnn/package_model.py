"""核验双半段全局 context、来源与许可，生成可导入的独立实验模型 ZIP。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import zipfile

from compile_context import validate_metadata
from compile_windows import digest
from prepare_sdk import ARCHIVE_SHA256
from fp16_math import PRECISION, RESIDUAL_SCALE

COMPONENT_ARCHIVE_SHA256 = "c9e21f7bd437581502088af62cdd0eb3c15c51d317a81e60ee2207b6f664b942"
COMPONENTS = {
    "tokenizer.json": "3c3dfe474a8bbe89b0e83627fd9ff784ad71027f12fd8c618708c818e808789d",
    "tokenizer_t5.json": "6cd1badb7467cdab971403bbeb1945070ca385652385a2b6549f672b08089dfc",
    "token_emb.bin": "6f556fe1519b4d55424c2b3fe945964de1228fc97b0f942cbb3804e7fb546546",
    "clip.bin": "bb127de9cab5dd057508c581d0c7504fe07b74a8583866cfef250bdee3690694",
    "vae_decoder.bin": "e9d5668c43c7c9a55481abea6b00e44ffe0f0c9ba93a042a7029e8115c598a83",
}
# 与已有 Anima 模型包使用同一固定修订的原始许可，不混用 Base 与 LoRA 许可。
NOTICES = {
    "Anima-LICENSE.md": ("base", "LICENSE.md", "ee956174133d7c2cdcf220440c7726187eaf4b50e8e48ee32194353a22164d15"),
    "Anima-README.md": ("base", "README.md", "e7fe7a24e62fa12183082dac2c39ab5cb757a017d170c8cc1d0fba423c1c4b43"),
    "NVIDIA-Open-Model-License.pdf": ("base", "NVIDIA-Open-Model-License-2025-10-24.pdf", "4d2fb590aa9b30c47f2058bff17291df7fa2aa0c1bd775a20703da9bb267cfab"),
    "Turbo-LoRA-LICENSE.md": ("lora", "LICENSE.md", "3ab19eea6d1a4a08d1256851c32e5df533dfd7b760313c56797b78ee2ee24724"),
    "Turbo-LoRA-README.md": ("lora", "README.md", "a85e8b30c4bc3dd8ea4655c6d2c013aaf088c8621159e36c314b6ebf5795051f"),
}


def load(path):
    return json.loads(path.read_text(encoding="utf-8"))


def checked(path, expected):
    if path.is_symlink() or not path.is_file() or digest(path) != expected:
        raise ValueError("Source content mismatch: " + path.name)
    return path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--part1", type=Path, required=True)
    parser.add_argument("--part2", type=Path, required=True)
    parser.add_argument("--graphs", type=Path, required=True)
    parser.add_argument("--components", type=Path, required=True)
    parser.add_argument("--licenses", type=Path, required=True)
    parser.add_argument("--lora-licenses", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ValueError("Output must be a new directory")
    records = [load(directory / "report.json") for directory in (args.part1, args.part2)]
    width, height = records[0]["width"], records[0]["height"]
    if not all(1024 <= v <= 2048 and v % 8 == 0 for v in (width, height)):
        raise ValueError("Unsupported canvas")
    payload, hashes, exports, source_identity = {}, {}, [], None
    model_lock = load(Path(__file__).resolve().parents[2] / "anima/source_lock.json")["models"]
    for part, (directory, report) in enumerate(zip((args.part1, args.part2), records), 1):
        if report["part"] != part or (report["width"], report["height"]) != (width, height) or report["sdk_archive_sha256"] != ARCHIVE_SHA256:
            raise ValueError("Context halves do not match")
        name = f"unet_part{part}.bin"
        checked(directory / "metadata.json", report["metadata_sha256"])
        validate_metadata(load(directory / "metadata.json"), part, width, height)
        payload[name] = checked(directory / name, report["artifact"]["sha256"])
        hashes[name] = report["artifact"]["sha256"]
        payload[f"part{part}-metadata.json"] = directory / "metadata.json"
        if len(report["graphs"]) != 7:
            raise ValueError("Missing context graph proofs")
        for segment, proof in enumerate(report["graphs"]):
            name = f"unet_part{part}_g{segment:02d}"
            directory = args.graphs / f"part{part}-g{segment:02d}"
            export = load(directory / "onnx/report.json")
            conversion = load(directory / "conversion.json")
            # g00 可来自先行编译探针；仍核对同一 DLL、生成源与完整输入证明。
            host_dir = directory / ("host" if (directory / "host/report.json").is_file() else "probe-htp")
            host = load(checked(host_dir / "report.json", proof["report_sha256"]))
            if (proof["graph"] != name or host["graph_name"] != name or host["host_dll_sha256"] != proof["dll_sha256"] or
                    conversion["sdk_archive_sha256"] != ARCHIVE_SHA256 or conversion["float_bitwidth"] != 16 or not conversion["preserve_io"] or
                    export["graph_name"] != name or export["blocks"] != list(range((part - 1) * 14 + segment * 2, (part - 1) * 14 + segment * 2 + 2)) or
                    (export["width"], export["height"]) != (width, height) or export["keys_per_query"] != export["global_tokens"]):
                raise ValueError("Full global graph provenance mismatch")
            if source_identity is None:
                source_identity = export["sources"]
            if (export["sources"] != source_identity or not source_identity.get("source_verified") or
                    source_identity.get("base") != model_lock["base"] or source_identity.get("turbo_lora") != model_lock["turbo_lora"] or
                    export["source_sha256"] != digest(Path(__file__).with_name("export_global_dit.py"))):
                raise ValueError("This package requires one verified Base + Turbo LoRA recipe")
            if (export.get("precision_contract") != PRECISION or
                    export.get("math_sha256") != digest(Path(__file__).with_name("fp16_math.py"))):
                raise ValueError("Global model requires the verified stable FP16 precision contract")
            for row in export["artifacts"]:
                checked(directory / "onnx" / row["file"], row["sha256"])
            for name, expected in conversion["input"].items():
                checked(directory / "onnx" / name, expected)
            for name, expected in conversion["output"].items():
                checked(directory / "qnn" / name, expected)
            cpp = directory / "qnn" / (export["graph_name"] + ".cpp")
            if digest(cpp) != host["model_cpp_sha256"] or digest(cpp.with_suffix(".bin")) != host["model_data_sha256"]:
                raise ValueError("Converter and host source chain broken")
            exports.append({"part": part, "segment": segment, "blocks": export["blocks"], "query_chunk": export["query_chunk"],
                "export_sha256": digest(directory / "onnx/report.json"), "conversion_sha256": digest(directory / "conversion.json"),
                "host_sha256": proof["report_sha256"]})
    original = load(args.components / "source-audit.json")
    if original["archive_sha256"] != COMPONENT_ARCHIVE_SHA256:
        raise ValueError("Original component archive mismatch")
    for name, expected in COMPONENTS.items():
        payload[name] = checked(args.components / name, expected)
        hashes[name] = expected
    for name, (owner, source, expected) in NOTICES.items():
        payload[name] = checked((args.licenses if owner == "base" else args.lora_licenses) / source, expected)
    args.output.mkdir(parents=True)
    manifest = {"schema": 1, "profile": "kiyori.anima.global.v1", "soc": "SM8850", "htp_arch": "v81", "sdk_version": "2.51.0.260929",
        "width": width, "height": height, "dit_partition": "7x2-per-half", "components": hashes}
    provenance = {"sources": source_identity, "original_components": original, "sdk_archive_sha256": ARCHIVE_SHA256,
        "graphs": exports, "contexts": records, "precision": {"io": "FP32", "internal": "FP16",
            "contract": PRECISION, "hidden_residual_scale": RESIDUAL_SCALE},
        "native_canvas": True, "image_upscale": False, "post_crop": False, "qnn_device_executed": False,
        "quality_status": "verification_pending", "packager_sha256": digest(Path(__file__))}
    generated = {"anima-global.json": json.dumps(manifest, ensure_ascii=False, indent=2),
        "sources.json": json.dumps(provenance, ensure_ascii=False, indent=2),
        "README.md": f"# Anima Base v1 + Turbo LoRA v0.2 · {width} × {height}\n\n"
        "实验模型，SM8850 / HTP v81 / QAIRT 2.51。28 层 DiT 在目标画布执行全局注意力；每半段 7 个双层图。\n\n"
        "按模型已编译尺寸生成；无图像放大或成品裁剪。VAE 使用原固定解码器的重叠分块。\n\n"
        "此包完成宿主编译和真实 context IO 核验，手机出图、质量、峰值内存与速度仍待验证。\n\n"
        "本包修正了原全局 DiT 的 FP16 数值溢出计算；需要重新导入本包，仅更新 APK 不会改变旧模型图。\n\n"
        "在 Kiyori 图片生成的模型页选择导入 ZIP，格式 Anima QNN，设备 SM8850；请使用独立模型名称。\n\n"
        "模型权利由原作者依所附 Anima、Turbo LoRA、NVIDIA 许可直接授予；不得将本包描述为新训练的权重。"
        "文本/VAE/分词器来自 sources.json 中固定原始 QNN 归档，未假称其转换配方与新 DiT 完全相同。\n"}
    for name, text in generated.items():
        path = args.output / name
        path.write_text(text + "\n", encoding="utf-8", newline="\n")
        payload[name] = path
    inventory = {name: {"bytes": path.stat().st_size, "sha256": digest(path)} for name, path in payload.items()}
    archive = args.output / f"Anima-Base-v1-Turbo-global-{width}x{height}-SM8850.zip"
    staging = archive.with_suffix(".zip.part")
    with zipfile.ZipFile(staging, "x", compression=zipfile.ZIP_STORED, allowZip64=True) as bundle:
        for name, path in sorted(payload.items()):
            bundle.write(path, name)
    with zipfile.ZipFile(staging) as bundle:
        if set(bundle.namelist()) != set(inventory):
            raise ValueError("ZIP inventory mismatch")
        for name, record in inventory.items():
            with bundle.open(name) as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != record["sha256"]:
                    raise ValueError("ZIP content mismatch: " + name)
    staging.rename(archive)
    report = {"schema": 1, "width": width, "height": height, "files": inventory,
        "artifact": {"file": archive.name, "bytes": archive.stat().st_size, "sha256": digest(archive)}, "device_executed": False}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report), flush=True)


if __name__ == "__main__":
    main()
