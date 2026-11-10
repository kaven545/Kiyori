"""Prepare a separate resource-safe Legado source tree without changing upstream UI values."""

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import sys

from audit_upstream import KIYORI, LOCK, resource_symbols


MANIFEST = "kiyori-upstream-inventory.json"
SOURCE_REF = re.compile(rb"(?<![\w.])(?:io\.legado\.app\.)?R\.(string|drawable|xml)\.([a-zA-Z0-9_]+)")
XML_REF = re.compile(rb"(?<![\w\\])([@?])(?:io\.legado\.app:)?(string|drawable|xml)/([a-zA-Z0-9_]+)")
STRING_TAG = re.compile(rb"(<string\s[^<>]*?\bname\s*=\s*)([\"'])([a-zA-Z0-9_]+)\2")
ALLOWED_TYPES = {"string", "drawable", "xml"}


def resource_file(path: PurePosixPath) -> tuple[str, str] | None:
    parts = path.parts
    if len(parts) == 6 and parts[:2] == ("app", "src") and parts[3] == "res":
        return parts[4], path.name
    return None


def adapt(path: PurePosixPath, content: bytes, names: dict[bytes, bytes]) -> tuple[PurePosixPath, bytes]:
    res = resource_file(path)
    if res is not None:
        folder, filename = res
        kind = folder.split("-", 1)[0]
        stem, suffix = filename.split(".", 1)
        replacement = names.get(f"{kind}/{stem}".encode())
        if replacement is not None:
            path = path.with_name(replacement.decode() + "." + suffix)
        if kind == "values":
            # 补丁只改 Android 资源符号；保留值、各语言翻译、主题参数和 XML 排版。
            def rename_string(match: re.Match[bytes]) -> bytes:
                name = names.get(b"string/" + match[3])
                if name is None:
                    return match[0]
                return match[1] + match[2] + name + match[2]

            content = STRING_TAG.sub(rename_string, content)
            if path.as_posix() == "app/src/main/res/values/styles.xml":
                # 原版 AGP 合并值时可跳过纯文本；独立 AAPT2 会拒绝这个伪注释。
                invalid_comment = b"//**********System Style******************//"
                if content.count(invalid_comment) != 1:
                    raise ValueError("Expected exactly one upstream styles.xml pseudo-comment")
                content = content.replace(invalid_comment, b"<!-- System Style -->")
    if path.suffix == ".xml":
        def rename_xml_ref(match: re.Match[bytes]) -> bytes:
            name = names.get(match[2] + b"/" + match[3])
            return match[0] if name is None else match[0][:-len(match[3])] + name

        content = XML_REF.sub(rename_xml_ref, content)
    if path.suffix in {".kt", ".java"}:
        def rename_source_ref(match: re.Match[bytes]) -> bytes:
            name = names.get(match[1] + b"/" + match[2])
            return match[0] if name is None else match[0][:-len(match[2])] + name

        content = SOURCE_REF.sub(rename_source_ref, content)
    return path, content


def prepare(source: Path, target: Path) -> dict:
    source, target = source.resolve(), target.resolve()
    work = KIYORI / "work"
    if work.resolve() != work or work not in target.parents or target == source or source in target.parents:
        raise ValueError("Target must be a separate new directory under Kiyori work/")
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    inventory = json.loads((source / MANIFEST).read_text(encoding="utf-8"))
    if any(inventory[field] != lock[field] for field in ("repository", "commit", "tree", "product")):
        raise ValueError("Source inventory does not match the import lock")
    if inventory["asset_collisions"]:
        raise ValueError(f"Assets need a separate mapping: {inventory['asset_collisions']}")
    mapping = {}
    for key in inventory["resource_collisions"]:
        kind, name = key.split("/", 1)
        if kind not in ALLOWED_TYPES or not re.fullmatch(r"[a-zA-Z0-9_]+", name):
            raise ValueError(f"Resource type needs a dedicated mapping: {key}")
        mapping[key] = "legado_md3_" + name
    names = {key.encode(): name.encode() for key, name in mapping.items()}
    pending = []
    original_symbols, prepared_symbols = set(), set()
    seen = set()
    for item in inventory["files"]:
        path = PurePosixPath(item["path"])
        if path.is_absolute() or any(part == ".." or "\\" in part or ":" in part for part in path.parts):
            raise ValueError(f"Invalid inventory path: {path}")
        source_file = source.joinpath(*path.parts)
        if source_file.resolve() != source_file:
            raise ValueError(f"Refusing linked source: {path}")
        content = source_file.read_bytes()
        git_blob = hashlib.sha1(f"blob {len(content)}\0".encode("ascii") + content).hexdigest()
        if (len(content) != item["bytes"] or git_blob != item["git_blob"]
                or hashlib.sha256(content).hexdigest() != item["sha256"]):
            raise ValueError(f"Source digest mismatch: {path}")
        new_path, adapted = adapt(path, content, names)
        key = new_path.as_posix().casefold()
        if key in seen:
            raise ValueError(f"Renaming creates a duplicate file: {new_path}")
        seen.add(key)
        if (res := resource_file(path)) is not None:
            original_symbols.update(resource_symbols(*res, content))
            prepared_symbols.update(resource_symbols(*resource_file(new_path), adapted))
        pending.append((path, new_path, adapted, path != new_path or content != adapted))
    renamed_symbols = {f"{key.split('/')[0]}/{name}" for key, name in mapping.items()}
    if renamed_symbols & original_symbols:
        raise ValueError(f"A remapped symbol already exists: {sorted(renamed_symbols & original_symbols)}")
    expected = (original_symbols - mapping.keys()) | renamed_symbols
    if prepared_symbols != expected:
        raise ValueError(f"Resource definitions differ from the map: {sorted(prepared_symbols ^ expected)}")
    report = {"commit": lock["commit"], "resource_map": mapping,
              "changed": [{"before": old.as_posix(), "after": new.as_posix()}
                          for old, new, _, changed in pending if changed]}
    target.mkdir(parents=True, exist_ok=False)
    for _, path, content, _ in pending:
        output = target.joinpath(*path.parts)
        output.parent.mkdir(parents=True, exist_ok=True)
        with output.open("xb") as stream:
            stream.write(content)
    with (target / "kiyori-resource-overlay.json").open("x", encoding="utf-8", newline="\n") as file:
        json.dump(report, file, ensure_ascii=False, indent=2)
        file.write("\n")
    return {"commit": lock["commit"], "files": len(pending), "changed_files": len(report["changed"]),
            "renamed_resources": len(mapping)}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True, help="Output of audit_upstream.py --extract")
    parser.add_argument("--target", type=Path, required=True, help="New output directory under work/")
    args = parser.parse_args()
    try:
        print(json.dumps(prepare(args.source, args.target), indent=2))
    except (OSError, ValueError) as error:
        print(f"Legado MD3 resource preparation failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
