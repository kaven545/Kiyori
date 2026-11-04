"""真实采样输入与 28 层输出的独立 C++ DiT 外层对照；不连接 Android。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import struct

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, host_elf_dependencies, sha256
from model_recipe import add_recipe_arguments, load_recipe
from block_reference import AnimaBlockReference, load_block, load_tensors
from dit_reference import OUTER_NAMES, forward_dit, prepare_dit_inputs
from export_calibrated_dit import write_outer_weights
from native_host_verification import metrics, read_output
from neuron_graph import write_tensor_storage
from sampling_reference import load_sampling_trajectory


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--trajectory", type=Path, required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--steps", type=int, nargs="+", default=[0, 7])
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or args.output.exists():
        raise ContractError("requires pinned torch and new output directory")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    torch.set_num_threads(8)
    trajectory_report, trajectory = load_sampling_trajectory(args.trajectory, lock)
    if sources != trajectory_report["sources"] or not args.steps or len(set(args.steps)) != len(args.steps) or any(
            index < 0 or index >= trajectory_report["steps"] for index in args.steps):
        raise ContractError("native verification source or step mismatch")
    torch.set_num_threads(trajectory_report["threads"])
    torch.use_deterministic_algorithms(True)
    args.output.mkdir(parents=True)
    tracked = ("dit_host_kernels.h", "dit_host_kernels.cpp", "host_kernels.h", "host_kernels.cpp",
               "dit_host_math.cpp", "native_dit_verification.py", "dit_reference.py", "block_reference.py",
               "model_recipe.py", "turbo_source.py", "anima_toolchain.py", "sampling_reference.py",
               "native_host_verification.py", "neuron_graph.py", "export_calibrated_dit.py", "source_lock.json")
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    binary, build = compiler.build("dit_host_math.cpp", extra_sources=("dit_host_kernels.cpp", "host_kernels.cpp"), link_neuron=False)
    dependencies = host_elf_dependencies((args.output / "dit_host_math").read_bytes())
    if any("neuron" in name.lower() for name in dependencies):
        raise ContractError("DiT outer CPU math must not link Neuron")
    commands, results = [], []
    with torch.inference_mode():
        weights = load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES))
        outer = write_outer_weights(weights, args.output / "outer-weights.bin")
        def module(index):
            return AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, index)).eval()
        for step in args.steps:
            latent, context = trajectory["step_latents"][step], trajectory["context"]
            sigma = float(trajectory["sigmas"][step])
            captured = {}
            def observe(name, value):
                if name == "block_27":
                    captured[name] = value
            expected_prediction = forward_dit(weights, module, latent, sigma, context, observe)
            torch.testing.assert_close(expected_prediction, trajectory["predictions"][step], atol=0, rtol=0)
            image, embedding, _, shared, cosine, sine = prepare_dit_inputs(weights, latent, sigma, context)
            source, output = args.output / f"step-{step}-input.bin", args.output / f"step-{step}-output.bin"
            with source.open("xb") as stream:
                stream.write(b"ANIMAD01" + struct.pack("<2If", *latent.shape[-2:], sigma))
                write_tensor_storage(stream, latent)
                write_tensor_storage(stream, captured["block_27"])
            commands.append(compiler.execute(binary, [compiler.path(args.output / "outer-weights.bin"),
                                                      compiler.path(source), compiler.path(output)], f"step-{step}.log"))
            expected = (image, embedding, shared, cosine, sine, expected_prediction)
            flat = read_output(output, sum(value.numel() for value in expected))
            offset, stages = 0, {}
            for name, value in zip(("patch_embedding", "time_embedding", "shared_adaln", "rope_cosine", "rope_sine", "prediction"), expected):
                actual = flat[offset:offset + value.numel()].reshape(value.shape)
                offset += value.numel()
                stage = metrics(actual, value)
                limit = 1e-3 if name == "prediction" else 1e-4
                if stage["relative_rmse"] > limit:
                    raise ContractError(f"native DiT {name} exceeds relative RMSE limit {limit}: {stage}")
                stages[name] = {**stage, "relative_rmse_limit": limit}
            results.append({"step": step, "sigma": sigma, "replayed_prediction_exact": True,
                            "block_output_absmax": float(captured["block_27"].abs().max()), "stages": stages,
                            "input_sha256": sha256(source), "output_sha256": sha256(output)})
            print(json.dumps(results[-1]), flush=True)
    if fingerprints != {name: sha256(HERE / name) for name in tracked}:
        raise ContractError("native verification source changed during execution")
    report = {"schema_version": 1, "status": "native_dit_outer_host_verified", "sources": sources,
              "trajectory_report_sha256": sha256(args.trajectory / "report.json"), "source_sha256": fingerprints,
              "outer_weights": outer, "stages": results, "elf_dependencies": dependencies,
              "binary_sha256": sha256(args.output / "dit_host_math"), "commands": {"build": build, "execute": commands},
              "execution_host": "Linux x86_64", "device_executed": False,
              "verification_pending": ["Android native execution", "Neuron branch integration and device numerics"]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
