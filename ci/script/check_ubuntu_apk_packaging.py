#!/usr/bin/env python3
"""Audit Ubuntu rootfs members and packaged manifest in a built Kiyori APK.

The terminal runtime selects the current archive through its manifest. This check keeps the
retired Noble archive out of Android delivery while proving that:
1. Both the Resolute archive and manifest appear exactly once;
2. The packaged manifest matches the checked-in source manifest byte-for-byte and passes schema checks;
3. The Resolute archive matches both the source asset and the packaged manifest fields via streaming SHA-256.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import zipfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
CURRENT_NAME = "ubuntu-resolute-arm64-kiyori-v1.tar.xz"
LEGACY_NAME = "ubuntu-noble-aarch64-pd-v4.18.0.tar.xz"
MANIFEST_NAME = "ubuntu-rootfs-manifest.json"
EXPECTED_SCHEMA = "kiyori.rootfs.manifest.v1"
EXPECTED_TUPLE = ("ubuntu", "26.04.1", "resolute", "arm64")
CHUNK_SIZE = 1024 * 1024


def sha256_bytes(payload: bytes) -> str:
    return hashlib.sha256(payload).hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(CHUNK_SIZE), b""):
            digest.update(chunk)
    return digest.hexdigest()


def sha256_zip_member(archive: zipfile.ZipFile, member_name: str) -> tuple[int, str]:
    """Stream-hash a ZIP member without loading the ~51 MiB archive into memory at once (APK-05)."""
    digest = hashlib.sha256()
    total_bytes = 0
    with archive.open(member_name, "r") as stream:
        for chunk in iter(lambda: stream.read(CHUNK_SIZE), b""):
            total_bytes += len(chunk)
            digest.update(chunk)
    return total_bytes, digest.hexdigest()


def audit_ubuntu_apk(repository: Path, apk: Path) -> dict[str, object]:
    repository = repository.resolve()
    apk = apk.resolve()
    source_asset = repository / "libraries/terminal" / "src" / "main" / "assets" / CURRENT_NAME
    source_manifest = repository / "libraries/terminal" / "src" / "main" / "assets" / MANIFEST_NAME

    if not apk.is_file():
        raise ValueError(f"Debug APK is missing: {apk}")
    if not source_asset.is_file():
        raise ValueError(f"Resolute source asset is missing: {source_asset}")
    if not source_manifest.is_file():
        raise ValueError(f"Rootfs manifest is missing: {source_manifest}")

    source_manifest_bytes = source_manifest.read_bytes()
    source_manifest_hash = sha256_bytes(source_manifest_bytes)
    source_asset_bytes = source_asset.stat().st_size
    source_asset_hash = sha256_file(source_asset)

    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        current_members = [name for name in names if name == f"assets/{CURRENT_NAME}"]
        legacy_members = [name for name in names if name == f"assets/{LEGACY_NAME}"]
        manifest_members = [name for name in names if name == f"assets/{MANIFEST_NAME}"]
        if current_members != [f"assets/{CURRENT_NAME}"]:
            raise ValueError(
                f"归档不符: APK must contain exactly one Resolute rootfs member, found {len(current_members)}"
            )
        if legacy_members:
            raise ValueError("归档不符: APK still contains the retired Noble rootfs member")
        if manifest_members != [f"assets/{MANIFEST_NAME}"]:
            raise ValueError(
                f"源清单不符: APK must contain exactly one rootfs manifest, found {len(manifest_members)}"
            )

        packaged_manifest_bytes = archive.read(manifest_members[0])
        packaged_manifest_hash = sha256_bytes(packaged_manifest_bytes)
        if packaged_manifest_bytes != source_manifest_bytes:
            raise ValueError(
                "源清单不符: Packaged rootfs manifest differs from checked-in source manifest "
                f"(source={source_manifest_hash} apk={packaged_manifest_hash})"
            )

        try:
            packaged_manifest = json.loads(packaged_manifest_bytes.decode("utf-8"))
        except (UnicodeDecodeError, ValueError) as exc:
            raise ValueError("源清单不符: Packaged rootfs manifest is not valid UTF-8 JSON") from exc

        if not isinstance(packaged_manifest, dict):
            raise ValueError("源清单不符: Packaged rootfs manifest root must be a JSON object")
        if packaged_manifest.get("schema") != EXPECTED_SCHEMA:
            raise ValueError(
                f"源清单不符: unexpected rootfs manifest schema={packaged_manifest.get('schema')}"
            )
        actual_tuple = (
            packaged_manifest.get("distribution"),
            packaged_manifest.get("release"),
            packaged_manifest.get("codename"),
            packaged_manifest.get("architecture"),
        )
        if actual_tuple != EXPECTED_TUPLE:
            raise ValueError(f"源清单不符: unexpected distribution/release/codename/arch={actual_tuple}")

        asset_meta = packaged_manifest.get("asset")
        if not isinstance(asset_meta, dict) or asset_meta.get("filename") != CURRENT_NAME:
            raise ValueError(
                f"源清单不符: manifest asset.filename mismatch ({asset_meta.get('filename') if isinstance(asset_meta, dict) else None})"
            )

        packaged_bytes, packaged_hash = sha256_zip_member(archive, current_members[0])

    if packaged_bytes != source_asset_bytes or packaged_hash != source_asset_hash:
        raise ValueError(
            "归档不符: Packaged Resolute asset differs from checked-in source asset "
            f"(source={source_asset_bytes}B/{source_asset_hash} apk={packaged_bytes}B/{packaged_hash})"
        )
    if asset_meta.get("compressedBytes") != packaged_bytes or asset_meta.get("sha256") != packaged_hash:
        raise ValueError(
            "归档不符: Packaged Resolute asset disagrees with packaged manifest "
            f"(manifest={asset_meta.get('compressedBytes')}B/{asset_meta.get('sha256')} "
            f"apk={packaged_bytes}B/{packaged_hash})"
        )

    return {
        "apkBytes": apk.stat().st_size,
        "resoluteMembers": len(current_members),
        "resoluteBytes": packaged_bytes,
        "resoluteSha256": packaged_hash,
        "nobleMembers": len(legacy_members),
        "manifestMembers": len(manifest_members),
        "manifestSha256": packaged_manifest_hash,
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--repository",
        type=Path,
        default=ROOT,
        help="Kiyori repository root",
    )
    parser.add_argument(
        "--apk",
        type=Path,
        default=None,
        help="APK to inspect (defaults to build/android/app/outputs/apk/debug/app-debug.apk)",
    )
    args = parser.parse_args()

    repository = args.repository.resolve()
    apk = (args.apk or repository / "build/android/app" / "outputs" / "apk" / "debug" / "app-debug.apk").resolve()
    try:
        report = audit_ubuntu_apk(repository, apk)
    except ValueError as exc:
        raise SystemExit(str(exc)) from exc

    print("Ubuntu APK packaging: PASS")
    print(f"- apk_bytes={report['apkBytes']}")
    print(
        f"- resolute_members={report['resoluteMembers']} "
        f"bytes={report['resoluteBytes']} sha256={report['resoluteSha256']}"
    )
    print(f"- noble_members={report['nobleMembers']}")
    print(
        f"- manifest_members={report['manifestMembers']} "
        f"manifest_sha256={report['manifestSha256']}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
