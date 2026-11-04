"""导出固定校准的完整 28 层 DiT 开发制品；不打包文本编码器/VAE 或操作手机。"""

from __future__ import annotations

import argparse
import copy
import json
import math
from pathlib import Path
import shutil
import time

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, sha256
from model_recipe import add_recipe_arguments, load_recipe
from block_reference import AnimaBlockReference, load_block, load_tensors
from calibrate_dit import (LEGACY_PROFILE, PARTITIONS, contract_hashes, plan_class,
                           restore_ranges, validate_calibration, write_json)
from dit_reference import OUTER_NAMES, image_rope
from neuron_graph import write_tensor_storage
from verify_calibrated_dit import check_artifact, check_native, read_json


def artifact(path: Path) -> dict:
    return {"file": path.name, "size": path.stat().st_size, "sha256": sha256(path)}


def fp16_range_audit(plan, ranges: dict) -> dict:
    """只审计实际观测浮点激活；不把有限范围宣称为编译器/留出输入的安全证明。"""
    maximum, risks = 0., []
    if set(ranges) != set(plan.graphs):
        raise ContractError("FP16 range audit requires every partition branch")
    for name, graph in plan.graphs.items():
        for index, value in ranges[name].items():
            if (type(index) is not int or not 0 <= index < len(graph.operands) or
                    type(value) not in (int, float) or not math.isfinite(value) or value < 0):
                raise ContractError("invalid FP16 audit range")
            operand = graph.operands[index]
            if operand["type"] != 3:
                continue
            maximum = max(maximum, value)
            if value > 65504:
                risks.append({"branch": name, "operand": operand["name"], "observed_absmax": value})
    return {"maximum_observed_float_activation_absmax": maximum, "observed_over_fp16": risks,
            "device_or_heldout_safety_proven": False}


class CompilationCache:
    """显式采用已完成的前缀层；逐项核对当前生成输入，任何不一致均失败。"""
    def __init__(self, root: Path, calibration: bytes, lock: bytes, compiler_sha256: str, fp16: bool):
        self.root, self.compiler_sha256, self.fp16 = root.resolve(), compiler_sha256, fp16
        if ((self.root / "calibration.json").read_bytes() != calibration or
                (self.root / "source-lock.json").read_bytes() != lock):
            raise ContractError("compiled cache calibration or source lock differs")
        progress = self.root / "progress.json"
        if not 0 < progress.stat().st_size <= 16 * 1024 ** 2:
            raise ContractError("compiled cache progress exceeds budget")
        self.progress_hash = sha256(progress)
        self.blocks = json.loads(progress.read_text(encoding="utf-8"))
        if not isinstance(self.blocks, list) or not 1 <= len(self.blocks) <= 28:
            raise ContractError("compiled cache needs a nonempty completed prefix")
        self.block_hashes = []
        for index, block in enumerate(self.blocks):
            if (block.get("index") != index or block.get("directory") != f"block-{index:02d}" or
                    read_json(self.root / block["directory"] / "report.json") != block):
                raise ContractError("compiled cache prefix or block report mismatch")
            self.block_hashes.append(sha256(self.root / block["directory"] / "report.json"))

    def verify_unchanged(self) -> None:
        if (sha256(self.root / "progress.json") != self.progress_hash or
                any(sha256(self.root / block["directory"] / "report.json") != expected
                    for block, expected in zip(self.blocks, self.block_hashes))):
            raise ContractError("compiled cache declarations changed during adoption")

    def validate_block(self, index: int, host: dict, boundary: dict, quantization: dict, precision: dict) -> None:
        block = self.blocks[index]
        if (block.get("host_weights") != host or block.get("boundary") != boundary or
                block.get("linear_quantization") != quantization or block.get("observed_fp16_range_audit") != precision or
                set(block.get("branches", {})) != set(boundary["branches"])):
            raise ContractError("compiled cache host, graph profile or quantization differs")
        check_artifact(self.root, self.root / block["directory"], block["host_weights"], "host-weights.bin", 64 * 1024 ** 2)

    def adopt(self, index: int, name: str, graph, destination: Path) -> dict:
        block = self.blocks[index]
        source = self.root / block["directory"] / name
        row = block["branches"][name]
        if (row.get("directory") != name or row.get("operation_count") != len(graph.operations) or
                row.get("inputs") != [graph.operands[i] for i in graph.inputs] or
                row.get("outputs") != [graph.operands[i] for i in graph.outputs]):
            raise ContractError("compiled cache graph boundaries differ")
        records = {item["file"]: item for item in row["artifacts"]}
        if len(row["artifacts"]) != 3 or set(records) != {"graph.bin", "constants.bin", "graph.json"}:
            raise ContractError("compiled cache source coverage differs")
        for file, limit in (("graph.bin", 2 * 1024 ** 2), ("constants.bin", 128 * 1024 ** 2), ("graph.json", 4 * 1024 ** 2)):
            check_artifact(self.root, source, records[file], file, limit)
            if artifact(destination / file) != records[file]:
                raise ContractError("regenerated graph/constants differ from cached compiler input")
        binary = source / "compile_graph"
        if (not binary.resolve().is_relative_to(self.root) or not binary.is_file() or
                not 0 < binary.stat().st_size <= 32 * 1024 ** 2 or
                sha256(binary) != self.compiler_sha256):
            raise ContractError("cached compiler binary differs from freshly rebuilt compiler")
        compilation = copy.deepcopy(row["compilation"])
        native = read_json(source / "native.json", 64 * 1024)
        dla = check_artifact(self.root, source, compilation["artifact"], "block.dla", 256 * 1024 ** 2)
        if native != compilation["native"]:
            raise ContractError("cached native report differs")
        check_native(native, len(graph.operations), self.fp16, dla.stat().st_size)
        shutil.copyfile(dla, destination / "block.dla")
        shutil.copyfile(source / "native.json", destination / "native.json")
        shutil.copyfile(binary, destination / "compile_graph")
        if (artifact(destination / "block.dla") != compilation["artifact"] or
                sha256(destination / "compile_graph") != self.compiler_sha256):
            raise ContractError("cached DLA copy differs")
        compilation["reused_from"] = {"bundle": str(self.root), "progress_sha256": self.progress_hash,
            "block_report_sha256": sha256(self.root / block["directory"] / "report.json"),
            "compiler_sha256": self.compiler_sha256}
        return compilation


def write_outer_weights(weights: dict[str, torch.Tensor], path: Path) -> dict:
    if set(weights) != set(OUTER_NAMES):
        raise ContractError("outer weights require exactly the seven locked DiT tensors")
    for name, tensor in weights.items():
        if (tensor.dtype != torch.float32 or tensor.device.type != "cpu" or
                not 0 < tensor.numel() <= 64 * 1024 * 1024 or not bool(torch.isfinite(tensor).all())):
            raise ContractError(f"outer weight must be bounded finite CPU FP32: {name}")
    records = []
    with path.open("xb") as stream:
        for name in OUTER_NAMES:
            tensor = weights[name]
            stream.write(bytes((-stream.tell()) % 8))
            offset = stream.tell()
            write_tensor_storage(stream, tensor)
            records.append({"name": name, "dtype": "FP32", "shape": list(tensor.shape),
                            "offset": offset, "bytes": stream.tell() - offset})
    return {**artifact(path), "tensors": records}


def shape_inputs(shape: list[int], dimension: int = 2048) -> tuple:
    if (len(shape) != 4 or shape[:2] != [1, 16] or
            any(type(size) is not int or size not in (16, 32, 64) for size in shape[-2:]) or dimension != 2048):
        raise ContractError("export requires the supported 2B latent shape and D=2048")
    height, width = shape[-2] // 2, shape[-1] // 2
    cosine, sine = image_rope(height, width)
    # 此处只描述外部边界的静态 shape，不执行这些零值，也不重新校准。
    return (torch.zeros(1, height * width, dimension), torch.zeros(1, 1, dimension),
            torch.zeros(1, 512, 1024), torch.zeros(1, 1, dimension * 3), cosine, sine)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--partition", choices=PARTITIONS, default=LEGACY_PROFILE)
    parser.add_argument("--calibration", type=Path, required=True)
    parser.add_argument("--sdk", type=Path)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--allow-fp16-relaxation", action="store_true")
    parser.add_argument("--prepare-only", action="store_true")
    parser.add_argument("--reuse-bundle", type=Path, help="Explicit completed-prefix cache; all sources and artifacts are revalidated")
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if (torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 64 or args.output.exists() or
            (not args.prepare_only and args.sdk is None) or (args.prepare_only and args.reuse_bundle is not None)):
        raise ContractError("requires pinned torch, 1..64 threads, new output, and explicit SDK for compilation")
    source_hashes = {name: sha256(HERE / name) for name in
        ("export_calibrated_dit.py", "calibrate_dit.py", "anima_toolchain.py", "compile_graph.cpp", "graph_shape_limits.h",
         "verify_calibrated_dit.py", "source_lock.json")}
    initial_contract = contract_hashes(args.partition)
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    calibration_path = args.calibration / "report.json"
    if not 0 < calibration_path.stat().st_size <= 16 * 1024 * 1024:
        raise ContractError("calibration report exceeds size limit")
    calibration_bytes = calibration_path.read_bytes()
    calibration = json.loads(calibration_bytes)
    shape = calibration.get("latent_shape", [])
    validate_calibration(calibration, sources, shape, args.partition)
    inputs = shape_inputs(shape)
    # 原始图/常量、DLA 和 FP32 host 权重并存；按开发制品预算检查，不以手机 RAM 代替磁盘。
    if shutil.disk_usage(args.output.parent.resolve()).free < 8 * 1024 ** 3:
        raise ContractError("full DiT development export requires at least 8 GiB free disk")
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    args.output.mkdir(parents=True)
    (args.output / "calibration.json").write_bytes(calibration_bytes)
    (args.output / "source-lock.json").write_bytes((HERE / "source_lock.json").read_bytes())
    cache = None
    if args.reuse_bundle is not None:
        proof = args.output / "cache-compiler-proof"
        proof.mkdir()
        compiler = NeuronHostCompiler(args.sdk, proof, args.wsl_distribution, lock)
        compiler.build("compile_graph.cpp")
        cache = CompilationCache(args.reuse_bundle, calibration_bytes, (HERE / "source_lock.json").read_bytes(),
                                 sha256(proof / "compile_graph"), args.allow_fp16_relaxation)
    started, blocks = time.perf_counter(), []
    with torch.inference_mode():
        outer = write_outer_weights(load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES)),
                                    args.output / "outer-weights.bin")
        for index in range(28):
            block_started = time.perf_counter()
            module = AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, index),
                                         gelu_approximate="tanh").eval()
            plan = plan_class(args.partition)(module, inputs)
            ranges = restore_ranges(calibration["blocks"][str(index)], plan)
            precision_audit = fp16_range_audit(plan, ranges)
            if (args.partition != LEGACY_PROFILE and args.allow_fp16_relaxation
                    and precision_audit["observed_over_fp16"]):
                raise ContractError("host-QK partition still has observed FP16 overflow ranges; refusing success")
            quantization = plan.quantize(ranges, calibration["headroom"])
            directory = args.output / f"block-{index:02d}"
            directory.mkdir()
            host = directory / "host-weights.bin"
            tensors = plan.write_host_weights(host)
            host_record = {**artifact(host), "tensors": tensors}
            reuse = cache is not None and index < len(cache.blocks)
            if reuse:
                cache.validate_block(index, host_record, plan.boundary_report(), quantization, precision_audit)
            branches = {}
            for name, graph in plan.graphs.items():
                branch = directory / name
                branch.mkdir()
                graph.write(branch)
                row = {"directory": name, "operation_count": len(graph.operations),
                    "inputs": [graph.operands[i] for i in graph.inputs],
                    "outputs": [graph.operands[i] for i in graph.outputs],
                    "artifacts": [artifact(branch / name) for name in ("graph.bin", "constants.bin", "graph.json")]}
                if reuse:
                    row["compilation"] = cache.adopt(index, name, graph, branch)
                elif not args.prepare_only:
                    compiler = NeuronHostCompiler(args.sdk, branch, args.wsl_distribution, lock)
                    row["compilation"] = compiler.compile_graph(len(graph.operations), args.allow_fp16_relaxation)
                branches[name] = row
                print(json.dumps({"block": index, "branch_completed": name,
                    "compiled": not args.prepare_only, "reused_compilation": reuse}), flush=True)
            record = {"index": index, "directory": directory.name,
                "host_weights": host_record, "branches": branches,
                "boundary": plan.boundary_report(), "linear_quantization": quantization,
                "observed_fp16_range_audit": precision_audit,
                "host_seconds": time.perf_counter() - block_started}
            write_json(directory / "report.json", record)
            blocks.append(record)
            write_json(args.output / "progress.json", blocks)
            del plan, module
    if (initial_contract != contract_hashes(args.partition) or
            any(sha256(HERE / name) != value for name, value in source_hashes.items()) or
            calibration_bytes != calibration_path.read_bytes()):
        raise ContractError("source or calibration changed during export; no final success manifest")
    if cache is not None:
        cache.verify_unchanged()
    count = sum(len(block["branches"]) for block in blocks)
    expected_branches = 84 if args.partition == LEGACY_PROFILE else 140
    if len(blocks) != 28 or count != expected_branches:
        raise ContractError("full DiT export must contain 28 blocks and every declared partition branch")
    report = {"schema_version": 1,
        "status": "calibrated_dit_graphs_prepared" if args.prepare_only else "calibrated_dit_aot_compiled",
        "purpose": "dit_only_development_bundle", "sources": sources, "target": lock["target"],
        "partition_profile": args.partition,
        "graph_shape_limit_elements": 64 * 1024 * 1024,
        "cache_validation_version": 1,
        "sdk_archive_sha256": lock["sdk"]["sha256"], "contract_sha256": initial_contract,
        "tool_source_sha256": source_hashes, "calibration": artifact(args.output / "calibration.json"),
        "source_lock": artifact(args.output / "source-lock.json"), "latent_shape": shape,
        "context_shape": [1, 512, 1024], "blocks": blocks, "branch_count": count,
        "outer_weights": outer, "gelu": "tanh", "headroom": calibration["headroom"],
        "host_precision": "FP32", "linear_precision": "W8A16_per_output_channel",
        "fp16_relaxation_requested_for_branches": args.allow_fp16_relaxation,
        "compilation_cache": None if cache is None else {"source": str(cache.root),
            "source_progress_sha256": cache.progress_hash, "blocks_reused": len(cache.blocks),
            "branches_reused": sum(len(block["branches"]) for block in cache.blocks),
            "compiler_sha256": cache.compiler_sha256},
        "torch_version": torch.__version__, "threads": args.threads,
        "host_seconds": time.perf_counter() - started, "device_executed": False,
        "verification_pending": ["held-out quality and sensitive-layer precision selection",
            "Neuron 8.2.26 device restore and execution", "native complete DiT outer operations",
            "Android text encoder, adapter, sampler, VAE and lifecycle", "installable complete model package"],
        "limits": ["Static shape placeholders were not executed or used for calibration.",
            "Every DLA is compiled only when all support queries pass; no backend fallback.",
            "This is the exact frozen W8A16 experiment, not a quality-approved or complete generation package."]}
    write_json(args.output / "report.json", report)
    print(json.dumps({"output": str(args.output), "status": report["status"],
                      "branches": count, "host_seconds": report["host_seconds"]}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
