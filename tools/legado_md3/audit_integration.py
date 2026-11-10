"""Audit fixed MD3 source/resource retention and, optionally, the actual integrated APK.

This verifies source and packaging evidence only. It never installs an APK or claims
device/UI/network/media acceptance. Reports are written only to a new explicit path.
"""

import argparse
from collections import Counter
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import re
import struct
import sys
from xml.etree import ElementTree as ET
import zipfile

from audit_upstream import ANDROID, KIYORI, LOCK, git, read_blobs, tree
from prepare_library_probe import READER_SHARE_PATHS
from prepare_resources import adapt, resource_file


REQUIRED_CLASSES = (
    "io/legado/app/ui/main/MainActivity",
    "io/legado/app/ui/main/MainScreenKt",
    "io/legado/app/model/localBook/LocalBook",
    "io/legado/app/embedded/DocumentReadActivity",
    "io/legado/app/embedded/LegadoReaderRuntime",
    "io/legado/app/api/ReaderProvider",
    "io/legado/app/service/AudioPlayService",
    "io/legado/app/service/TTSReadAloudService",
    "io/legado/app/service/HttpReadAloudService",
    "io/legado/app/service/CacheBookService",
    "io/legado/app/service/WebService",
    "io/legado/app/data/repository/manga/engine/LocalMangaEngine",
    "io/legado/app/data/repository/manga/translation/MangaLocalInpainter",
    "io/legado/embedded/jsoup/Jsoup",
    "io/legado/embedded/commonmark/node/Node",
    "org/jsoup/Jsoup",
    "org/commonmark/node/Node",
    "com/kiyori/integration/reading/ReaderLauncher",
    "com/kiyori/feature/documents/ReaderDocumentProvider",
)
EXCLUDED_PLATFORM_INPUTS = {
    "app/src/main/java/io/legado/app/utils/FirebaseManager.kt": "不继承上游统计账号或 Firebase 初始化",
}
PLATFORM_RESOURCE_ADAPTATIONS = {
    "app/src/main/res/xml/file_paths.xml": "文件分享仅暴露阅读目录，禁止共享宿主根目录",
}


def file_digest(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def dex_classes(data: bytes) -> set[str]:
    """Read actual class_defs, rather than mistaking referenced string names for definitions."""
    if data[:4] != b"dex\n" or len(data) < 112:
        raise ValueError("Invalid DEX input")
    string_count, string_offset = struct.unpack_from("<II", data, 56)
    type_count, type_offset = struct.unpack_from("<II", data, 64)
    class_count, class_offset = struct.unpack_from("<II", data, 96)
    strings = []
    for index in range(string_count):
        offset = struct.unpack_from("<I", data, string_offset + index * 4)[0]
        while data[offset] & 0x80:
            offset += 1
        offset += 1
        end = data.index(0, offset)
        strings.append(data[offset:end])
    types = [strings[struct.unpack_from("<I", data, type_offset + index * 4)[0]]
             for index in range(type_count)]
    return {types[struct.unpack_from("<I", data, class_offset + index * 32)[0]].decode("utf-8")
            for index in range(class_count)}


def read_apk_asset(package: zipfile.ZipFile, name: str) -> bytes:
    """Read an asset when the APK writer omitted ZIP's UTF-8 name flag.

    Android's asset table retains the original UTF-8 path bytes, while Python's
    zipfile decodes an unflagged entry as CP437.  Try the normal standards
    compliant spelling first, then the reversible CP437 display spelling; in
    both cases the content digest remains the authoritative check.
    """
    try:
        return package.read(name)
    except KeyError:
        encoded_name = name.encode("utf-8").decode("cp437")
        return package.read(encoded_name)


def audit(upstream: Path, apk: Path | None = None) -> dict:
    root = KIYORI / "libraries/reader"
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    provenance = json.loads((root / "upstream.json").read_text(encoding="utf-8"))
    for key in ("commit", "tree", "product", "repository"):
        if lock[key] != provenance[key]:
            raise ValueError(f"Reader provenance differs from lock: {key}")
    # 关于页显示固定上游的版本，不能把宿主包版本误报为阅读器版本。
    version_source = git(upstream, "show", f"{lock['commit']}:app/version.properties").decode("utf-8")
    version_numbers = dict(re.findall(r"^VERSION_(MAJOR|MINOR|PATCH)=(\d+)$", version_source, re.MULTILINE))
    if len(version_numbers) != 3:
        raise ValueError("Pinned reader version is missing a numeric component")
    upstream_version = ".".join(version_numbers[key] for key in ("MAJOR", "MINOR", "PATCH"))
    reader_gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    if f'val md3SourceVersion = "{upstream_version}"' not in reader_gradle.splitlines():
        raise ValueError(f"Reader About version must match pinned appComic version: {upstream_version}")
    names = {key.encode(): value.encode() for key, value in provenance["resource_map"].items()}
    missing, changed, resource_errors, assets = [], [], [], {}
    original_markdown_count = 0
    source_counts = Counter()
    upstream_components = set()
    original_license = None
    for blob, content in read_blobs(upstream, tree(upstream, lock)):
        if blob.path.as_posix() in EXCLUDED_PLATFORM_INPUTS:
            continue
        if blob.path.as_posix() == "LICENSE":
            original_license = content
        path, expected = adapt(blob.path, content, names)
        file = root.joinpath(*path.parts)
        if not file.is_file() or file.resolve() != file:
            missing.append(path.as_posix())
            continue
        actual = file.read_bytes()
        if blob.path.suffix == ".md":
            if actual != content:
                raise ValueError(f"Original reader Markdown changed: {path}")
            original_markdown_count += 1
        source_counts[blob.path.parts[0]] += 1
        if actual != expected:
            changed.append(path.as_posix())
        # 界面资源只有资源符号可改；所有布局、主题参数、翻译与图标均逐字节核对。
        if (resource_file(blob.path) is not None and actual != expected
                and blob.path.as_posix() not in PLATFORM_RESOURCE_ADAPTATIONS):
            resource_errors.append(path.as_posix())
        parts = blob.path.parts
        if parts[:2] == ("app", "src") and len(parts) > 4 and parts[2] in {"main", "comic"} and parts[3] == "assets":
            if actual != content:
                raise ValueError(f"Original reader asset changed: {path}")
            name = "assets/" + "/".join(parts[4:])
            if name in assets and assets[name] != hashlib.sha256(content).hexdigest():
                raise ValueError(f"Reader asset collision: {name}")
            assets[name] = hashlib.sha256(content).hexdigest()
        if blob.path.as_posix() == "app/src/main/AndroidManifest.xml":
            for node in ET.fromstring(content).find("application"):
                name = node.get(ANDROID + "name", "")
                if node.tag in {"activity", "service", "receiver", "provider"} and name.startswith("."):
                    if not name.startswith(".ui.main.Launcher"):
                        upstream_components.add("io.legado.app" + name)
    if missing:
        raise ValueError(f"Missing original reader inputs: {missing}")
    if resource_errors:
        raise ValueError(f"Reader UI resource values changed beyond renaming: {resource_errors}")
    if (root / "app/src/main/res/xml/legado_md3_file_paths.xml").read_bytes() != READER_SHARE_PATHS.encode():
        raise ValueError("Reader share paths differ from the audited narrow configuration")
    if (root / "LICENSE").read_bytes() != original_license:
        raise ValueError("Reader license changed")
    manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
    components = {node.get(ANDROID + "name"): node for node in manifest.find("application")
                  if node.tag in {"activity", "service", "receiver", "provider"}}
    if upstream_components - components.keys():
        raise ValueError(f"Original reader components missing: {sorted(upstream_components - components.keys())}")
    for name, node in components.items():
        if node.get(ANDROID + "process") != ":reader":
            raise ValueError(f"Reader component escaped its process: {name}")
        for intent in node.findall("intent-filter"):
            if any(item.get(ANDROID + "name") == "android.intent.category.LAUNCHER" for item in intent):
                raise ValueError("Reader must not register a second launcher")
    modified_after_import = [item["path"] for item in provenance["imported_files"]
        if hashlib.sha256((root / item["path"]).read_bytes()).hexdigest() != item["sha256"]]
    report = {"observedAtUtc": datetime.now(timezone.utc).isoformat(), "upstreamCommit": lock["commit"],
              "product": lock["product"], "upstreamVersion": upstream_version, "originalInputCounts": dict(source_counts),
              "originalInputsPresent": sum(source_counts.values()), "missingInputs": [],
              "originalMarkdownByteExact": original_markdown_count,
              "excludedPlatformInputs": EXCLUDED_PLATFORM_INPUTS,
              "platformResourceAdaptations": PLATFORM_RESOURCE_ADAPTATIONS,
              "resourceValuesPreserved": True, "originalAssets": len(assets),
              "originalComponentsPreserved": len(upstream_components), "readerComponents": len(components),
              "adaptedOriginalFiles": changed, "modifiedAfterImport": modified_after_import,
              "deviceVerified": False}
    if apk is not None:
        before = file_digest(apk)
        with zipfile.ZipFile(apk) as package:
            if len(package.namelist()) != len(set(package.namelist())):
                raise ValueError("APK contains duplicate entries")
            for name, digest in assets.items():
                if hashlib.sha256(read_apk_asset(package, name)).hexdigest() != digest:
                    raise ValueError(f"Packaged reader asset differs from fixed source: {name}")
            classes = set()
            for name in package.namelist():
                if re.fullmatch(r"classes\d*\.dex", name):
                    classes.update(dex_classes(package.read(name)))
            # 检查 Manifest 中全部真实阅读组件的 DEX 定义，避免只保留声明或
            # 少量入口类就把完整移植记为合包成功。
            required_components = {name.replace(".", "/") for name in components}
            absent = sorted(name for name in set(REQUIRED_CLASSES) | required_components
                            if f"L{name};" not in classes)
            if absent:
                raise ValueError(f"Integrated APK lacks actual reader class definitions: {absent}")
        if file_digest(apk) != before:
            raise ValueError("APK changed during audit")
        report["apk"] = {"path": str(apk.resolve()), "sha256": before, "bytes": apk.stat().st_size,
                         "originalAssetsByteExact": len(assets), "requiredClassDefinitions": len(REQUIRED_CLASSES),
                         "readerComponentClassDefinitions": len(required_components)}
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--upstream", type=Path, required=True)
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    try:
        result = audit(args.upstream, args.apk)
        output = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
        if args.report is not None:
            with args.report.open("x", encoding="utf-8", newline="\n") as file:
                file.write(output)
        print(output)
    except (OSError, ValueError, KeyError, ET.ParseError, zipfile.BadZipFile) as error:
        print(f"Reader integration audit failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
