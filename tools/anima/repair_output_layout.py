"""从固定身份的 r1 实验包重编译 QKV 三维输出边界；不重新量化、发布或操作手机。"""

from __future__ import annotations

import argparse
import copy
import json
import math
from pathlib import Path
import shutil
import struct
import zipfile

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, sha256
from package_contract import BRANCHES, package_identity, validate_manifest


def encode_graph(graph: dict) -> bytes:
    """与 ANIMANG2 格式逐字节对照；原图未知字段/二进制差异不能被改写掩盖。"""
    out = bytearray(b"ANIMANG2")
    out += struct.pack("<4I", len(graph["operands"]), len(graph["operations"]), len(graph["inputs"]), len(graph["outputs"]))
    for row in graph["operands"]:
        out += struct.pack("<iI", row["type"], len(row["shape"]))
        out += struct.pack("<" + "I" * len(row["shape"]), *row["shape"])
        out += struct.pack("<QQ", row["offset"], row["bytes"])
        scales = row.get("channel_scales", [])
        out += struct.pack("<fiI", row.get("scale", 0), row.get("channel_dimension", -1), len(scales))
        out += struct.pack("<" + "f" * len(scales), *scales)
    for op in graph["operations"]:
        out += struct.pack("<iI", op["code"], len(op["inputs"]))
        out += struct.pack("<" + "I" * len(op["inputs"]), *op["inputs"])
        out += struct.pack("<I", len(op["outputs"]))
        out += struct.pack("<" + "I" * len(op["outputs"]), *op["outputs"])
    for key in ("inputs", "outputs"):
        out += struct.pack("<" + "I" * len(graph[key]), *graph[key])
    return bytes(out)


def reshape_output(graph: dict, constants: bytes, rows: int, dimension: int) -> tuple[dict, bytes]:
    if (type(rows) is not int or type(dimension) is not int or rows <= 0 or dimension <= 0
            or rows * dimension > 64 * 1024 * 1024 or len(graph["outputs"]) != 1):
        raise ContractError("invalid QKV repair shape")
    output = graph["operands"][graph["outputs"][0]]
    if output["type"] != 3 or output["shape"] != [rows * dimension] or output["bytes"] != 0:
        raise ContractError("repair requires the original single rank-one FP32 QKV output")
    graph = copy.deepcopy(graph)
    count = len(graph["operands"])
    offset = (len(constants) + 7) // 8 * 8
    constants += bytes(offset - len(constants)) + struct.pack("<3i", 1, rows, dimension)
    graph["operands"] += [
        {"id": count, "name": "qkv_boundary.shape", "type": 4, "shape": [3], "offset": offset, "bytes": 12},
        {"id": count + 1, "name": "qkv_boundary:0", "type": 3, "shape": [1, rows, dimension], "offset": 0, "bytes": 0},
    ]
    graph["operations"].append({"id": len(graph["operations"]), "name": "qkv_boundary", "code": 22,
                                "inputs": [graph["outputs"][0], count], "outputs": [count + 1]})
    graph["outputs"] = [count + 1]
    return graph, constants


def owned(root: Path, relative: str) -> Path:
    path = root / relative
    if not path.resolve().is_relative_to(root.resolve()) or path.is_symlink() or not path.is_file():
        raise ContractError("repair input must be a regular owned file")
    return path


def write_json(path: Path, data: dict) -> None:
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")


def repair(args) -> dict:
    if args.output.exists():
        raise ContractError("repair output must be new; original packages are preserved")
    manifest_path = owned(args.model, "manifest.json")
    if sha256(manifest_path) != args.expected_manifest_sha256:
        raise ContractError("source package manifest identity mismatch")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    validate_manifest(manifest)
    if not manifest["model_id"].endswith("-r1"):
        raise ContractError("repair only accepts revision one")
    source_files = {row["path"]: row for row in manifest["files"]}
    for name, row in source_files.items():
        path = owned(args.model, name)
        if path.stat().st_size != row["bytes"] or sha256(path) != row["sha256"]:
            raise ContractError("source package payload identity mismatch")
    dit_path = owned(args.dit, "report.json")
    if sha256(dit_path) != manifest["verification"]["evidence_sha256"]["dit"]:
        raise ContractError("development bundle differs from source package evidence")
    dit = json.loads(dit_path.read_text(encoding="utf-8"))
    if (dit["sources"] != manifest["sources"] or dit["latent_shape"] != [1, 16, 64, 64]
            or len(dit["blocks"]) != 28 or dit["partition_profile"] != "fp32_host_qk_v1"):
        raise ContractError("repair requires the original 512 five-graph bundle")
    total = manifest["total_bytes"]
    if shutil.disk_usage(args.output.parent).free < total * 2 + 3 * 1024**3:
        raise ContractError("insufficient space for isolated repaired package and ZIP")
    args.output.mkdir(parents=True)
    fingerprints = {name: sha256(HERE / name) for name in
                    ("repair_output_layout.py", "compile_graph.cpp", "graph_shape_limits.h", "anima_toolchain.py", "package_contract.py", "source_lock.json")}
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    proof = args.output / "compiler"
    proof.mkdir()
    compiler = NeuronHostCompiler(args.sdk, proof, args.wsl_distribution, lock)
    binary, build_command = compiler.build("compile_graph.cpp")
    replacements, branches = {}, []
    for index, block in enumerate(dit["blocks"]):
        if block["index"] != index or block["directory"] != f"block-{index:02d}" or set(block["branches"]) != set(BRANCHES):
            raise ContractError("source block coverage mismatch")
        for name in BRANCHES:
            package_name = f"dit/block-{index:02d}/{name}.dla"
            record = block["branches"][name]
            if record["compilation"]["artifact"]["sha256"] != source_files[package_name]["sha256"]:
                raise ContractError("source DLA differs from original development graph")
            # 56个前半图全部重编译；其余图原字节保留，首层三种布局额外做编译边界检查。
            if not name.endswith(".pre") and index != 0:
                continue
            source = args.dit / f"block-{index:02d}" / name
            assets = {row["file"]: row for row in record["artifacts"]}
            for file in ("graph.json", "graph.bin", "constants.bin"):
                path = owned(args.dit, f"block-{index:02d}/{name}/{file}")
                if path.stat().st_size != assets[file]["size"] or sha256(path) != assets[file]["sha256"]:
                    raise ContractError("source graph artifact changed")
            graph = json.loads((source / "graph.json").read_text(encoding="utf-8"))
            if encode_graph(graph) != (source / "graph.bin").read_bytes():
                raise ContractError("source graph JSON/binary mismatch")
            constants = (source / "constants.bin").read_bytes()
            if name.endswith(".pre"):
                graph, constants = reshape_output(graph, constants, 3072 if name.startswith("self") else 2048, 2048)
            destination = args.output / "graphs" / f"block-{index:02d}" / name
            destination.mkdir(parents=True)
            (destination / "graph.bin").write_bytes(encode_graph(graph))
            (destination / "constants.bin").write_bytes(constants)
            write_json(destination / "graph.json", graph)
            stage = NeuronHostCompiler(args.sdk, destination, args.wsl_distribution, lock)
            command = stage.execute(binary, [stage.path(destination / file) for file in
                                   ("graph.bin", "constants.bin", "block.dla", "native.json")] + ["true"])
            native = json.loads((destination / "native.json").read_text(encoding="utf-8"))
            expected_in = [math.prod(graph["operands"][i]["shape"]) * 4 for i in graph["inputs"]]
            expected_out = [math.prod(graph["operands"][i]["shape"]) * 4 for i in graph["outputs"]]
            if (native.get("status") != "compiled" or native.get("all_operations_supported") is not True
                    or native.get("operation_count") != len(graph["operations"]) or native.get("fp16_relaxation") is not True
                    or native.get("input_bytes") != expected_in or native.get("output_bytes") != expected_out
                    or native.get("dla_bytes") != (destination / "block.dla").stat().st_size):
                raise ContractError("repaired compilation IO contract mismatch")
            if name.endswith(".pre"):
                replacements[package_name] = destination / "block.dla"
            branches.append({"block": index, "branch": name, "replaced": name.endswith(".pre"), "native": native,
                             "original_dla_sha256": source_files[package_name]["sha256"],
                             "compiled_dla_sha256": sha256(destination / "block.dla"), "command": command})
            print(json.dumps({"block": index, "branch": name, "input_bytes": expected_in, "output_bytes": expected_out}), flush=True)
    if len(replacements) != 56:
        raise ContractError("QKV repair coverage incomplete")
    report = {"status": "qkv_output_layout_recompiled", "schema_version": 1, "source_sha256": fingerprints,
              "source_manifest_sha256": args.expected_manifest_sha256, "source_dit_sha256": sha256(dit_path),
              "compiler_build": build_command, "compiler_sha256": sha256(proof / "compile_graph"),
              "replaced_graphs": 56, "checked_compilations": len(branches), "branches": branches,
              "device_executed": False, "quality_accepted": False,
              "limits": ["Host compile-time IO queries only; Android runtime restoration and inference remain unverified.",
                         "Only an identity reshape is appended; all original operations, constants, scales and unmodified payload bytes are preserved."]}
    report_path = args.output / "repair-report.json"
    write_json(report_path, report)
    root = args.output / "model"
    root.mkdir()
    for name, row in source_files.items():
        target = root / name
        target.parent.mkdir(parents=True, exist_ok=True)
        source = replacements.get(name, args.model / name)
        shutil.copyfile(source, target)
        if name not in replacements and sha256(target) != row["sha256"]:
            raise ContractError("unchanged payload differs after copy")
    model_id, title, archive = package_identity(manifest["sources"], 2)
    manifest.update(model_id=model_id, title=title)
    manifest["verification"]["evidence_sha256"]["dit"] = sha256(report_path)
    manifest["files"] = [{"path": name, "bytes": (root / name).stat().st_size, "sha256": sha256(root / name)} for name in sorted(source_files)]
    manifest["total_bytes"] = sum(row["bytes"] for row in manifest["files"])
    validate_manifest(manifest)
    write_json(root / "manifest.json", manifest)
    archive_path = args.output / archive
    with zipfile.ZipFile(archive_path, "x", compression=zipfile.ZIP_STORED, allowZip64=True) as stream:
        stream.write(root / "manifest.json", "manifest.json")
        for row in manifest["files"]:
            stream.write(root / row["path"], row["path"])
    if fingerprints != {name: sha256(HERE / name) for name in fingerprints}:
        raise ContractError("repair sources changed during execution")
    result = {"model_id": model_id, "manifest_sha256": sha256(root / "manifest.json"),
              "archive": archive, "archive_bytes": archive_path.stat().st_size, "archive_sha256": sha256(archive_path),
              "repair_report_sha256": sha256(report_path), "device_executed": False}
    write_json(args.output / "report.json", result)
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("model", "dit", "sdk", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--expected-manifest-sha256", required=True)
    parser.add_argument("--wsl-distribution")
    args = parser.parse_args()
    print(json.dumps(repair(args)), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
