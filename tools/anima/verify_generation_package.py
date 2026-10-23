"""逐条流式核验 ZIP64 安装包、封闭路径、尺寸、CRC/SHA 与模型来源；不解压或运行模型。"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import stat
import zipfile

from anima_toolchain import ContractError, HERE, sha256
from build_generation_package import LICENSE_FILES, LORA_LICENSE_FILES
from package_contract import validate_manifest


def verify_archive(path: Path) -> dict:
    archive_hash = sha256(path)
    with zipfile.ZipFile(path) as archive:
        infos = archive.infolist()
        if not infos or infos[0].filename != "manifest.json" or not 0 < infos[0].file_size <= 256 * 1024:
            raise ContractError("package requires a bounded manifest as first archive entry")
        if infos[0].compress_type != zipfile.ZIP_STORED or infos[0].flag_bits & 1:
            raise ContractError("package manifest must be unencrypted and stored")
        manifest_bytes = archive.read(infos[0])
        manifest = json.loads(manifest_bytes.decode("utf-8"))
        validate_manifest(manifest)
        records = {row["path"]: row for row in manifest["files"]}
        if len(infos) != len(records) + 1 or len({info.filename for info in infos}) != len(infos):
            raise ContractError("package archive file coverage mismatch")
        for info in infos:
            mode = info.external_attr >> 16
            if (info.is_dir() or info.flag_bits & 1 or info.compress_type != zipfile.ZIP_STORED or
                    stat.S_IFMT(mode) not in (0, stat.S_IFREG) or info.compress_size != info.file_size):
                raise ContractError("package requires stored regular files only")
        for info in infos[1:]:
            row = records.get(info.filename)
            if row is None or info.file_size != row["bytes"]:
                raise ContractError("package archive path or uncompressed size mismatch")
            digest, count = hashlib.sha256(), 0
            with archive.open(info) as stream:
                while data := stream.read(1024 ** 2):
                    count += len(data)
                    if count > row["bytes"]:
                        raise ContractError("package file exceeds declared size")
                    digest.update(data)
            if count != row["bytes"] or digest.hexdigest() != row["sha256"]:
                raise ContractError("package file SHA-256 mismatch")
        for key, filename in (("LICENSE.md", "Anima-LICENSE.md"), ("README.md", "Anima-README.md"),
                              ("NVIDIA-Open-Model-License-2025-10-24.pdf", "NVIDIA-Open-Model-License.pdf")):
            row = records["licenses/" + filename]
            if (row["bytes"], row["sha256"]) != LICENSE_FILES[key]:
                raise ContractError("package license differs from reviewed source revision")
        if archive.read("source-lock.json") != (HERE / "source_lock.json").read_bytes():
            raise ContractError("package source lock differs from this engine")
        if manifest["sources"].get("turbo_lora") is not None:
            for name, expected in LORA_LICENSE_FILES.items():
                row = records["licenses/Turbo-LoRA-" + name]
                if (row["bytes"], row["sha256"]) != expected:
                    raise ContractError("package Turbo LoRA license differs from reviewed source revision")
    if sha256(path) != archive_hash:
        raise ContractError("package archive changed during verification")
    return {"status": "generation_package_zip_verified", "schema_version": 1,
        "archive": {"bytes": path.stat().st_size, "sha256": archive_hash},
        "manifest_sha256": hashlib.sha256(manifest_bytes).hexdigest(), "files": len(records),
        "model_bytes": manifest["total_bytes"], "device_executed": False, "quality_accepted": False,
        "limits": ["Archive integrity and fixed engine contract; no model inference, installation or device verification."]}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    if args.report.exists():
        raise ContractError("package audit report must be new")
    tracked = ("verify_generation_package.py", "build_generation_package.py", "package_contract.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    report = verify_archive(args.archive)
    if hashes != {name: sha256(HERE / name) for name in tracked}:
        raise ContractError("package verifier source changed during execution")
    report["source_sha256"] = hashes
    args.report.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
