"""只读审计完整 DiT 开发制品的一致性；不代替设备执行或 Android 模型安装校验。"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import re
import struct

from anima_toolchain import ContractError, HERE, sha256
from model_recipe import validate_sampling_sources


OUTER_SHAPES = {
    "net.x_embedder.proj.1.weight": [2048, 68],
    "net.t_embedder.1.linear_1.weight": [2048, 2048],
    "net.t_embedder.1.linear_2.weight": [6144, 2048],
    "net.t_embedding_norm.weight": [2048],
    "net.final_layer.adaln_modulation.1.weight": [256, 2048],
    "net.final_layer.adaln_modulation.2.weight": [4096, 256],
    "net.final_layer.linear.weight": [64, 2048],
}
COMPONENTS = ("self_attn", "cross_attn", "mlp")
LEGACY_PROFILE = "fp32_host_modulation_v1"
SPLIT_PROFILE = "fp32_host_qk_v1"
SPLIT_BRANCHES = ("self_attn.pre", "self_attn.post", "cross_attn.pre", "cross_attn.post", "mlp")


def read_json(path: Path, maximum: int = 16 * 1024 * 1024) -> dict:
    if not 0 < path.stat().st_size <= maximum:
        raise ContractError(f"JSON size exceeds audit limit: {path}")
    value = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(value, dict):
        raise ContractError(f"expected JSON object: {path}")
    return value


def check_artifact(root: Path, directory: Path, row: dict, expected_name: str, maximum: int) -> Path:
    path = directory / expected_name
    if (row.get("file") != expected_name or not path.resolve().is_relative_to(root.resolve()) or
            not path.is_file() or type(row.get("size")) is not int or not 0 < row["size"] <= maximum or
            path.stat().st_size != row["size"] or not isinstance(row.get("sha256"), str) or
            re.fullmatch(r"[0-9a-f]{64}", row["sha256"]) is None or sha256(path) != row["sha256"]):
        raise ContractError(f"artifact identity, size or hash mismatch: {path}")
    return path


def check_raw_layout(row: dict, expected: dict[str, list[int]]) -> None:
    tensors = row.get("tensors", [])
    if not isinstance(tensors, list) or len(tensors) != len(expected):
        raise ContractError("raw weight tensor count mismatch")
    end, names = 0, set()
    for tensor in tensors:
        name = tensor.get("name")
        offset, length = tensor.get("offset"), tensor.get("bytes")
        shape = tensor.get("shape")
        if (not isinstance(name, str) or name in names or name not in expected or shape != expected[name] or
                any(type(size) is not int or size <= 0 for size in shape) or tensor.get("dtype") != "FP32" or
                type(offset) is not int or offset != (end + 7) // 8 * 8 or
                type(length) is not int or length != math.prod(shape) * 4):
            raise ContractError("raw weight names, shapes, dtype, alignment or extent mismatch")
        names.add(name)
        end = offset + length
    if names != set(expected) or end != row.get("size"):
        raise ContractError("raw weight coverage or final file extent mismatch")


def check_native(native: dict, operation_count: int, fp16: bool, dla_bytes: int) -> None:
    if (native.get("status") != "compiled" or native.get("all_operations_supported") is not True or
            native.get("operation_count") != operation_count or native.get("fp16_relaxation") is not fp16 or
            not re.fullmatch(r"8\.[0-9]+\.[0-9]+", str(native.get("neuron_version", ""))) or
            native.get("dla_bytes") != dla_bytes):
        raise ContractError("compiled Neuron 8 result mismatch")


def check_branch_quantization(graph: dict, ranges: dict, rows: list[dict], headroom: float) -> None:
    operations = {op["name"]: op for op in graph["operations"]}
    linears = {name: op for name, op in operations.items() if op["code"] == 9}
    declarations = {row["name"]: row for row in rows}
    if len(rows) != len(declarations) or set(declarations) != set(linears):
        raise ContractError("FC quantization declaration coverage mismatch")
    operands = graph["operands"]
    as_float32 = lambda value: struct.unpack("<f", struct.pack("<f", value))[0]
    for name, operation in linears.items():
        before, after = operations[name + ".quantize"], operations[name + ".dequantize"]
        if (before["code"] != 72 or after["code"] != 6 or before["outputs"] != [operation["inputs"][0]] or
                after["inputs"] != operation["outputs"]):
            raise ContractError("FC Q/DQ connectivity mismatch")
        for original, quantized, field in ((before["inputs"][0], before["outputs"][0], "input_scale"),
                                           (after["outputs"][0], after["inputs"][0], "output_scale")):
            value = ranges.get(str(original))
            if type(value) not in (int, float) or not math.isfinite(value) or value < 0:
                raise ContractError("FC missing frozen activation range")
            expected = as_float32(max(value * headroom / 32767, 1e-12))
            operand = operands[quantized]
            if (operand["type"] != 7 or operand.get("scale") != expected or
                    declarations[name].get(field) != expected or operand["shape"] != operands[original]["shape"]):
                raise ContractError("FC INT16 scale differs from frozen calibration")
        weight, bias = [operands[i] for i in operation["inputs"][1:3]]
        if (weight["type"] != 11 or bias["type"] != 9014 or len(weight["shape"]) != 2 or
                bias["shape"] != [weight["shape"][0]] or weight.get("channel_dimension") != 0 or
                bias.get("channel_dimension") != 0 or len(weight.get("channel_scales", [])) != weight["shape"][0] or
                len(bias.get("channel_scales", [])) != weight["shape"][0]):
            raise ContractError("FC per-channel W8/bias contract mismatch")
        for weight_scale, bias_scale in zip(weight["channel_scales"], bias["channel_scales"]):
            if (not math.isfinite(weight_scale) or weight_scale <= 0 or
                    bias_scale != as_float32(weight_scale * declarations[name]["input_scale"])):
                raise ContractError("FC bias scale is not weight scale times frozen input scale")


def verify_bundle(root: Path) -> dict:
    report = read_json(root / "report.json")
    lock = read_json(HERE / "source_lock.json")
    headroom = report.get("headroom")
    profile = report.get("partition_profile", LEGACY_PROFILE)
    if profile not in (LEGACY_PROFILE, SPLIT_PROFILE):
        raise ContractError("unknown compiled partition profile")
    components = SPLIT_BRANCHES if profile == SPLIT_PROFILE else COMPONENTS
    cache = report.get("compilation_cache")
    reused_blocks = 0
    if cache is not None:
        if (not isinstance(cache, dict) or type(cache.get("blocks_reused")) is not int or
                not 1 <= cache["blocks_reused"] <= 28 or
                cache.get("branches_reused") != cache["blocks_reused"] * len(components) or
                not isinstance(cache.get("source"), str) or not cache["source"]):
            raise ContractError("compiled cache coverage contract mismatch")
        for key in ("source_progress_sha256", "compiler_sha256"):
            if not isinstance(cache.get(key), str) or re.fullmatch(r"[0-9a-f]{64}", cache[key]) is None:
                raise ContractError("compiled cache provenance digest missing")
        proof = root / "cache-compiler-proof/compile_graph"
        if (not proof.resolve().is_relative_to(root.resolve()) or not proof.is_file() or
                not 0 < proof.stat().st_size <= 32 * 1024 ** 2 or sha256(proof) != cache["compiler_sha256"]):
            raise ContractError("rebuilt cache compiler proof differs")
        reused_blocks = cache["blocks_reused"]
    if (report.get("status") != "calibrated_dit_aot_compiled" or report.get("schema_version") != 1 or
            report.get("purpose") != "dit_only_development_bundle" or report.get("target") != lock["target"] or
            report.get("sdk_archive_sha256") != lock["sdk"]["sha256"] or report.get("branch_count") != 28 * len(components) or
            report.get("gelu") != "tanh" or report.get("host_precision") != "FP32" or
            report.get("linear_precision") != "W8A16_per_output_channel" or
            type(headroom) not in (int, float) or not math.isfinite(headroom) or not 1 <= headroom <= 4 or
            type(report.get("fp16_relaxation_requested_for_branches")) is not bool):
        raise ContractError("full compiled DiT bundle contract mismatch")
    validate_sampling_sources(report.get("sources", {}), lock)
    required_sources = {
        "contract_sha256": {"block_reference.py", "dit_reference.py", "hybrid_block.py", "neuron_graph.py",
                            "model_recipe.py", "turbo_source.py"},
        "tool_source_sha256": {"export_calibrated_dit.py", "calibrate_dit.py", "anima_toolchain.py", "compile_graph.cpp", "source_lock.json"},
    }
    if profile == SPLIT_PROFILE:
        required_sources["contract_sha256"].update({"split_attention.py", "attention_host_kernels.h",
                                                  "attention_host_kernels.cpp", "calibrate_dit.py"})
    if "graph_shape_limit_elements" in report:
        if report["graph_shape_limit_elements"] != 64 * 1024 * 1024:
            raise ContractError("unexpected compiled graph element budget")
        required_sources["tool_source_sha256"].add("graph_shape_limits.h")
    if "cache_validation_version" in report:
        if report["cache_validation_version"] != 1:
            raise ContractError("unknown cache validation version")
        required_sources["tool_source_sha256"].add("verify_calibrated_dit.py")
    for table, required in required_sources.items():
        rows = report.get(table, {})
        if not isinstance(rows, dict) or set(rows) != required:
            raise ContractError("missing export source fingerprints")
        for name, expected in rows.items():
            if Path(name).name != name or sha256(HERE / name) != expected:
                raise ContractError("export source changed since compilation")
    calibration_path = check_artifact(root, root, report["calibration"], "calibration.json", 16 * 1024 ** 2)
    source_path = check_artifact(root, root, report["source_lock"], "source-lock.json", 1024 ** 2)
    calibration = read_json(calibration_path)
    if (read_json(source_path) != lock or calibration.get("status") != "host_calibration_frozen" or
            calibration.get("sources") != report["sources"] or
            calibration.get("contract_sha256") != report["contract_sha256"] or
            calibration.get("partition_profile", LEGACY_PROFILE) != profile or
            calibration.get("headroom") != report.get("headroom") or
            calibration.get("latent_shape") != report.get("latent_shape") or
            calibration.get("baseline_replay_passed") is not True):
        raise ContractError("bundle calibration binding mismatch")
    shape = report["latent_shape"]
    if (len(shape) != 4 or shape[:2] != [1, 16] or
            any(type(size) is not int or size not in (16, 32, 64) for size in shape[-2:]) or
            report.get("context_shape") != [1, 512, 1024]):
        raise ContractError("unsupported static DiT bundle shape")
    tokens = shape[-2] * shape[-1] // 4
    outer = report["outer_weights"]
    check_artifact(root, root, outer, "outer-weights.bin", 128 * 1024 ** 2)
    check_raw_layout(outer, OUTER_SHAPES)
    blocks = report.get("blocks", [])
    if not isinstance(blocks, list) or len(blocks) != 28:
        raise ContractError("bundle requires exactly 28 blocks")
    runtime_bytes, branch_count, operations = outer["size"], 0, 0
    for index, block in enumerate(blocks):
        if block.get("index") != index or block.get("directory") != f"block-{index:02d}" or set(block.get("branches", {})) != set(components):
            raise ContractError("block ordering, directory or branch coverage mismatch")
        directory = root / f"block-{index:02d}"
        if read_json(directory / "report.json") != block:
            raise ContractError("block report differs from parent manifest")
        host = block["host_weights"]
        check_artifact(root, directory, host, "host-weights.bin", 64 * 1024 ** 2)
        host_shapes = {f"adaln_modulation_{name}.{layer}.weight": ([256, 2048] if layer == 1 else [6144, 256])
                       for name in COMPONENTS for layer in (1, 2)}
        if profile == SPLIT_PROFILE:
            host_shapes.update({name + "." + letter + "_norm.weight": [128]
                                for name in COMPONENTS[:2] for letter in ("q", "k")})
        check_raw_layout(host, host_shapes)
        runtime_bytes += host["size"]
        for name, branch in block["branches"].items():
            if branch.get("directory") != name:
                raise ContractError("branch directory mismatch")
            branch_dir = directory / name
            assets = {row["file"]: row for row in branch["artifacts"]}
            if len(branch["artifacts"]) != 3 or set(assets) != {"graph.bin", "constants.bin", "graph.json"}:
                raise ContractError("branch source artifact coverage mismatch")
            for file, maximum in (("graph.bin", 2 * 1024 ** 2), ("graph.json", 4 * 1024 ** 2), ("constants.bin", 128 * 1024 ** 2)):
                check_artifact(root, branch_dir, assets[file], file, maximum)
            graph = read_json(branch_dir / "graph.json", 4 * 1024 ** 2)
            check_branch_quantization(graph, calibration["blocks"][str(index)]["ranges"][name],
                                      block["linear_quantization"][name], report["headroom"])
            count = len(graph["operations"])
            with (branch_dir / "graph.bin").open("rb") as stream:
                header = stream.read(24)
            if (header[:8] != b"ANIMANG2" or len(header) != 24 or
                    struct.unpack("<4I", header[8:]) != (len(graph["operands"]), count, len(graph["inputs"]), len(graph["outputs"])) or
                    count != branch.get("operation_count")):
                raise ContractError("binary/JSON graph header mismatch")
            for key in ("inputs", "outputs"):
                records = [{k: v for k, v in graph["operands"][i].items() if k not in ("offset", "bytes")} for i in graph[key]]
                if branch.get(key) != records or any(row["type"] != 3 for row in records):
                    raise ContractError("branch FP32 boundary metadata mismatch")
            expected_inputs = ([[1, tokens, 2048], [1, tokens, 1, 64], [1, tokens, 1, 64]] if name == "self_attn"
                               else [[1, tokens, 2048], [1, 512, 1024]] if name == "cross_attn" else [[1, tokens, 2048]])
            expected_output = [[1, tokens, 2048]]
            if profile == SPLIT_PROFILE and name != "mlp":
                keys = tokens if name.startswith("self_attn.") else 512
                if name.endswith(".pre"):
                    expected_inputs = [[1, tokens, 2048]] + ([[1, 512, 1024]] if keys == 512 and name.startswith("cross") else [])
                    expected_output = [[1, tokens + 2 * keys, 2048]]
                else:
                    expected_inputs = [[1, 16, tokens, 128], [1, 16, keys, 128], [1, keys, 16, 128]]
                if any(any(fragment in row["name"] for fragment in ("q_norm", "k_norm", "q_rope", "k_rope"))
                       for row in graph["operations"]):
                    raise ContractError("host-QK profile includes forbidden device normalization or RoPE")
            if ([row["shape"] for row in branch["inputs"]] != expected_inputs or
                    [row["shape"] for row in branch["outputs"]] != expected_output):
                raise ContractError("branch boundary shape mismatch")
            compilation = branch["compilation"]
            provenance = compilation.get("reused_from")
            if index < reused_blocks:
                if (not isinstance(provenance, dict) or provenance.get("bundle") != cache["source"] or
                        provenance.get("progress_sha256") != cache["source_progress_sha256"] or
                        provenance.get("compiler_sha256") != cache["compiler_sha256"] or
                        not isinstance(provenance.get("block_report_sha256"), str) or
                        re.fullmatch(r"[0-9a-f]{64}", provenance["block_report_sha256"]) is None):
                    raise ContractError("cached branch provenance differs from prefix declaration")
                program = branch_dir / "compile_graph"
                if (not program.resolve().is_relative_to(root.resolve()) or not program.is_file() or
                        not 0 < program.stat().st_size <= 32 * 1024 ** 2 or sha256(program) != cache["compiler_sha256"]):
                    raise ContractError("cached branch compiler differs from proof")
            elif provenance is not None:
                raise ContractError("unexpected reused compilation outside declared prefix")
            dla = check_artifact(root, branch_dir, compilation["artifact"], "block.dla", 256 * 1024 ** 2)
            native = read_json(branch_dir / "native.json", 64 * 1024)
            if native != compilation["native"]:
                raise ContractError("native report differs from manifest")
            check_native(native, count, report["fp16_relaxation_requested_for_branches"], dla.stat().st_size)
            runtime_bytes += dla.stat().st_size
            branch_count += 1
            operations += count
    return {"schema_version": 1, "status": "dit_development_bundle_verified",
        "audit_tool_sha256": sha256(Path(__file__)),
        "manifest_sha256": sha256(root / "report.json"), "blocks": len(blocks), "branches": branch_count,
        "partition_profile": profile,
        "reused_compilation_branches": reused_blocks * len(components),
        "compiled_operations": operations, "runtime_dit_asset_bytes": runtime_bytes, "device_executed": False,
        "limits": ["Audit proves declared file/layout/compilation-result consistency, not new compiler execution.",
            "Not an Android installer, device restore test, image-quality approval or complete generation package."]}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    if args.report.exists():
        raise ContractError("audit report already exists")
    report = verify_bundle(args.bundle)
    args.report.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
