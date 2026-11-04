"""Anima 完整 T=1 block 的基础算子降低、FP32 重放与 MT6991 AOT 实验。"""

from __future__ import annotations

import argparse
from collections import Counter
import json
from pathlib import Path
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, sha256
from model_recipe import add_recipe_arguments, load_recipe
from block_reference import AnimaBlockReference, fixture_inputs, load_block
from neuron_graph import lower_block, quantize_linear_layers
from hybrid_experiment import run_hybrid_experiment


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--block", type=int, choices=range(28), default=0)
    parser.add_argument("--grid", type=int, choices=(2, 4, 8, 16, 32), default=32)
    parser.add_argument("--context-tokens", type=int, choices=(16, 128, 512), default=512)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--gelu-mode", choices=("erf", "tanh"), default="erf",
                        help="Explicit experiment; TANH changes model math and is reported against the ERF reference")
    parser.add_argument("--linear-precision", choices=("float", "w8a16-synthetic"), default="float",
                        help="Synthetic activation ranges are compiler experiments, not a generation calibration")
    parser.add_argument("--allow-fp16-relaxation", action="store_true",
                        help="Explicit compiler experiment; FP32 residual preservation must be validated independently")
    parser.add_argument("--partition", choices=("monolithic", "host-fp32"), default="monolithic",
                        help="Fixed execution plan; host-fp32 keeps residual/norm/modulation/gates outside NPU graphs")
    parser.add_argument("--verify-native-host", action="store_true",
                        help="Compile portable FP32 C++ kernels and compare their host execution; requires --sdk")
    parser.add_argument("--sdk", type=Path)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--prepare-only", action="store_true", help="Explicitly stop after lowering and CPU verification")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError(f"requires pinned torch {REFERENCE_TORCH_VERSION}")
    if args.output.exists():
        raise ContractError("experiment output already exists")
    if not args.prepare_only and args.sdk is None:
        raise ContractError("AOT requires --sdk; prepare-only is an explicit separate action")
    if args.verify_native_host and (args.partition != "host-fp32" or args.sdk is None):
        raise ContractError("native host verification requires --partition host-fp32 and --sdk")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    torch.set_num_threads(8)
    torch.use_deterministic_algorithms(True)
    module = AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, args.block)).eval()
    inputs = fixture_inputs(args.grid, args.context_tokens, args.seed)
    if args.partition == "host-fp32":
        return run_hybrid_experiment(args, lock, sources, module, inputs)
    with torch.inference_mode():
        original = module(*inputs)
        # 近似必须由调用方显式选择；先保存原模型 ERF 参考，再独立核对选择后的数学图。
        module.gelu_approximate = "tanh" if args.gelu_mode == "tanh" else "none"
        expected = module(*inputs) if args.gelu_mode == "tanh" else original
        graph = lower_block(module, inputs)
        ranges = {}
        actual = graph.evaluate(inputs, ranges)
    torch.testing.assert_close(actual, expected, rtol=1e-4, atol=1e-4)
    relative_rmse = float(((actual - expected).square().sum() / expected.square().sum()).sqrt())
    quantization = None
    if args.linear_precision == "w8a16-synthetic":
        layers = quantize_linear_layers(graph, ranges)
        statistics = []
        with torch.inference_mode():
            simulated = graph.evaluate(inputs, quantization_stats=statistics)
        quantization = {"calibration": "single synthetic fixture; not real prompts", "headroom": 1.1,
                        "linear_layers": layers, "activation_statistics": statistics,
                        "simulated_relative_rmse_to_selected_gelu": float(((simulated - expected).square().sum() / expected.square().sum()).sqrt()),
                        "simulated_relative_rmse_to_original_erf": float(((simulated - original).square().sum() / original.square().sum()).sqrt()),
                        "integer_accumulation_bit_exact": False}
    args.output.mkdir(parents=True)
    graph.write(args.output)
    torch.save({"inputs": inputs, "original_erf_output": original, "output": expected}, args.output / "reference.pt")
    report = {"schema_version": 1, "sources": sources, "block": args.block, "grid": args.grid,
              "context_tokens": args.context_tokens, "seed": args.seed, "torch_version": torch.__version__,
              "operation_count": len(graph.operations), "operand_count": len(graph.operands),
              "opcode_counts": dict(Counter(op["code"] for op in graph.operations)),
              "host_lowering_relative_rmse": relative_rmse,
              "host_lowering_max_absolute_error": float((actual - expected).abs().max()),
              "gelu_mode": args.gelu_mode,
              "gelu_approximation_relative_rmse": float(((expected - original).square().sum() / original.square().sum()).sqrt()),
              "gelu_approximation_max_absolute_error": float((expected - original).abs().max()),
              "linear_precision": args.linear_precision, "quantization": quantization,
              "fp16_relaxation_requested": args.allow_fp16_relaxation,
              "tool_source_sha256": {name: sha256(HERE / name) for name in
                                     ("compile_block.py", "neuron_graph.py", "block_reference.py", "anima_toolchain.py", "compile_graph.cpp", "source_lock.json")},
              "graph_sha256": sha256(args.output / "graph.bin"),
              "constants_sha256": sha256(args.output / "constants.bin"),
              "activation_calibrated_for_generation": False, "device_executed": False,
              "verification_pending": ["W8A16_device_numerics", "real_prompt_activation_calibration", "device_restore_and_NPU_numerics", "complete_generation"]}
    (args.output / "lowering-report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    if not args.prepare_only:
        compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
        report.update({"target": lock["target"], "sdk_archive_sha256": lock["sdk"]["sha256"],
                       **compiler.compile_graph(len(graph.operations), args.allow_fp16_relaxation)})
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "operations": len(graph.operations),
                      "gelu_mode": args.gelu_mode, "linear_precision": args.linear_precision,
                      "host_relative_rmse": relative_rmse, "native": report.get("native")}, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (ContractError, OSError, ValueError, AssertionError) as error:
        print(json.dumps({"status": "failed", "error": str(error)}), file=sys.stderr)
        raise SystemExit(1)
