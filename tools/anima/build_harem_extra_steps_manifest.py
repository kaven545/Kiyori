"""从已固定基础清单派生兼容步数扩展；保留基础资产，不下载或重制权重。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from anima_toolchain import ContractError, HERE, sha256

BASE_SHA256 = "d05ff94fcea13023421a3b3bb52aebc0e4ebdc74bede4697c1c22523059b3c39"


def build(base: Path) -> bytes:
    if sha256(base) != BASE_SHA256:
        raise ContractError("Harem base installation identity changed")
    manifest = json.loads(base.read_bytes())
    extra = json.loads((HERE / "harem_extra_steps_source.json").read_bytes())
    if extra["base_source_sha256"] != sha256(HERE / "harem_1mp_source.json"):
        raise ContractError("Harem extra steps source mismatch")
    manifest["generation"]["steps"] = [6, 8, 10, 12]
    for row in extra["files"]:
        manifest["files"].append({"path": row["path"], "bytes": row["size"], "sha256": row["sha256"]})
    manifest["total_bytes"] = sum(row["bytes"] for row in manifest["files"])
    manifest["download_bytes"] = sum(row["bytes"] for row in manifest["files"] if "asset" not in row)
    return (json.dumps(manifest, ensure_ascii=False, indent=2, allow_nan=False) + "\n").encode("utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--verify", action="store_true")
    args = parser.parse_args()
    result = build(args.base)
    if args.verify:
        if args.output.read_bytes() != result:
            raise ContractError("Harem extra steps manifest is not reproducible")
    else:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with args.output.open("xb") as stream:
            stream.write(result)
    print(json.dumps({"status": "harem_extra_steps_manifest_verified", "sha256": hashlib.sha256(result).hexdigest(),
                      "bytes": len(result), "extra_download_bytes": 16646184, "device_executed": False}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
