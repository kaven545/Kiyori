"""核验实际 APK 中独立 RealSR 运行时、模型元数据和权重排除。"""
from pathlib import Path
import argparse
import hashlib
import json
import sys
import zipfile
import gzip
import io

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools/cross_platform"))
from audit_android import inspect_elf, verify_cpp_closure

PROGRAMS = {f"lib/arm64-v8a/libkiyori_{name}.so" for name in ("realsr", "realcugan", "mnnsr")}
DEPENDENCIES = {"libncnn.so", "libomp.so", "libc++_shared.so", "libMNN.so", "libMNNOpenCV.so", "libMNN_CL.so",
                "libMNN_Express.so", "libMNN_Vulkan.so", "libdiffusion.so", "libmnncore.so"}


def inspect(apk):
    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK entries")
        assets = [name for name in names if name.startswith("assets/image_processing/")]
        if any(name.endswith((".bin", ".param", ".mnn", ".apk", ".part")) for name in assets):
            raise ValueError("Image-processing model/runtime archive must not ship")
        manifest = "assets/image_processing/models.json"
        if archive.read(manifest) != (ROOT / "apps/android/src/main/assets/image_processing/models.json").read_bytes():
            raise ValueError("Packaged model catalog differs from reviewed source")
        models = json.loads(archive.read(manifest))["models"]
        if len(models) != 30:
            raise ValueError("Reference model preset coverage changed")
        rows = archive.read("assets/image_processing/runtime/SHA256SUMS").decode().splitlines()
        hashes = dict(row.split(" ", 1)[::-1] for row in rows)
        if hashes.keys() != DEPENDENCIES:
            raise ValueError("Runtime dependency allowlist differs")
        runtime_names = {name for name in names if name.startswith("assets/image_processing/runtime/") and not name.endswith("/")}
        expected_runtime = {"assets/image_processing/runtime/SHA256SUMS"} | {"assets/image_processing/runtime/" + name + ".gzip" for name in DEPENDENCIES}
        if runtime_names != expected_runtime:
            raise ValueError("Unexpected private runtime asset")
        exports, imports, alignment = {}, {}, {}
        for name in PROGRAMS | {"assets/image_processing/runtime/" + name for name in DEPENDENCIES}:
            if name.startswith("assets/"):
                if name in names:
                    raise ValueError("Private runtime dependencies must be compressed data")
                with gzip.GzipFile(fileobj=io.BytesIO(archive.read(name + ".gzip"))) as stream:
                    payload = stream.read(40_000_001)
                if len(payload) > 40_000_000:
                    raise ValueError("Runtime dependency exceeds bound")
            else:
                payload = archive.read(name)
            if name.startswith("assets/") and hashlib.sha256(payload).hexdigest() != hashes[Path(name).name]:
                raise ValueError("Runtime asset checksum mismatch")
            alignment[name], exports[name], imports[name] = inspect_elf(payload)
        verify_cpp_closure(exports, imports)
        notices = [name for name in assets if "/licenses/" in name and not name.endswith("/")]
        if len(notices) < 8:
            raise ValueError("Third-party notices missing")
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return dict(sha256=digest, modelPresets=len(models), modelWeightsBundled=False, isolatedElfCount=len(exports),
                allElf16KB=True, cppClosureVerified=True, runtimeAssetsChecksumVerified=True, deviceVerified=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    result = inspect(args.apk)
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        with args.report.open("x", encoding="utf-8", newline="\n") as output:
            output.write(json.dumps(result, indent=2, ensure_ascii=False) + "\n")
    print(json.dumps(result, ensure_ascii=False))
