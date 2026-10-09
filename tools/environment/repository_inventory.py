"""Inventory every repository directory without following links or changing files."""
from __future__ import annotations

import argparse
from collections import defaultdict
import json
import os
from pathlib import Path
import subprocess
import sys


def inventory(repository: Path) -> dict[str, object]:
    root = repository.resolve(strict=True)
    # The parent records a gitlink, not the terminal's source files. Include the
    # initialized submodule index so its source is never labelled disposable data.
    tracked_output = subprocess.check_output(["git", "ls-files", "--recurse-submodules", "-z"], cwd=root)
    tracked = {os.fsdecode(path).replace("\\", "/") for path in tracked_output.split(b"\0") if path}
    directories: dict[str, dict[str, int]] = defaultdict(
        lambda: {"bytes": 0, "files": 0, "trackedBytes": 0, "trackedFiles": 0}
    )
    links: list[str] = []
    errors: list[str] = []
    largest: list[dict[str, object]] = []
    for base, children, files in os.walk(root, followlinks=False, onerror=lambda error: errors.append(str(error))):
        parent = Path(base)
        relative = parent.relative_to(root).as_posix()
        directories[relative]
        # Git objects and nested dependency histories are managed by Git, not application files.
        children[:] = [name for name in children if name != ".git"]
        for name in list(children):
            path = parent / name
            if path.is_symlink() or path.is_junction():
                links.append(path.relative_to(root).as_posix())
                children.remove(name)
        for name in files:
            if name == ".git":
                continue
            path = parent / name
            normalized = path.relative_to(root).as_posix()
            try:
                if path.is_symlink():
                    links.append(normalized)
                    continue
                size = path.stat().st_size
            except OSError as error:
                errors.append(str(error))
                continue
            is_tracked = normalized in tracked
            parts = normalized.split("/")
            for length in range(len(parts)):
                row = directories["/".join(parts[:length]) or "."]
                row["bytes"] += size
                row["files"] += 1
                if is_tracked:
                    row["trackedBytes"] += size
                    row["trackedFiles"] += 1
            if size >= 20 * 1024 * 1024:
                largest.append({"path": normalized, "bytes": size, "tracked": is_tracked})
    return {"schemaVersion": 1, "repository": str(root), "gitObjectsIncluded": False,
            "directories": dict(sorted(directories.items())), "links": sorted(links),
            "largestFiles": sorted(largest, key=lambda row: -int(row["bytes"])), "errors": errors}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--report", type=Path, help="Optional new JSON file outside the tracked source tree")
    args = parser.parse_args()
    if args.report is not None and args.report.exists():
        raise FileExistsError(f"Inventory report already exists: {args.report}")
    result = inventory(args.repository)
    if args.report is not None:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        with args.report.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(result, output, ensure_ascii=False, indent=2)
            output.write("\n")
    for path, row in sorted(result["directories"].items(), key=lambda item: -item[1]["bytes"]):
        if "/" not in path:
            print(f'{row["bytes"] / 1024**3:9.3f} GiB {row["files"]:7} files  {path}')
    print(f'Links: {len(result["links"])}; errors: {len(result["errors"])}; report: {args.report}')
    for error in result["errors"]:
        print(error, file=sys.stderr)
    return 1 if result["errors"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
