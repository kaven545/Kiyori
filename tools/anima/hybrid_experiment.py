"""固定 host-fp32 分区的宿主实验编排，复用单一源与 Neuron 编译器 owner。"""

from __future__ import annotations

import json

import torch

from anima_toolchain import HERE, NeuronHostCompiler, sha256
from hybrid_block import HybridBlockPlan
from native_host_verification import verify_native_host


def run_hybrid_experiment(args, lock: dict, sources: dict, module, inputs: tuple) -> int:
    with torch.inference_mode():
        original = module(*inputs)
        module.gelu_approximate = "tanh" if args.gelu_mode == "tanh" else "none"
        expected = module(*inputs) if args.gelu_mode == "tanh" else original
        plan = HybridBlockPlan(module, inputs)
        ranges, fixtures = {}, {}
        actual = plan.evaluate(inputs, ranges=ranges, boundary_fixtures=fixtures)
        torch.testing.assert_close(actual, expected, atol=1e-4, rtol=1e-4)
        quantization = None
        if args.linear_precision == "w8a16-synthetic":
            layers = plan.quantize(ranges)
            statistics = {}
            simulated = plan.evaluate(inputs, statistics=statistics, boundary_fixtures=fixtures)
            quantization = {"calibration": "single synthetic fixture; not real prompts", "headroom": 1.1,
                            "linear_layers": layers, "activation_statistics": statistics,
                            "simulated_relative_rmse_to_selected_gelu": relative_rmse(simulated, expected),
                            "simulated_relative_rmse_to_original_erf": relative_rmse(simulated, original),
                            "integer_accumulation_bit_exact": False}
        else:
            simulated = actual
    args.output.mkdir(parents=True)
    host_weights = args.output / "host-weights.bin"
    host_records = plan.write_host_weights(host_weights)
    torch.save({"inputs": inputs, "original_erf_output": original, "selected_float_output": expected,
                "simulated_hybrid_output": simulated, "branches": fixtures}, args.output / "reference.pt")
    branches = {}
    for name, graph in plan.graphs.items():
        directory = args.output / name
        directory.mkdir()
        graph.write(directory)
        branches[name] = {"directory": name, "operation_count": len(graph.operations),
                          "graph_sha256": sha256(directory / "graph.bin"), "constants_sha256": sha256(directory / "constants.bin")}
    report = {"schema_version": 1, "status": "host_verified", "compile_requested": not args.prepare_only,
              "partition": "host-fp32", "sources": sources, "target": lock["target"],
              "sdk_archive_sha256": lock["sdk"]["sha256"], "block": args.block, "grid": args.grid,
              "context_tokens": args.context_tokens, "seed": args.seed, "torch_version": torch.__version__,
              "gelu_mode": args.gelu_mode, "linear_precision": args.linear_precision,
              "fp16_relaxation_requested_for_branches": args.allow_fp16_relaxation,
              "host_partition_relative_rmse": relative_rmse(actual, expected),
              "host_partition_max_absolute_error": float((actual - expected).abs().max()),
              "gelu_approximation_relative_rmse": relative_rmse(expected, original),
              "quantization": quantization, "boundary": plan.boundary_report(), "branches": branches,
              "host_weights": {"file": host_weights.name, "size": host_weights.stat().st_size,
                               "sha256": sha256(host_weights), "tensors": host_records},
              "tool_source_sha256": {name: sha256(HERE / name) for name in
                                     ("compile_block.py", "hybrid_block.py", "hybrid_experiment.py", "neuron_graph.py",
                                      "block_reference.py", "anima_toolchain.py", "compile_graph.cpp", "source_lock.json",
                                      "native_host_verification.py", "host_kernels.h", "host_kernels.cpp", "host_math.cpp", "host_kernels_test.cpp")},
              "device_executed": False, "activation_calibrated_for_generation": False,
              "verification_pending": ["native_FP32_host_kernels", "device_restore_and_branch_numerics",
                                       "buffer_transfer_and_call_overhead", "real_prompt_calibration", "complete_generation"]}
    write_report(args.output / "lowering-report.json", report)
    if args.verify_native_host:
        report["native_host"] = verify_native_host(args, lock, plan, inputs)
        report["verification_pending"][0] = "Android_FP32_host_kernel_execution"
    if not args.prepare_only:
        # 顺序编译；任何分支失败都不产生父级成功报告，也不改用另一个执行方案。
        for name, graph in plan.graphs.items():
            compiler = NeuronHostCompiler(args.sdk, args.output / name, args.wsl_distribution, lock)
            branches[name].update(compiler.compile_graph(len(graph.operations), args.allow_fp16_relaxation))
        report["status"] = "compiled"
    write_report(args.output / "report.json", report)
    print(json.dumps({"output": str(args.output), "partition": "host-fp32", "host_relative_rmse": report["host_partition_relative_rmse"],
                      "branch_operations": {name: branch["operation_count"] for name, branch in branches.items()},
                      "device_executed": False}, indent=2))
    return 0


def relative_rmse(actual: torch.Tensor, expected: torch.Tensor) -> float:
    signal = expected.square().sum()
    error = (actual - expected).square().sum()
    return float((error / signal).sqrt()) if signal > 0 else (0.0 if error == 0 else float("inf"))


def write_report(path, report: dict) -> None:
    path.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
