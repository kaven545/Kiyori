"""从固定官方 QAIRT 归档准备 Windows 模型转换输入，不安装到系统或打包进 APK。"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import zipfile

ARCHIVE_BYTES = 2971497940
ARCHIVE_SHA256 = "9b4ca798902f02a2543857f5de4d233830c044d19701b92fc66a12fdc292211f"
ARCHIVE_URL = "https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/2.51.0.260929/v2.51.0.260929.zip"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or args.archive.stat().st_size != ARCHIVE_BYTES:
        raise ValueError("Requires the fixed SDK archive and a new output directory")
    with args.archive.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != ARCHIVE_SHA256:
            raise ValueError("Official SDK archive SHA-256 mismatch")
    records = []
    with zipfile.ZipFile(args.archive) as archive:
        for entry in archive.infolist():
            if entry.is_dir():
                continue
            path = Path(entry.filename)
            if path.is_absolute() or ".." in path.parts or path.parts[:2] != ("qairt", "2.51.0.260929"):
                raise ValueError("SDK archive path differs from pinned layout")
            relative = Path(*path.parts[2:])
            name = relative.as_posix()
            selected = (name.startswith(("bin/x86_64-windows-msvc/", "lib/x86_64-windows-msvc/", "lib/python/", "include/QNN/", "share/", "docs/QAIRT-Docs/"))
                or relative.parent == Path("bin") or "LICENSE" in name.upper())
            if not selected or any(part in name for part in ("linux-x86_64/", "linux-aarch64/", "windows-aarch64/", "arm64x-windows/")):
                continue
            target = args.output / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            with archive.open(entry) as source, target.open("xb") as output:
                shutil.copyfileobj(source, output, 1024 * 1024)
            with target.open("rb") as source:
                digest = hashlib.file_digest(source, "sha256").hexdigest()
            records.append({"path": name, "bytes": target.stat().st_size, "sha256": digest})
    report = {"archive_bytes": ARCHIVE_BYTES, "archive_sha256": ARCHIVE_SHA256, "files": records}
    (args.output / "source-audit.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"files": len(records), "bytes": sum(row["bytes"] for row in records), "archive_sha256": ARCHIVE_SHA256}))


if __name__ == "__main__":
    main()
