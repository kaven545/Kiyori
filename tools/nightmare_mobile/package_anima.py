"""Produce and verify an offline Anima package with Nightmare's own JVM converter/importer."""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
LOCK = Path(__file__).with_name("anima-model-inputs.json")
MODEL_ID = "kiyori-anima-turbo11-q8-2048"
BF16_MODEL_ID = "kiyori-anima-turbo11-bf16-2048"
MODEL_IDS = {"q8": MODEL_ID, "bf16": BF16_MODEL_ID}
TEST = "com.abrah.nightmare.embedded.AnimaModelPackageTest"
CHUNK = 4 * 1024 * 1024


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def write_json(path: Path, value: dict) -> None:
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")


def check_file(path: Path, record: dict) -> None:
    if path.stat().st_size != record["bytes"] or sha256(path) != record["sha256"]:
        raise ValueError(f"Input integrity mismatch: {path.name}")


def read_lock(precision: str = "q8") -> dict:
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    if precision == "bf16":
        profile = json.loads(LOCK.with_name("anima-bf16-model-inputs.json").read_text(encoding="utf-8"))
        if (profile["schema"] != 1 or profile["base_lock"] != LOCK.name
                or profile["model_id"] != BF16_MODEL_ID):
            raise ValueError("Invalid BF16 production profile")
        lock["output_bytes"] = profile["output_bytes"]
        lock["files"][1] = profile["llm"]
    elif precision != "q8":
        raise ValueError("Unknown Anima precision")
    names = [item["name"] for item in lock["files"]]
    if lock["schema"] != 1 or len(names) != len(set(names)):
        raise ValueError("Invalid or duplicate model input")
    for item in lock["files"]:
        if (Path(item["name"]).name != item["name"] or not re.fullmatch(r"[a-f0-9]{40}", item["revision"])
                or not re.fullmatch(r"[a-f0-9]{64}", item["sha256"]) or item["bytes"] <= 0):
            raise ValueError("Invalid pinned model input")
    return lock


def download(item: dict, dest: Path) -> None:
    if dest.exists():
        check_file(dest, item)
        print(f"Verified cached {dest.name}", flush=True)
        return
    url = f"https://huggingface.co/{item['repo']}/resolve/{item['revision']}/{item['path']}"
    tmp = dest.with_name(dest.name + ".part")
    # A partial file is never accepted as a finished input. Only this tool's exact temporary file is replaced.
    with urllib.request.urlopen(url, timeout=45) as response, tmp.open("wb") as stream:
        count = 0
        announced = 0
        while data := response.read(CHUNK):
            count += len(data)
            if count > item["bytes"]:
                raise ValueError(f"Oversized response: {dest.name}")
            stream.write(data)
            if count - announced >= 128 * 1024 * 1024:
                print(f"Downloading {dest.name}: {count}/{item['bytes']}", flush=True)
                announced = count
    check_file(tmp, item)
    tmp.replace(dest)
    print(f"Downloaded and verified {dest.name}", flush=True)


def verify_package(path: Path) -> dict:
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)) or any("/" in n or "\\" in n or n in (".", "..") for n in names):
            raise ValueError("Package must contain unique root-level files")
        manifest = json.loads(archive.read("model-manifest.json"))
        precision = next((key for key, value in MODEL_IDS.items() if value == manifest.get("model_id")), None)
        if manifest.get("schema") != 1 or precision is None:
            raise ValueError("Wrong model package identity")
        weights = "dit.safetensors" if precision == "bf16" else "dit.gguf"
        files = manifest["files"]
        required = {"ANIMADIT", "custom-dit", weights, "llm.gguf", "vae.safetensors", "tokenizer.json",
                    "config.json", "inputs.json", "USAGE.txt", "LICENSE-Anima.md", "LICENSE-Qwen.txt",
                    "SOURCE-Anima.md", "SOURCE-Qwen-GGUF.md"}
        if set(files) != required or set(names) != required | {"model-manifest.json"}:
            raise ValueError("Incomplete or unexpected package entries")
        for name, record in files.items():
            if archive.getinfo(name).file_size != record["bytes"]:
                raise ValueError(f"Wrong package size: {name}")
            with archive.open(name) as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest()
            if digest != record["sha256"]:
                raise ValueError(f"Wrong package hash: {name}")
        # Bind the payload to the repository's pinned inputs, not merely to an archive's self-reported hashes.
        lock = read_lock(precision)
        if json.loads(archive.read("inputs.json")) != lock:
            raise ValueError("Package input lock differs from the reviewed inputs")
        for item in lock["files"]:
            if item["name"] != "source.safetensors" and files[item["name"]] != {
                "bytes": item["bytes"], "sha256": item["sha256"]
            }:
                raise ValueError(f"Unpinned component: {item['name']}")
        if (files[weights]["bytes"] != lock["output_bytes"]
                or manifest.get("source_sha256") != lock["files"][0]["sha256"]):
            raise ValueError("Wrong converted weight identity")
        if precision == "bf16":
            # 字节相同才是保留原生 BF16，不能把 Q8 解量化或改标签的文件作为高精度版本。
            if (files[weights]["sha256"] != lock["files"][0]["sha256"]
                    or manifest.get("precision") != "BF16 DiT; F16/F32 text encoder; original VAE"):
                raise ValueError("BF16 weights must preserve the original source bytes")
        config = json.loads(archive.read("config.json"))
        if config["default_steps"] != 10 or config["default_cfg"] != 1 or config["default_scheduler"] != "euler":
            raise ValueError("Unexpected generation defaults")
    return {"package": str(path.resolve()), "bytes": path.stat().st_size, "sha256": sha256(path),
            "entries": len(names), "manifest": manifest}


def audit_quantization(source: Path, converted: Path) -> dict:
    """Check every source coefficient against the stored floats or the Q8 rounding error bound."""
    import numpy as np

    with source.open("rb") as stream:
        length = struct.unpack("<Q", stream.read(8))[0]
        if not 0 < length <= 64 * 1024 * 1024:
            raise ValueError("Invalid source header")
        original = json.loads(stream.read(length))
        source_base = 8 + length
    original = {name.removeprefix("model.diffusion_model."): record
                for name, record in original.items() if name != "__metadata__"}
    with converted.open("rb") as stream:
        def u32():
            return struct.unpack("<I", stream.read(4))[0]

        def u64():
            return struct.unpack("<Q", stream.read(8))[0]

        def string():
            size = u64()
            if size > 1024 * 1024:
                raise ValueError("Invalid GGUF string")
            return stream.read(size).decode("utf-8")

        if stream.read(4) != b"GGUF" or u32() != 3:
            raise ValueError("Expected production GGUF v3")
        count, keys = u64(), u64()
        if count != 685 or keys != 3:
            raise ValueError("Wrong Anima GGUF tensor or metadata count")
        metadata = {}
        for _ in range(keys):
            name, kind = string(), u32()
            if kind not in (4, 8):
                raise ValueError("Unexpected GGUF metadata type")
            metadata[name] = u32() if kind == 4 else string()
        if metadata != {"general.architecture": "cosmos", "general.quantization_version": 2, "general.file_type": 7}:
            raise ValueError("Wrong Anima GGUF metadata")
        tensors = []
        for _ in range(count):
            name, dims = string(), u32()
            if not 0 < dims <= 5:
                raise ValueError("Invalid tensor dimension")
            shape = [u64() for _ in range(dims)][::-1]
            kind, offset = u32(), u64()
            tensors.append((name, shape, kind, offset))
        base = (stream.tell() + 31) // 32 * 32
    if {item[0] for item in tensors} != set(original):
        raise ValueError("Converted tensor names differ from source")
    qtype = np.dtype([("scale", "<f2"), ("q", "i1", (32,))])
    elements = 0
    square_signal = square_error = 0.0
    maximum_error = 0.0
    for name, shape, kind, offset in tensors:
        record = original[name]
        if record["dtype"] != "BF16" or shape != record["shape"] or kind not in (0, 8):
            raise ValueError(f"Unexpected source layout: {name}")
        size = int(np.prod(shape))
        raw = np.memmap(source, dtype="<u2", mode="r", offset=source_base + record["data_offsets"][0], shape=(size,))
        data = np.memmap(converted, dtype="<f4" if kind == 0 else qtype, mode="r",
                         offset=base + offset, shape=(size if kind == 0 else size // 32,))
        for start in range(0, size, 1024 * 1024):
            end = min(start + 1024 * 1024, size)
            x = (raw[start:end].astype(np.uint32) << 16).view(np.float32)
            if not np.isfinite(x).all():
                raise ValueError(f"Non-finite source: {name}")
            if kind == 0:
                y = data[start:end]
                if not np.array_equal(x, y):
                    raise ValueError(f"F32 exception changed: {name}")
            else:
                blocks = data[start // 32:end // 32]
                x = x.reshape(-1, 32)
                amax = np.max(np.abs(x), axis=1)
                exact_scale = amax / np.float32(127)
                stored_scale = blocks["scale"].astype(np.float32)
                if not np.array_equal(blocks["scale"], exact_scale.astype(np.float16)):
                    raise ValueError(f"Wrong Q8 scale: {name}")
                q = blocks["q"]
                if (q == -128).any() or ((amax == 0)[:, None] & (q != 0)).any():
                    raise ValueError(f"Invalid Q8 code: {name}")
                y = q.astype(np.float32) * stored_scale[:, None]
                # Independent round-trip bound, including fp16 scale error; no second quantizer.
                bound = exact_scale * 0.5 + np.abs(stored_scale - exact_scale) * 127 + amax * 2e-6 + 1e-12
                if (np.abs(y - x) > bound[:, None]).any():
                    raise ValueError(f"Q8 error exceeds rounding bound: {name}")
            error = y.astype(np.float64) - x
            square_error += float(np.sum(error * error))
            square_signal += float(np.sum(x.astype(np.float64) ** 2))
            maximum_error = max(maximum_error, float(np.max(np.abs(error))))
        elements += size
        del data, raw
    return {"status": "all_coefficients_checked", "tensors": len(tensors), "elements": elements,
            "relative_rms_error": (square_error / square_signal) ** 0.5,
            "max_absolute_error": maximum_error, "f32_exceptions": "bit_exact",
            "q8_error_bound": "half_step_plus_fp16_scale_rounding", "image_quality": "not_measured"}


def audit_bf16(source: Path, packaged: Path) -> dict:
    """Reject relabelled/dequantized weights and scan every original BF16 coefficient for finiteness."""
    import numpy as np

    with source.open("rb") as stream:
        header_bytes = struct.unpack("<Q", stream.read(8))[0]
        if not 0 < header_bytes <= 64 * 1024 * 1024:
            raise ValueError("Invalid BF16 safetensors header")
        header = json.loads(stream.read(header_bytes))
    records = {name: value for name, value in header.items() if name != "__metadata__"}
    if len(records) != 685 or any(record["dtype"] != "BF16" for record in records.values()):
        raise ValueError("BF16 DiT must contain all 685 original BF16 tensors")
    if source.stat().st_size != packaged.stat().st_size or sha256(source) != sha256(packaged):
        raise ValueError("BF16 payload differs from the original source bytes")
    base = header_bytes + 8
    elements = 0
    cursor = 0
    for name, record in sorted(records.items(), key=lambda item: item[1]["data_offsets"][0]):
        begin, end = record["data_offsets"]
        size = math.prod(record["shape"])
        if begin != cursor or end - begin != size * 2 or size <= 0:
            raise ValueError(f"Invalid BF16 tensor layout: {name}")
        raw = np.memmap(packaged, dtype="<u2", mode="r", offset=base + begin, shape=(size,))
        for start in range(0, size, 1024 * 1024):
            # BF16 指数全 1 表示 NaN/Inf；直接检查原始位，不引入浮点重编码。
            if np.any((raw[start:start + 1024 * 1024] & 0x7F80) == 0x7F80):
                raise ValueError(f"Non-finite BF16 weights: {name}")
        del raw
        elements += size
        cursor = end
    if base + cursor != packaged.stat().st_size:
        raise ValueError("BF16 payload has trailing or missing bytes")
    return {"status": "all_coefficients_checked", "tensors": len(records), "elements": elements,
            "precision": "BF16", "source_bytes": "bit_exact", "finite": True,
            "quantized_tensors": 0, "relative_rms_error": 0.0, "max_absolute_error": 0.0,
            "compute_precision": "engine_defined", "image_quality": "not_measured"}


def verify_workflows(directory: Path, model_id: str = MODEL_ID, *, baseline: bool = False) -> dict:
    results = {}
    prefix, height, steps = ("anima-2048x1152-8step", "1152", "8") if baseline else ("anima-2048", "2048", "10")
    for kind in ("text", "image"):
        path = directory / f"{prefix}-{kind}-to-image.workflow.json"
        flow = json.loads(path.read_text(encoding="utf-8"))
        if flow["format"] != 1 or flow["requires"]:
            raise ValueError("Unexpected workflow dependencies")
        sampler, = [node for node in flow["nodes"] if node["type"] == "animadit.sample"]
        params = sampler["params"]
        if (params["model"] != model_id or params["width"] != "2048" or params["height"] != height
                or params["steps"] != steps or float(params["cfg"]) != 1 or params["scheduler"] != "euler"
                or params["seed"] != "0" or ("image" in sampler["inputs"]) != (kind == "image")):
            raise ValueError("Workflow changed the 2048 generation contract")
        if kind == "image" and float(params["denoise"]) != 0.65:
            raise ValueError("Unexpected image-to-image strength")
        results[path.name] = {"bytes": path.stat().st_size, "sha256": sha256(path)}
    return results


def build(args: argparse.Namespace) -> None:
    precision = args.precision
    model_id = MODEL_IDS[precision]
    lock = read_lock(precision)
    source = args.source.resolve()
    check_file(source, lock["files"][0])
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    package = output / f"{model_id}.zip"
    if package.exists():
        raise FileExistsError(f"Preserve existing package; verify it or choose a new output: {package}")
    # Source + output + ZIP + a genuine importer copy coexist. Leave 4 GiB beyond that working set.
    needed = 3 * (lock["output_bytes"] + sum(i["bytes"] for i in lock["files"][1:])) + 4 * 1024**3
    if shutil.disk_usage(output).free < needed:
        raise OSError(f"Model production needs at least {needed} free bytes")
    model = output / "model"
    model.mkdir(exist_ok=True)
    if any((model / name).exists() for name in ("dit.gguf", "dit.safetensors")):
        raise FileExistsError("Preserve existing converted weights; choose a new output directory")
    for item in lock["files"][1:]:
        download(item, model / item["name"])
    write_json(model / "inputs.json", lock)
    (model / "ANIMADIT").write_bytes(b"")
    (model / "custom-dit").write_bytes(b"")
    label = "BF16" if precision == "bf16" else "Q8"
    write_json(model / "config.json", {"label": f"Kiyori Anima Turbo 1.1 {label} · 2048",
                                       "default_steps": 10, "default_cfg": 1, "default_scheduler": "euler"})
    (model / "USAGE.txt").write_text(
        f"Kiyori / Nightmare Anima Turbo 1.1 {label} offline model\n"
        + ("Precision: unchanged official BF16 DiT, unquantized F16/F32 text encoder, original VAE.\n"
           "Stored BF16 weights do not imply every engine operation computes in BF16.\n" if precision == "bf16" else "")
        +
        "Import this ZIP from Models (+). Set the sampler canvas explicitly to 2048 x 2048.\n"
        "Defaults: Euler, 10 steps, CFG 1. Use the accompanying text-to-image or image-to-image workflow.\n"
        "Image-to-image: choose a photo on the Image node; Denoise 0.65 is a starting value.\n"
        "Image input is framed to the canvas by the workbench; this is separate from text-to-image.\n"
        "The current engine and its matching DSP runtime are separate application dependencies.\n"
        "The model author's recommended area ends at 1536 squared; native 2048 quality needs evaluation.\n"
        "Text-to-image has no upscale, crop, step prediction or lower-resolution substitution.\n"
        "Device text/image-to-image, masked repaint, repeated runs, memory, heat, timing and quality are verification_pending.\n"
        "Keep the original inputs and previous models. Never overwrite an unrelated imported model ID.\n",
        encoding="utf-8", newline="\n")
    converter_names = ("AnimaGguf.kt", "SafetensorsGguf.kt", "GgufHeader.kt")
    original = ROOT / "libraries/nightmare/upstream/app/src/main/java/com/abrah/nightmare"
    job = {"schema": 1, "precision": precision, "source": str(source), "output": str(output), "model_id": model_id,
           "source_sha256": lock["files"][0]["sha256"], "expected_output_bytes": lock["output_bytes"],
           "nightmare_revision": lock["nightmare_revision"],
           "converter_sha256": {name: sha256(original / name) for name in converter_names}}
    job_path = output / "job.json"
    write_json(job_path, job)
    env = dict(os.environ, KIYORI_ANIMA_MODEL_JOB=str(job_path))
    command = [str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")), ":nightmare:testDebugUnitTest",
               "--tests", TEST, "--rerun", "-x", ":nightmare:testResultsFullscreen", "--no-daemon", "--console=plain"]
    print("Running the production converter and importer; log: " + str(output / "production.log"), flush=True)
    with (output / "production.log").open("w", encoding="utf-8") as log:
        subprocess.run(command, cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT, check=True)
    report = json.loads((output / "production-report.json").read_text(encoding="utf-8"))
    if report.get("status") != "host_verified_device_pending":
        raise ValueError("Missing successful production import report")
    result = verify_package(package)
    result["workflows"] = verify_workflows(output, model_id)
    result["baseline_workflows"] = verify_workflows(output, model_id, baseline=True)
    write_json(output / "verification.json", result)
    if precision == "bf16":
        write_json(output / "precision-report.json", audit_bf16(source, model / "dit.safetensors"))
    else:
        write_json(output / "quantization-report.json", audit_quantization(source, model / "dit.gguf"))
    (output / (package.name + ".sha256")).write_text(result["sha256"] + "  " + package.name + "\n", encoding="utf-8")
    print(json.dumps({k: v for k, v in result.items() if k != "manifest"}, ensure_ascii=False), flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    create = sub.add_parser("build")
    create.add_argument("--source", required=True, type=Path, help="Pinned original Turbo 1.1 BF16 safetensors")
    create.add_argument("--output", required=True, type=Path, help="New, private artifact directory")
    create.add_argument("--precision", choices=MODEL_IDS, default="q8")
    verify = sub.add_parser("verify")
    verify.add_argument("package", type=Path)
    audit = sub.add_parser("audit")
    audit.add_argument("--source", required=True, type=Path)
    audit.add_argument("--converted", required=True, type=Path)
    audit.add_argument("--precision", choices=MODEL_IDS, default="q8")
    args = parser.parse_args()
    if args.command == "build":
        build(args)
    elif args.command == "verify":
        print(json.dumps(verify_package(args.package), ensure_ascii=False, indent=2))
    else:
        checker = audit_bf16 if args.precision == "bf16" else audit_quantization
        print(json.dumps(checker(args.source, args.converted), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
