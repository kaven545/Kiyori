"""Export a verified Debug APK without changing Gradle's standard output layout."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

from check_android_mode import verify_android_mode


def git_state(repository: Path) -> dict[str, object]:
    def run(*arguments: str) -> str:
        return subprocess.check_output(
            ["git", "-C", str(repository), *arguments], encoding="utf-8"
        ).strip()
    return {
        "head": run("rev-parse", "HEAD"),
        "branch": run("branch", "--show-current"),
        "dirty": bool(run("status", "--porcelain", "--untracked-files=normal")),
    }


def sha256(path: Path) -> str:
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def inspect_identity(apk: Path, aapt: Path) -> dict[str, object]:
    badging = subprocess.check_output(
        [str(aapt), "dump", "badging", str(apk)], encoding="utf-8", errors="strict"
    )
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.MULTILINE)
    abi = re.search(r"^native-code:(.*)$", badging, re.MULTILINE)
    if package is None or abi is None or re.findall(r"'([^']+)'", abi[1]) != ["arm64-v8a"]:
        raise ValueError("APK must have an actual package identity and only ARM64 native code")
    return {"applicationId": package[1], "versionCode": int(package[2]), "versionName": package[3], "abi": "arm64-v8a"}


def inspect_companions(apk: Path, aapt: Path) -> dict[str, dict[str, object]]:
    """Read actual bundled APK manifests; text markers alone cannot prove a reset."""
    result = {}
    with zipfile.ZipFile(apk) as package, tempfile.TemporaryDirectory(prefix="kiyori-companions-") as directory:
        for name, application_id in (("accessibility", "com.ai.assistance.operit.provider"),
                                     ("desktop", "com.ai.assistance.operit.desktop")):
            payload = package.read(f"assets/{name}.apk")
            companion = Path(directory) / f"{name}.apk"
            companion.write_bytes(payload)
            badging = subprocess.check_output([str(aapt), "dump", "badging", str(companion)], encoding="utf-8", errors="strict")
            identity = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.MULTILINE)
            if identity is None or identity.groups() != (application_id, "1", "0.1.0"):
                raise ValueError(f"Bundled {name} APK must retain {application_id} / 0.1.0 / 1")
            if package.read(f"assets/{name}_version.txt").decode("utf-8").strip() != "0.1.0":
                raise ValueError(f"Bundled {name} version marker differs from its APK")
            result[name] = {"applicationId": application_id, "versionName": "0.1.0", "versionCode": 1,
                            "sha256": hashlib.sha256(payload).hexdigest()}
    return result


def _atomic_json(path: Path, value: dict[str, object]) -> None:
    with tempfile.NamedTemporaryFile(dir=path.parent, suffix=".tmp", delete=False) as output:
        temporary = Path(output.name)
        output.write((json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        output.flush()
        os.fsync(output.fileno())
    try:
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def export_apk(repository: Path, *, foundation: bool, aapt: Path,
               build: dict[str, object] | None = None) -> dict[str, object]:
    repository = repository.resolve()
    source = repository / "apps/android/build/outputs/apk/debug/app-debug.apk"
    metadata = json.loads(source.with_name("output-metadata.json").read_text(encoding="utf-8"))
    if metadata.get("variantName") != "debug" or metadata.get("artifactType", {}).get("type") != "APK":
        raise ValueError("Export requires standard Debug APK metadata")
    elements = metadata.get("elements", [])
    if len(elements) != 1 or elements[0].get("outputFile") != source.name or elements[0].get("filters") != []:
        raise ValueError("Export requires one universal Debug APK")
    identity = inspect_identity(source, aapt)
    if identity["applicationId"] != "com.kiyori" or any(
        identity[key] != (metadata if key == "applicationId" else elements[0]).get(key)
        for key in ("applicationId", "versionCode", "versionName")
    ):
        raise ValueError("Actual APK identity differs from Kiyori output metadata")
    version = identity["versionName"]
    code = identity["versionCode"]
    if not isinstance(version, str) or re.fullmatch(r"[0-9][A-Za-z0-9._-]{0,63}", version) is None or code <= 0:
        raise ValueError("Invalid version for artifact naming")
    if version != "0.1.0" or code != 1:
        raise ValueError("Unpublished Kiyori builds must retain version 0.1.0 / 1")
    companions = inspect_companions(source, aapt)
    mode = "hybrid" if foundation else "native"
    filename = f"Kiyori-{version}+{code}-android-arm64-debug-{mode}.apk"
    parent = repository / "build/artifacts/android" / f"{version}+{code}" / mode
    # 导出只写仓库生成目录，不能跟随意外链接写入外部目录。
    parent.resolve().relative_to(repository)
    parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".export-", dir=parent) as staging_name:
        staging = Path(staging_name)
        copied = staging / filename
        shutil.copyfile(source, copied)
        digest = sha256(copied)
        if digest != sha256(source):
            raise ValueError("Source APK changed while exporting")
        mode_report = verify_android_mode(copied, foundation=foundation)
        if inspect_identity(copied, aapt) != identity:
            raise ValueError("Copied APK identity changed")
        destination = parent / digest[:12]
        report = {
            "schemaVersion": 1, "product": "Kiyori", **identity, "companions": companions,
            "platform": "android", "configuration": "debug", "mode": mode,
            "filename": filename, "bytes": copied.stat().st_size, "sha256": digest,
            "compressedEntryBytes": mode_report["compressedEntryBytes"],
            "source": source.relative_to(repository).as_posix(),
            "exportedAtUtc": datetime.now(timezone.utc).isoformat(),
            "git": git_state(repository), "build": build,
            "verification": {"identity": True, "runtimeMode": True, "copiedBytes": True,
                             "signature": "not_checked_by_exporter", "device": "not_checked"},
        }
        checksum = f"{digest}  {filename}\n"
        (staging / (filename + ".sha256")).write_text(checksum, encoding="utf-8", newline="\n")
        _atomic_json(staging / "build-info.json", report)
        if destination.exists():
            # 相同摘要重用已验证导出；不同构建/损坏文件绝不覆盖历史证据。
            previous = json.loads((destination / "build-info.json").read_text(encoding="utf-8"))
            if previous.get("sha256") != digest or sha256(destination / filename) != digest or (
                destination / (filename + ".sha256")
            ).read_text(encoding="utf-8") != checksum:
                raise ValueError("Existing export is corrupt or has a digest prefix conflict")
            report = previous
        else:
            staging.rename(destination)
    result = {"apk": str(destination / filename), "buildInfo": str(destination / "build-info.json"), **report}
    _atomic_json(parent / "latest.json", result)
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--foundation", action="store_true")
    args = parser.parse_args()
    repository = Path(__file__).resolve().parents[2]
    contract = json.loads((repository / "toolchains.json").read_text(encoding="utf-8"))
    sdk = Path(os.environ["ANDROID_HOME"])
    aapt = sdk / "build-tools" / contract["android"]["buildTools"] / ("aapt.exe" if os.name == "nt" else "aapt")
    print(json.dumps(export_apk(repository, foundation=args.foundation, aapt=aapt), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
