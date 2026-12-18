"""Record and verify identity and checksums beside the current APK without copying or archiving it."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

from check_android_mode import verify_android_mode

STALE_SIDECAR_MESSAGE = "安装包已更新，请重新核验"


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
        if {"assets/accessibility.apk", "assets/accessibility_version.txt"} & set(package.namelist()):
            raise ValueError("Retired accessibility companion APK must not be packaged")
        for name, application_id in (("desktop", "com.ai.assistance.operit.desktop"),):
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


def _atomic_write_bytes(path: Path, payload: bytes) -> None:
    with tempfile.NamedTemporaryFile(dir=path.parent, suffix=".tmp", delete=False) as output:
        temporary = Path(output.name)
        output.write(payload)
        output.flush()
        os.fsync(output.fileno())
    try:
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def _atomic_json(path: Path, value: dict[str, object]) -> None:
    payload = (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    _atomic_write_bytes(path, payload)


def verify_exported_sidecars(apk: Path) -> dict[str, object]:
    """Verify .sha256 and build-info.json strictly match the actual APK (APK-01).

    Never deletes or mutates the APK. Raises ValueError with STALE_SIDECAR_MESSAGE whenever
    either sidecar is absent, unreadable, or disagrees with actual filename/bytes/SHA-256.
    """
    source = apk.resolve(strict=True)
    actual_bytes = source.stat().st_size
    actual_sha256 = sha256(source)
    checksum_path = source.with_name(source.name + ".sha256")
    build_info_path = source.parent / "build-info.json"

    if not checksum_path.is_file() or not build_info_path.is_file():
        raise ValueError(f"{STALE_SIDECAR_MESSAGE}: 缺少旁车校验文件（.sha256 或 build-info.json）")

    expected_checksum_line = f"{actual_sha256}  {source.name}\n"
    actual_checksum_text = checksum_path.read_text(encoding="utf-8")
    if actual_checksum_text != expected_checksum_line:
        raise ValueError(f"{STALE_SIDECAR_MESSAGE}: {checksum_path.name} 与实际 APK 摘要不一致")

    try:
        info = json.loads(build_info_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise ValueError(f"{STALE_SIDECAR_MESSAGE}: build-info.json 不可解析") from exc

    if (
        not isinstance(info, dict)
        or info.get("filename") != source.name
        or info.get("bytes") != actual_bytes
        or info.get("sha256") != actual_sha256
    ):
        raise ValueError(
            f"{STALE_SIDECAR_MESSAGE}: build-info.json 与实际 APK 文件名、体积或 SHA-256 不一致"
        )
    return info


def export_apk(repository: Path, *, aapt: Path,
               build: dict[str, object] | None = None) -> dict[str, object]:
    repository = repository.resolve()
    source = repository / "build/android/app/outputs/apk/debug/app-debug.apk"
    # 在读取任何身份之前锁定摘要；并发重建不能把旧身份写到新包的旁车中。
    source.resolve(strict=True).relative_to(repository)
    digest = sha256(source)
    actual_bytes = source.stat().st_size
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
    mode = "native"
    filename = source.name
    parent = source.parent
    # 元数据只写仓库生成目录，不能跟随意外链接写入外部目录。
    parent.resolve().relative_to(repository)
    mode_report = verify_android_mode(source)
    report = {
        "schemaVersion": 1, "product": "Kiyori", **identity, "companions": companions,
        "platform": "android", "configuration": "debug", "mode": mode,
        "filename": filename, "bytes": actual_bytes, "sha256": digest,
        "compressedEntryBytes": mode_report["compressedEntryBytes"],
        "headerBytes": mode_report["headerBytes"],
        "gapBytes": mode_report["gapBytes"],
        "signingBlockBytes": mode_report["signingBlockBytes"],
        "centralDirBytes": mode_report["centralDirBytes"],
        "source": source.relative_to(repository).as_posix(),
        "exportedAtUtc": datetime.now(timezone.utc).isoformat(),
        "git": git_state(repository), "build": build,
        "verification": {"identity": True, "runtimeMode": True, "stableBytes": True,
                         "signature": "not_checked_by_exporter", "device": "not_checked"},
    }
    if sha256(source) != digest or source.stat().st_size != actual_bytes:
        raise ValueError("Source APK changed while recording build information")
    checksum = f"{digest}  {filename}\n".encode("utf-8")
    # 同一变体由 Gradle 原位覆盖；先落盘并 fsync .sha256，再把 build-info.json 作为最后提交点。
    _atomic_write_bytes(source.with_name(filename + ".sha256"), checksum)
    if sha256(source) != digest or source.stat().st_size != actual_bytes:
        raise ValueError("Source APK changed while recording build information")
    result = {"apk": str(source), "buildInfo": str(parent / "build-info.json"), **report}
    _atomic_json(parent / "build-info.json", result)
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--verify",
        action="store_true",
        help="Verify existing .sha256 and build-info.json sidecars against app-debug.apk without rewriting",
    )
    args = parser.parse_args()
    repository = Path(__file__).resolve().parents[2]
    if args.verify:
        source = repository / "build/android/app/outputs/apk/debug/app-debug.apk"
        print(json.dumps(verify_exported_sidecars(source), ensure_ascii=False, indent=2))
        return 0
    contract = json.loads((repository / "toolchains.json").read_text(encoding="utf-8"))
    sdk = Path(os.environ["ANDROID_HOME"])
    aapt = sdk / "build-tools" / contract["android"]["buildTools"] / ("aapt.exe" if os.name == "nt" else "aapt")
    print(json.dumps(export_apk(repository, aapt=aapt), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
