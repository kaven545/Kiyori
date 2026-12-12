"""Check R8 mapping provenance and the actual optimized Android JNI boundary."""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
from typing import BinaryIO
import zipfile

from check_message_processing_dex import _run_apkanalyzer


STRING = "Ljava/lang/String;"
GENERATION = "com.kiyori.platform.anima.AnimaGenerationBridge"
OBSERVER = GENERATION + "$Observer"
OBSERVER_TYPE = "L" + OBSERVER.replace(".", "/") + ";"
SEARCH_ARGUMENTS = f"{STRING}[{STRING}{STRING}ZZII"
GENERATION_ARGUMENTS = f"J{STRING}[I[I[F[F"

# 这些是二进制签名。只检查 mapping 中是否改名无法发现被删除的方法、非 native 替身或签名变化。
JNI_METHODS = {
    "com.kiyori.platform.ai.KiyoriResponsesCore": {
        "compileRequest": f"({STRING}Z){STRING}",
        "compileModelRequest": f"({STRING}{STRING}){STRING}",
        "applyRequestFeatures": f"({STRING}){STRING}",
        "resolveModelProfile": f"({STRING}){STRING}",
        "projectUsage": f"({STRING}){STRING}",
        "observeUsage": f"({STRING}{STRING}){STRING}",
        "classifyHttpFailure": "(IZ)I",
        "compileToolDiscovery": f"({STRING}Z){STRING}",
        "compilePromptCacheKey": f"({STRING}){STRING}",
        "coordinateToolInvocation": f"({STRING}){STRING}",
        "classifyCancellationReceipt": f"({STRING}){STRING}",
        "openCommittedStream": f"({STRING})J",
        "committedStreamAction": f"(JI{STRING}){STRING}",
        "closeCommittedStream": "(J)V",
    },
    "com.kiyori.platform.memory.KiyoriMemoryCore": {
        "planDocument": f"({STRING}){STRING}",
        "projectGraph": f"({STRING}){STRING}",
    },
    "com.kiyori.platform.search.KiyoriNativeSearch": {
        "searchJson": f"({SEARCH_ARGUMENTS}){STRING}",
        "searchCancellableJson": f"(J{SEARCH_ARGUMENTS}){STRING}",
        "openSearchCancellation": "()J",
        "cancelSearch": "(J)V",
        "closeSearchCancellation": "(J)V",
    },
    "com.kiyori.platform.anima.AnimaTokenizerBridge": {
        "nativeTokenize": f"({STRING * 3}){STRING}",
    },
    GENERATION: {
        "createTask": "()J",
        "runtimeVersion": f"(){STRING}",
        "cancelTask": "(J)V",
        "releaseTask": "(J)V",
        "generate": f"({GENERATION_ARGUMENTS}IIZ{OBSERVER_TYPE})[B",
        "generateHarem": f"({GENERATION_ARGUMENTS}IIII{OBSERVER_TYPE})[B",
    },
}
CALLBACKS = {OBSERVER: {"onProgress": "(III)V", "onPerformance": "(IJJJ)V"}}


_L8 = b"# L8 Desugaring Mapping\n"
_COMPOSE = b"ComposeStackTrace -> $$compose:\n"
_BOUNDARIES = (b"\n\n" + _L8, b"\n" + _COMPOSE)


def _check_appended_mapping(source: BinaryIO) -> None:
    """Only accept the L8 and Compose sections emitted by the pinned Android toolchain."""
    line = source.readline(65536)
    if line == b"\n":
        if source.readline(65536) != _L8:
            raise ValueError("Invalid L8 header")
        classes = 0
        while (line := source.readline(65536)) and line != _COMPOSE:
            if not line.endswith(b"\n"):
                raise ValueError("Incomplete L8 mapping")
            if line.startswith(b"j$.") and b" -> " in line and line.endswith(b":\n"):
                classes += 1
            elif not classes or not line.startswith((b"    ", b'# {"')):
                raise ValueError("Unexpected L8 mapping entry")
        if not classes:
            raise ValueError("Empty L8 mapping")
        if not line:
            return
    if line != _COMPOSE:
        raise ValueError("Invalid Compose mapping header")
    entries = 0
    while line := source.readline(65536):
        if not line.startswith(b"    ") or not line.endswith(b"\n") or b" -> " not in line:
            raise ValueError("Unexpected Compose mapping entry")
        entries += 1
    if not entries:
        raise ValueError("Empty Compose mapping")


def _mapping_hashes(source: BinaryIO) -> tuple[str, str]:
    # DEX 保留合并前的 R8 ID。AGP 追加 L8 和 Compose 时重算整份正文的 pg_map_hash。
    # 单次流式散列保留分隔行可能跨块的末尾字节，原始正文包含其末尾换行。
    digest = hashlib.sha256()
    overlap = max(map(len, _BOUNDARIES)) - 1
    tail = b""
    for chunk in iter(lambda: source.read(1024 * 1024), b""):
        data = tail + chunk
        offsets = [data.find(marker) for marker in _BOUNDARIES]
        start = min((offset for offset in offsets if offset >= 0), default=-1)
        if start >= 0:
            suffix = source.tell() - len(data) + start + 1
            digest.update(data[:start + 1])
            raw = digest.hexdigest()
            digest.update(data[start + 1:])
            for remaining in iter(lambda: source.read(1024 * 1024), b""):
                digest.update(remaining)
            source.seek(suffix)
            _check_appended_mapping(source)
            return raw, digest.hexdigest()
        digest.update(data[:-overlap])
        tail = data[-overlap:]
    digest.update(tail)
    return digest.hexdigest(), digest.hexdigest()


def mapping_id(mapping: Path) -> str:
    """Verify the complete file body and the original R8 mapping bound to the DEX."""
    with mapping.open("rb") as source:
        headers = {}
        for _ in range(64):
            line = source.readline(8192)
            if not line.startswith(b"# ") or not line.endswith(b"\n"):
                raise ValueError("Incomplete R8 mapping header")
            key, _, value = line[2:].decode("utf-8").strip().partition(": ")
            if key in ("compiler", "pg_map_id", "pg_map_hash"):
                if key in headers:
                    raise ValueError(f"Duplicate mapping header: {key}")
                headers[key] = value
            if key == "pg_map_hash":
                break
        if headers.get("compiler") != "R8":
            raise ValueError("Expected an R8 mapping")
        identifier = headers.get("pg_map_id", "")
        if not re.fullmatch("[a-f0-9]{7,64}", identifier):
            raise ValueError("Invalid R8 mapping ID")
        raw, complete = _mapping_hashes(source)
        if (raw == hashlib.sha256(b"").hexdigest()
                or headers.get("pg_map_hash") != "SHA-256 " + complete
                or not raw.startswith(identifier)):
            raise ValueError("R8 mapping hash mismatch or empty mapping")
        return identifier


def check_marker(archive: Path, identifier: str) -> None:
    """Cross-check the mapping against the embedded R8 DEX marker, not the APK filename."""
    with zipfile.ZipFile(archive) as package:
        names = package.namelist()
        if len(set(names)) != len(names) or "classes.dex" not in names:
            raise ValueError("Duplicate archive entries or missing primary DEX")
        for name in names:
            if not re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", name):
                continue
            with package.open(name) as dex:
                if not re.fullmatch(rb"dex\n\d{3}\x00", dex.read(8)):
                    raise ValueError(f"Invalid DEX header: {name}")
                tail = b""
                for chunk in iter(lambda: dex.read(1024 * 1024), b""):
                    data = tail + chunk
                    for match in re.finditer(rb"~~R8(\{[^\x00]{1,4096}\})\x00", data):
                        try:
                            marker = json.loads(match[1])
                        except (UnicodeError, json.JSONDecodeError):
                            continue
                        if (marker.get("backend") == "dex" and marker.get("compilation-mode") == "release"
                                and marker.get("pg-map-id") == identifier):
                            return
                    tail = data[-4200:]
    raise ValueError("No R8 DEX marker matches this mapping")


def check_class(owner: str, smali: str) -> None:
    descriptor = "L" + owner.replace(".", "/") + ";"
    classes = [line.split()[-1] for line in smali.splitlines() if line.startswith(".class ")]
    if classes != [descriptor]:
        raise ValueError(f"Missing or ambiguous DEX class: {owner}")
    methods = JNI_METHODS.get(owner) or CALLBACKS[owner]
    for name, signature in methods.items():
        declarations = [line.split() for line in smali.splitlines()
                        if line.startswith(".method ") and line.split()[-1].startswith(name + "(")]
        if len(declarations) != 1 or declarations[0][-1] != name + signature:
            raise ValueError(f"Missing, overloaded or altered DEX method: {owner}.{name}")
        flags = set(declarations[0][1:-1])
        if owner in JNI_METHODS:
            if not {"static", "native"} <= flags:
                raise ValueError(f"Expected static native: {owner}.{name}")
        elif "public" not in flags or {"static", "native"} & flags:
            raise ValueError(f"Expected public instance callback: {owner}.{name}")


def audit(apk: Path, mapping: Path, apkanalyzer: Path) -> dict[str, object]:
    if not apkanalyzer.is_file():
        raise ValueError(f"Missing apkanalyzer: {apkanalyzer}")
    identifier = mapping_id(mapping)
    check_marker(apk, identifier)
    for owner in (*JNI_METHODS, *CALLBACKS):
        # 不传入反混淆文件。验证安装后真正存在的类名与方法签名。
        check_class(owner, _run_apkanalyzer(apkanalyzer, ["dex", "code", "--class", owner], apk))
    with apk.open("rb") as source:
        return {"archiveSha256": hashlib.file_digest(source, "sha256").hexdigest(),
                "r8MapId": identifier, "jniMethods": sum(map(len, JNI_METHODS.values())),
                "callbacks": sum(map(len, CALLBACKS.values()))}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--mapping", required=True, type=Path)
    parser.add_argument("--apkanalyzer", required=True, type=Path)
    args = parser.parse_args()
    print(json.dumps(audit(args.apk, args.mapping, args.apkanalyzer), indent=2))


if __name__ == "__main__":
    main()
