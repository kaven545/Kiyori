"""Verify and optionally extract a locked, clean Legado MD3 import from Git blobs."""

import argparse
from collections import Counter
from dataclasses import dataclass
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
from xml.etree import ElementTree


LOCK = Path(__file__).with_name("source_lock.json")
KIYORI = Path(__file__).resolve().parents[2]
ANDROID = "{http://schemas.android.com/apk/res/android}"
INLINE_ID = re.compile(rb"@\+id/([a-zA-Z0-9_]+)")


@dataclass(frozen=True)
class Blob:
    path: PurePosixPath
    oid: str
    size: int


def git(source: Path, *args: str) -> bytes:
    return subprocess.check_output(["git", "-C", str(source), *args])


def tree(source: Path, lock: dict) -> list[Blob]:
    commit = lock["commit"]
    if git(source, "rev-parse", f"{commit}^{{tree}}").strip().decode() != lock["tree"]:
        raise ValueError("Upstream commit has an unexpected root tree")
    raw = git(source, "ls-tree", "-r", "-l", "-z", commit, "--", *lock["paths"])
    blobs = []
    seen = set()
    for entry in filter(None, raw.split(b"\0")):
        metadata, name = entry.split(b"\t", 1)
        mode, kind, oid, size = metadata.decode("ascii").split()
        path = PurePosixPath(name.decode("utf-8"))
        key = str(path).casefold()
        if (
            mode not in {"100644", "100755"}
            or kind != "blob"
            or path.is_absolute()
            or ".." in path.parts
            or any(re.search(r'[<>:"\\|?*]|[ .]$', part) for part in path.parts)
            or key in seen
        ):
            raise ValueError(f"Unsupported or ambiguous Git path: {path}")
        seen.add(key)
        blobs.append(Blob(path, oid, int(size)))
    for prefix in lock["paths"]:
        required = PurePosixPath(prefix)
        if not any(required == blob.path or required in blob.path.parents for blob in blobs):
            raise ValueError(f"Locked path missing from Git tree: {prefix}")
    return blobs


def read_blobs(source: Path, blobs: list[Blob]):
    # 一个 Git 进程逐个读对象；不读取本地工作区、LFS 指针之外的替代数据或私有配置。
    with subprocess.Popen(
        ["git", "-C", str(source), "cat-file", "--batch"],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
    ) as process:
        assert process.stdin is not None and process.stdout is not None
        try:
            for blob in blobs:
                process.stdin.write((blob.oid + "\n").encode("ascii"))
                process.stdin.flush()
                expected = f"{blob.oid} blob {blob.size}\n".encode("ascii")
                if process.stdout.readline() != expected:
                    raise ValueError(f"Cannot read Git blob: {blob.path}")
                content = process.stdout.read(blob.size)
                if len(content) != blob.size or process.stdout.read(1) != b"\n":
                    raise ValueError(f"Incomplete Git blob: {blob.path}")
                if hashlib.sha1(f"blob {len(content)}\0".encode() + content).hexdigest() != blob.oid:
                    raise ValueError(f"Git blob digest mismatch: {blob.path}")
                if content.startswith(b"version https://git-lfs.github.com/spec/v1\n"):
                    raise ValueError(f"Import requires an actual asset, found Git LFS pointer: {blob.path}")
                yield blob, content
            process.stdin.close()
            if process.wait() != 0:
                raise ValueError("git cat-file failed")
        finally:
            if process.poll() is None:
                process.kill()


def resource_symbols(folder: str, name: str, content: bytes) -> set[str]:
    """Inventory potential Android resource key collisions before AAPT merging."""
    kind = folder.split("-", 1)[0]
    symbols = set()
    if kind == "values":
        for node in ElementTree.fromstring(content):
            tag, resource = node.tag, node.get("name")
            if tag == "declare-styleable":
                tag = "styleable"
                symbols.update(f"attr/{attr_name}" for child in node.findall("attr")
                               if (attr_name := child.get("name")) and ":" not in attr_name
                               and (child.get("format") or len(child)))
            elif tag in {"item", "public"}:
                tag = node.get("type")
            elif tag in {"integer-array", "string-array"}:
                tag = "array"
            if tag and resource and ":" not in resource:
                symbols.add(f"{tag}/{resource}")
    else:
        symbols.add(f"{kind}/{name.split('.', 1)[0]}")
        if name.endswith(".xml"):
            symbols.update(f"id/{value.decode('ascii')}" for value in INLINE_ID.findall(content))
    return symbols


def audit(source: Path, lock: dict, destination: Path | None) -> dict:
    blobs = tree(source, lock)
    if destination is not None:
        destination = destination.resolve()
        work = (KIYORI / "work").resolve()
        if work not in destination.parents or work != KIYORI / "work":
            raise ValueError("Extraction requires a new directory under Kiyori's real work directory")
        destination.mkdir(parents=True, exist_ok=False)

    assets, resources, components, manifest = set(), set(), [], []
    for blob, content in read_blobs(source, blobs):
        path = blob.path
        parts = path.parts
        if parts[:2] == ("app", "src") and parts[2] in {"main", "comic"}:
            if parts[3] == "res":
                resources.update(resource_symbols(parts[4], parts[-1], content))
            elif parts[3] == "assets":
                assets.add("/".join(parts[4:]))
            elif parts[3] == "AndroidManifest.xml":
                app = ElementTree.fromstring(content).find("application")
                if app is not None:
                    components.extend({"kind": node.tag, "name": node.get(ANDROID + "name"),
                                       "exported": node.get(ANDROID + "exported"),
                                       "process": node.get(ANDROID + "process"),
                                       "authorities": node.get(ANDROID + "authorities")}
                                      for node in app if node.get(ANDROID + "name"))
        manifest.append({"path": path.as_posix(), "git_blob": blob.oid, "bytes": blob.size,
                         "sha256": hashlib.sha256(content).hexdigest()})
        if destination is not None:
            target = destination.joinpath(*parts)
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("xb") as stream:
                stream.write(content)

    host_resources, host_assets = set(), set()
    for source_set in (KIYORI / "apps/android/src").iterdir():
        for resource in (source_set / "res").glob("*/*"):
            if resource.is_file():
                host_resources.update(resource_symbols(resource.parent.name, resource.name, resource.read_bytes()))
        for asset in (source_set / "assets").rglob("*"):
            if asset.is_file():
                host_assets.add(asset.relative_to(source_set / "assets").as_posix())
    return {
        "repository": lock["repository"], "commit": lock["commit"], "tree": lock["tree"],
        "product": lock["product"], "file_count": len(blobs),
        "byte_count": sum(blob.size for blob in blobs),
        "source_counts": dict(sorted(Counter(blob.path.suffix or "[no extension]" for blob in blobs).items())),
        "resource_collisions": sorted(resources & host_resources),
        "asset_collisions": sorted(assets & host_assets),
        "android_components": components,
        "files": manifest,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True, help="Local Git checkout containing the locked commit")
    parser.add_argument("--extract", type=Path, help="New extraction directory under Kiyori work/")
    args = parser.parse_args()
    try:
        lock = json.loads(LOCK.read_text(encoding="utf-8"))
        report = audit(args.source, lock, args.extract)
        if args.extract is not None:
            with (args.extract / "kiyori-upstream-inventory.json").open("x", encoding="utf-8", newline="\n") as file:
                json.dump(report, file, ensure_ascii=False, indent=2)
                file.write("\n")
        report.pop("files")
        print(json.dumps(report, ensure_ascii=False, indent=2))
    except (OSError, ValueError, subprocess.CalledProcessError, ElementTree.ParseError) as error:
        print(f"Legado MD3 source audit failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
