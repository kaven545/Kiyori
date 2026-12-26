"""Reject retired Flutter runtime assets and account for exact APK ZIP layout."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import struct
import zipfile

_LOCAL_HEADER_SIG = b"PK\x03\x04"
_DATA_DESCRIPTOR_SIG = b"PK\x07\x08"
_EOCD_SIG = b"PK\x05\x06"
_ZIP64_LOCATOR_SIG = b"PK\x06\x07"
_ZIP64_EOCD_SIG = b"PK\x06\x06"
_APK_SIG_BLOCK_MAGIC = b"APK Sig Block 42"


def _find_central_directory_offset(apk_bytes_io, file_size: int) -> int:
    """Locate the exact byte offset of the ZIP Central Directory (supporting ZIP64)."""
    tail_size = min(file_size, 65535 + 22)
    apk_bytes_io.seek(file_size - tail_size)
    tail = apk_bytes_io.read(tail_size)
    eocd_rel = tail.rfind(_EOCD_SIG)
    if eocd_rel < 0 or len(tail) - eocd_rel < 22:
        raise ValueError("ZIP End of Central Directory record not found")
    eocd_offset = file_size - tail_size + eocd_rel
    cd_offset = struct.unpack_from("<I", tail, eocd_rel + 16)[0]
    if cd_offset != 0xFFFFFFFF:
        return cd_offset

    locator_offset = eocd_offset - 20
    if locator_offset < 0:
        raise ValueError("ZIP64 End of Central Directory locator missing")
    apk_bytes_io.seek(locator_offset)
    locator = apk_bytes_io.read(20)
    if len(locator) != 20 or locator[:4] != _ZIP64_LOCATOR_SIG:
        raise ValueError("Invalid ZIP64 End of Central Directory locator")
    zip64_eocd_offset = struct.unpack_from("<Q", locator, 8)[0]
    apk_bytes_io.seek(zip64_eocd_offset)
    zip64_eocd = apk_bytes_io.read(56)
    if len(zip64_eocd) != 56 or zip64_eocd[:4] != _ZIP64_EOCD_SIG:
        raise ValueError("Invalid ZIP64 End of Central Directory record")
    return struct.unpack_from("<Q", zip64_eocd, 48)[0]


def inspect_zip_layout(apk: Path, *, gaps: list[dict[str, object]] | None = None) -> dict[str, int]:
    """Compute exact byte-for-byte ZIP structural accounting summing to file size (APK-02)."""
    file_size = apk.stat().st_size
    with zipfile.ZipFile(apk) as package, apk.open("rb") as raw:
        infos = sorted(package.infolist(), key=lambda item: item.header_offset)
        cd_offset = _find_central_directory_offset(raw, file_size)
        if cd_offset > file_size:
            raise ValueError("Central Directory offset exceeds APK file size")

        compressed_entry_bytes = 0
        header_bytes = 0
        gap_bytes = 0
        cursor = 0

        def record_gap(end: int, before: str) -> None:
            nonlocal gap_bytes
            if end > cursor:
                gap_bytes += end - cursor
                if gaps is not None:
                    gaps.append({"offset": cursor, "bytes": end - cursor, "before": before})

        for idx, info in enumerate(infos):
            offset = info.header_offset
            if offset < cursor:
                raise ValueError(f"Overlapping ZIP entry at offset {offset}: {info.filename}")
            record_gap(offset, info.filename)

            raw.seek(offset)
            lfh = raw.read(30)
            if len(lfh) != 30 or lfh[:4] != _LOCAL_HEADER_SIG:
                raise ValueError(f"Invalid ZIP local file header for {info.filename} at {offset}")
            flags = struct.unpack_from("<H", lfh, 6)[0]
            fname_len, extra_len = struct.unpack_from("<HH", lfh, 26)
            local_header_len = 30 + fname_len + extra_len
            data_end = offset + local_header_len + info.compress_size
            next_bound = infos[idx + 1].header_offset if idx + 1 < len(infos) else cd_offset
            if data_end > next_bound:
                raise ValueError(f"ZIP entry payload extends beyond next record: {info.filename}")

            descriptor_len = 0
            if flags & 0x0008:
                # A streaming writer can reserve ZIP64 sizes even for small entries.
                # Match the CRC and both sizes so descriptors never become fake gaps.
                zip64 = 0xFFFFFFFF in struct.unpack_from("<II", lfh, 18) or max(
                    info.compress_size, info.file_size
                ) >= 0xFFFFFFFF
                expected = struct.pack("<IQQ" if zip64 else "<III", info.CRC, info.compress_size, info.file_size)
                raw.seek(data_end)
                peek = raw.read(min(next_bound - data_end, len(expected) + 4))
                if peek.startswith(_DATA_DESCRIPTOR_SIG + expected):
                    descriptor_len = len(expected) + 4
                elif peek.startswith(expected):
                    descriptor_len = len(expected)
                else:
                    raise ValueError(f"Invalid ZIP data descriptor for {info.filename}")

            header_bytes += local_header_len + descriptor_len
            compressed_entry_bytes += info.compress_size
            cursor = data_end + descriptor_len

        signing_block_bytes = 0
        if cd_offset >= cursor + 32:
            raw.seek(cd_offset - 24)
            footer = raw.read(24)
            if len(footer) == 24 and footer[8:] == _APK_SIG_BLOCK_MAGIC:
                size_of_block = struct.unpack_from("<Q", footer, 0)[0]
                total_sig_block = size_of_block + 8
                block_start = cd_offset - total_sig_block
                if total_sig_block >= 32 and block_start >= cursor:
                    raw.seek(block_start)
                    leading = raw.read(8)
                    if len(leading) == 8 and struct.unpack_from("<Q", leading, 0)[0] == size_of_block:
                        signing_block_bytes = total_sig_block
                        record_gap(block_start, "APK Signing Block")
                        cursor = cd_offset

        record_gap(cd_offset, "Central Directory")

        central_dir_bytes = file_size - cd_offset
        accounted = (
            compressed_entry_bytes
            + header_bytes
            + gap_bytes
            + signing_block_bytes
            + central_dir_bytes
        )
        if accounted != file_size:
            raise ValueError(
                f"APK ZIP layout accounting mismatch: accounted={accounted} actual={file_size}"
            )
        return {
            "compressedEntryBytes": compressed_entry_bytes,
            "headerBytes": header_bytes,
            "gapBytes": gap_bytes,
            "signingBlockBytes": signing_block_bytes,
            "centralDirBytes": central_dir_bytes,
        }


def verify_android_mode(apk: Path, *, show_gaps: bool = False) -> dict[str, object]:
    """Inspect actual entries; user development templates are not an embedded runtime."""
    with zipfile.ZipFile(apk) as package:
        names = package.namelist()
        if len(names) != len(set(names)):
            raise ValueError("APK has duplicate ZIP entries")
        assets = any(name.startswith("assets/flutter_assets/") for name in names)
        libraries = any(
            name.startswith("lib/")
            and name.rsplit("/", 1)[-1] in {"libflutter.so", "libkiyori_ffi.so", "libapp.so"}
            for name in names
        )
        if assets or libraries:
            raise ValueError("Native APK contains retired Flutter runtime assets or libraries")
    gaps: list[dict[str, object]] = []
    layout = inspect_zip_layout(apk, gaps=gaps if show_gaps else None)
    return {
        "apk": str(apk.resolve()),
        "mode": "native",
        "bytes": apk.stat().st_size,
        **layout,
        **({"gaps": gaps} if show_gaps else {}),
        "flutterRuntimeAssets": False,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--show-gaps", action="store_true", help="List ZIP gaps by byte offset and following record")
    parser.add_argument("--max-gap-bytes", type=int, help="Fail when total gap bytes exceed this budget")
    args = parser.parse_args()
    if args.max_gap_bytes is not None and args.max_gap_bytes < 0:
        parser.error("--max-gap-bytes must be non-negative")
    report = verify_android_mode(args.apk, show_gaps=args.show_gaps)
    print(json.dumps(report, indent=2))
    if args.max_gap_bytes is not None and int(report["gapBytes"]) > args.max_gap_bytes:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
