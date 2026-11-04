"""用已核验的 FP32 真实采样轨迹校准 28 层分支；只输出宿主实验尺度。"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
from pathlib import Path
import time

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import AnimaBlockReference, finite_stats, load_block, load_tensors
from dit_reference import OUTER_NAMES, finish_dit, prepare_dit_inputs
from hybrid_block import COMPONENTS, HybridBlockPlan
from sampling_reference import load_sampling_trajectory
from model_recipe import add_recipe_arguments, load_recipe
from split_attention import PROFILE as SPLIT_PROFILE, SplitAttentionBlockPlan


CONTRACT_FILES = ("block_reference.py", "dit_reference.py", "hybrid_block.py", "neuron_graph.py",
                  "model_recipe.py", "turbo_source.py")


LEGACY_PROFILE = "fp32_host_modulation_v1"
PARTITIONS = (LEGACY_PROFILE, SPLIT_PROFILE)


def plan_class(profile: str):
    if profile not in PARTITIONS:
        raise ContractError("unknown explicit partition profile")
    return SplitAttentionBlockPlan if profile == SPLIT_PROFILE else HybridBlockPlan


def contract_hashes(profile: str = LEGACY_PROFILE) -> dict:
    plan_class(profile)
    names = CONTRACT_FILES + (("split_attention.py", "attention_host_kernels.h", "attention_host_kernels.cpp",
                               "calibrate_dit.py") if profile == SPLIT_PROFILE else ())
    return {name: sha256(HERE / name) for name in names}


def graph_signature(plan: HybridBlockPlan) -> str:
    structure = {name: {"operands": graph.operands, "operations": graph.operations,
                        "inputs": graph.inputs, "outputs": graph.outputs}
                 for name, graph in plan.graphs.items()}
    return hashlib.sha256(json.dumps(structure, sort_keys=True, allow_nan=False).encode()).hexdigest()


def error_metrics(actual: torch.Tensor, expected: torch.Tensor) -> dict:
    finite_stats(actual)
    finite_stats(expected)
    if actual.shape != expected.shape:
        raise ContractError("comparison shapes differ")
    difference = actual.double() - expected.double()
    rms = float(difference.square().mean().sqrt())
    return {"relative_rmse": rms / max(float(expected.double().square().mean().sqrt()), 1e-30),
            "max_absolute_error": float(difference.abs().max())}


def merge_ranges(accumulated: dict, observed: dict, branches: tuple = COMPONENTS) -> None:
    if set(observed) != set(branches):
        raise ContractError("calibration requires every declared branch range")
    for name, values in observed.items():
        target = accumulated.setdefault(name, {})
        if target and set(target) != set(values):
            raise ContractError("calibration operand coverage changed")
        for index, value in values.items():
            if type(index) is not int or index < 0 or not math.isfinite(value) or value < 0:
                raise ContractError("invalid calibration operand range")
            target[index] = max(target.get(index, 0.), value)


def restore_ranges(record: dict, plan: HybridBlockPlan) -> dict:
    if record.get("graph_signature") != graph_signature(plan) or set(record.get("ranges", {})) != set(plan.graphs):
        raise ContractError("frozen calibration graph signature or branch mismatch")
    result = {}
    for name, values in record["ranges"].items():
        if not isinstance(values, dict) or not values:
            raise ContractError("missing frozen branch ranges")
        ranges = {}
        for key, value in values.items():
            if (not isinstance(key, str) or not key.isdecimal() or str(int(key)) != key or
                    type(value) not in (int, float) or not math.isfinite(value) or value < 0 or
                    not 0 <= int(key) < len(plan.graphs[name].operands)):
                raise ContractError("invalid frozen operand range")
            ranges[int(key)] = value
        result[name] = ranges
    return result


def validate_calibration(report: dict, sources: dict, latent_shape: list[int], profile: str = LEGACY_PROFILE) -> None:
    headroom = report.get("headroom")
    if (report.get("status") != "host_calibration_frozen" or report.get("sources") != sources or
            report.get("contract_sha256") != contract_hashes(profile) or report.get("latent_shape") != latent_shape or
            report.get("partition_profile", LEGACY_PROFILE) != profile or
            report.get("gelu") != "tanh" or report.get("precision") != "w8a16_host_simulation" or
            type(headroom) not in (int, float) or not math.isfinite(headroom) or not 1 <= headroom <= 4 or
            set(report.get("blocks", {})) != {str(index) for index in range(28)} or
            report.get("baseline_replay_passed") is not True):
        raise ContractError("frozen calibration source, algorithm, shape or completion contract mismatch")


def write_json(path: Path, value: dict | list) -> None:
    path.write_text(json.dumps(value, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")


def calibration_shape(trajectories: list[tuple[dict, dict]], sources: dict, threads: int) -> list[int]:
    if not trajectories:
        raise ContractError("calibration requires reference trajectories")
    shape = list(trajectories[0][1]["noise"].shape)
    if any(list(fixture["noise"].shape) != shape or report["sources"] != sources
           for report, fixture in trajectories):
        raise ContractError("all calibration trajectories must match source identity and latent shape")
    # 实测 4/8 线程归约差异会在 28 层累积后超出既定回放容差；必须在昂贵校准前
    # 固定同一宿主配置，而不是完成后放宽断言或把未通过的范围标记成冻结。
    if any(report["threads"] != threads for report, _ in trajectories):
        raise ContractError("calibration CPU threads must equal every reference trajectory")
    return shape


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--partition", choices=PARTITIONS, default=LEGACY_PROFILE)
    parser.add_argument("--trajectory", type=Path, action="append", required=True)
    parser.add_argument("--headroom", type=float, default=1.1)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if (torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 64 or args.output.exists() or
            not 1 <= len(args.trajectory) <= 8 or len(set(p.resolve() for p in args.trajectory)) != len(args.trajectory) or
            not math.isfinite(args.headroom) or not 1 <= args.headroom <= 4):
        raise ContractError("requires pinned torch, new output, 1..8 unique trajectories and headroom in [1,4]")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    torch.set_num_threads(args.threads)
    trajectories = [load_sampling_trajectory(path, lock) for path in args.trajectory]
    shape = calibration_shape(trajectories, sources, args.threads)
    torch.use_deterministic_algorithms(True)
    initial_contract = contract_hashes(args.partition)
    args.output.mkdir(parents=True)
    blocks, states, expected_predictions = {}, [], []
    started = time.perf_counter()
    with torch.inference_mode():
        weights = load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES))
        for _, fixture in trajectories:
            for index, latent in enumerate(fixture["step_latents"]):
                states.append(prepare_dit_inputs(weights, latent, float(fixture["sigmas"][index]), fixture["context"]))
                expected_predictions.append(fixture["predictions"][index])
        for index in range(28):
            block_started = time.perf_counter()
            module = AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, index)).eval()
            # 显式选用 NPU 可表示的 tanh GELU；基线状态仍由原始 ERF 模型推进。
            module.gelu_approximate = "tanh"
            plan = plan_class(args.partition)(module, states[0])
            module.gelu_approximate = "none"
            ranges, next_states, float_errors = {}, [], []
            for inputs in states:
                expected = module(*inputs)
                observed = {}
                selected = plan.evaluate(inputs, ranges=observed)
                merge_ranges(ranges, observed, tuple(plan.graphs))
                float_errors.append(error_metrics(selected, expected))
                next_states.append((expected,) + inputs[1:])
            signature = graph_signature(plan)
            layers = plan.quantize(ranges, args.headroom)
            quantized_errors, clipping = [], []
            for inputs, expected in zip(states, next_states):
                statistics = {}
                actual = plan.evaluate(inputs, statistics=statistics)
                quantized_errors.append(error_metrics(actual, expected[0]))
                clipping.append(statistics)
            blocks[str(index)] = {"graph_signature": signature, "ranges": ranges,
                "linear_quantization": layers, "tanh_vs_erf_local": float_errors,
                "quantized_vs_erf_local": quantized_errors, "calibration_clipping": clipping,
                "host_seconds": time.perf_counter() - block_started}
            states = next_states
            write_json(args.output / "progress.json", blocks)
            print(json.dumps({"block_completed": index + 1, "samples": len(states),
                "worst_local_relative_rmse": max(e["relative_rmse"] for e in quantized_errors),
                "host_seconds": blocks[str(index)]["host_seconds"]}), flush=True)
            del plan, module
        comparisons = []
        for inputs, expected in zip(states, expected_predictions):
            actual = finish_dit(weights, inputs[0], inputs[1], inputs[3], shape[-2] // 2, shape[-1] // 2)
            torch.testing.assert_close(actual, expected, atol=1e-6, rtol=1e-6)
            comparisons.append(error_metrics(actual, expected))
    if initial_contract != contract_hashes(args.partition):
        raise ContractError("partition contract changed during calibration; no frozen report")
    report = {"schema_version": 1, "status": "host_calibration_frozen", "sources": sources,
        "partition_profile": args.partition,
        "contract_sha256": initial_contract, "tool_sha256": sha256(Path(__file__)),
        "threads": args.threads, "torch_version": torch.__version__, "headroom": args.headroom,
        "gelu": "tanh", "precision": "w8a16_host_simulation", "latent_shape": shape,
        "samples": len(states), "trajectories": [{"report_sha256": sha256(path / "report.json"),
            "fixture_sha256": sha256(path / "trajectory.pt"), "seed": item[0]["seed"],
            "context_origin": item[0]["context_origin"]} for path, item in zip(args.trajectory, trajectories)],
        "blocks": blocks, "baseline_replay_passed": True, "baseline_replay": comparisons,
        "host_seconds": time.perf_counter() - started, "device_executed": False,
        "limits": ["Ranges come only from the listed FP32 trajectories, not from quantized free sampling.",
            "Local block errors use FP32 baseline inputs; they do not measure accumulated full-model error.",
            "Float arithmetic with quantize/dequantize is not bit-exact Neuron execution.",
            "This is a calibration experiment, not a downloadable compiled model or quality acceptance."]}
    validate_calibration(report, sources, shape, args.partition)
    write_json(args.output / "report.json", report)
    print(json.dumps({"output": str(args.output), "host_seconds": report["host_seconds"]}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
