"""离线审计 Harem v1 容器与 Neuron 8 清单边界；不联网、不调用推理引擎。"""

from __future__ import annotations

import argparse
from dataclasses import asdict
import hashlib
import json
from pathlib import Path
import re

from harem_containers import read_actx, read_amod, read_atxw, read_npug, require


def digest(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def manifest_object(pairs: list[tuple[str, object]]) -> dict:
    result = {}
    for key, value in pairs:
        require(key not in result, "HAREM_DUPLICATE_MANIFEST_KEY")
        result[key] = value
    return result


def inspect(path: Path, *, total_bytes: int | None = None,
            manifest: Path | None = None, graph: str | None = None) -> dict:
    before = digest(path)
    with path.open("rb") as stream:
        magic = stream.read(4)
    result = {"format": magic.decode("ascii", errors="replace"), "input_bytes": path.stat().st_size,
              "input_sha256": before, "complete_file": total_bytes is None,
              "device_executed": False, "execution_compatible": False}
    require((manifest is None) == (graph is None), "HAREM_MANIFEST_GRAPH_PAIR_REQUIRED")
    if magic == b"NPUG":
        value = read_npug(path, prefix_total_bytes=total_bytes)
        result.update(complete_file=value.complete_file, total_bytes=value.total_bytes,
                      operands=len(value.operands), operations=len(value.operations), payload_offset=value.payload_offset,
                      inputs=[dict(index=index, **asdict(value.operands[index])) for index in value.inputs],
                      outputs=[dict(index=index, **asdict(value.operands[index])) for index in value.outputs])
        if manifest is not None:
            require(0 < manifest.stat().st_size <= 1024**2, "HAREM_MANIFEST_TOO_LARGE")
            manifest_hash = digest(manifest)
            metadata = json.loads(manifest.read_text(encoding="utf-8"), object_pairs_hook=manifest_object)
            require(isinstance(metadata, dict) and metadata.get("soc") == "mt6991"
                    and type(metadata.get("runtimeMajor")) is int and metadata["runtimeMajor"] == 8,
                    "HAREM_MANIFEST_TARGET_MISMATCH")
            require(isinstance(metadata.get("graphs"), dict), "HAREM_MANIFEST_GRAPHS_INVALID")
            entry = metadata["graphs"].get(graph)
            require(isinstance(entry, dict) and type(entry.get("stub")) is int
                    and entry["stub"] == value.payload_offset, "HAREM_MANIFEST_STUB_MISMATCH")
            require(type(entry.get("dla")) is int and 0 < entry["dla"] <= 512 * 1024**2
                    and isinstance(entry.get("sha256"), str) and re.fullmatch("[0-9a-f]{64}", entry["sha256"]) is not None,
                    "HAREM_MANIFEST_DLA_INVALID")
            require(digest(manifest) == manifest_hash, "HAREM_INPUT_CHANGED")
            result["manifest"] = {"sha256": manifest_hash, "graph": graph, "stub_bytes_match": True,
                                  "compiled_bytes": entry["dla"], "compiled_sha256": entry["sha256"],
                                  "compiled_file_verified": False}
    elif magic == b"ATXW":
        require(manifest is None, "HAREM_MANIFEST_REQUIRES_NPUG")
        value = read_atxw(path, prefix_total_bytes=total_bytes)
        result.update(complete_file=value.complete_file, total_bytes=value.total_bytes,
                      payload_offset=value.payload_offset, tensors=[asdict(tensor) for tensor in value.tensors])
    else:
        require(total_bytes is None and manifest is None, "HAREM_COMPLETE_FILE_REQUIRED")
        if magic == b"AMOD":
            result.update(asdict(read_amod(path)))
        elif magic == b"ACTX":
            result.update(asdict(read_actx(path)))
        else:
            require(False, "HAREM_INVALID_MAGIC")
    require(digest(path) == before, "HAREM_INPUT_CHANGED")
    result["full_file_sha256"] = before if result["complete_file"] else None
    result["limits"] = ["Container structure only; no model provenance, permission, numerical or device acceptance.",
                        "A prefix digest does not authenticate the omitted weights or any DLA file.",
                        "Storage codes are format-local, not Neuron operand codes; graph routing remains separate."]
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("--prefix-total-bytes", type=int)
    parser.add_argument("--manifest", type=Path)
    parser.add_argument("--graph")
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    require(not args.report.exists(), "HAREM_REPORT_ALREADY_EXISTS")
    result = inspect(args.input, total_bytes=args.prefix_total_bytes, manifest=args.manifest, graph=args.graph)
    # 使用 x 模式，保留已经生成的观察证据，拒绝与输入同路径或覆盖旧报告。
    with args.report.open("x", encoding="utf-8", newline="\n") as stream:
        json.dump(result, stream, indent=2, ensure_ascii=False)
        stream.write("\n")
    print(json.dumps({key: result[key] for key in ("format", "input_bytes", "complete_file", "device_executed")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
