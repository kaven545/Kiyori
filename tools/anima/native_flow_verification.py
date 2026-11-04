"""独立 C++ 调度/Euler/latent 转换的真实轨迹重放，不执行模型或手机。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import struct

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, host_elf_dependencies, sha256
from native_host_verification import metrics, read_output
from neuron_graph import write_tensor_storage
from sampling_reference import euler_flow_step, load_sampling_trajectory, model_to_vae_latent, simple_flow_sigmas


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--trajectory", type=Path, action="append", required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or args.output.exists() or not 1 <= len(args.trajectory) <= 8:
        raise ContractError("requires pinned torch, 1..8 trajectories and new output directory")
    torch.set_num_threads(8)
    torch.use_deterministic_algorithms(True)
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    origins = [load_sampling_trajectory(path, lock) for path in args.trajectory]
    args.output.mkdir(parents=True)
    tracked = ("flow_host_kernels.h", "flow_host_kernels.cpp", "flow_host_math.cpp", "flow_host_kernels_test.cpp",
               "native_flow_verification.py", "sampling_reference.py", "model_recipe.py", "turbo_source.py",
               "anima_toolchain.py", "native_host_verification.py", "neuron_graph.py", "source_lock.json")
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    binary, build = compiler.build("flow_host_math.cpp", extra_sources=("flow_host_kernels.cpp",), link_neuron=False)
    dependencies = host_elf_dependencies((args.output / "flow_host_math").read_bytes())
    if any("neuron" in name.lower() for name in dependencies):
        raise ContractError("Flow host math must not link Neuron")
    api = args.output / "api"
    api.mkdir()
    api_compiler = NeuronHostCompiler(args.sdk, api, args.wsl_distribution, lock)
    api_binary, api_build = api_compiler.build("flow_host_kernels_test.cpp", extra_sources=("flow_host_kernels.cpp",), link_neuron=False)
    api_command = api_compiler.execute(api_binary, [api_compiler.path(api / "report.json")])
    api_report = json.loads((api / "report.json").read_text())
    if api_report != {"valid_cases": 3, "invalid_calls_rejected": 14}:
        raise ContractError("Flow API tests did not complete every case")
    commands, records = [], []
    def execute(label, noise, velocities, sigmas, states, vae):
        source, destination = args.output / f"{label}-input.bin", args.output / f"{label}-output.bin"
        with source.open("xb") as stream:
            stream.write(b"ANIMAF01" + struct.pack("<3I", len(velocities), *noise.shape[-2:]))
            for value in (noise, *velocities):
                write_tensor_storage(stream, value)
        commands.append(compiler.execute(binary, [compiler.path(source), compiler.path(destination)], f"{label}.log"))
        expected = (sigmas, *states, vae)
        flat = read_output(destination, sum(value.numel() for value in expected))
        offset, comparisons = 0, []
        for value in expected:
            actual = flat[offset:offset + value.numel()].reshape(value.shape)
            offset += value.numel()
            torch.testing.assert_close(actual, value, atol=0, rtol=0)
            comparisons.append(metrics(actual, value))
        records.append({"label": label, "steps": len(velocities), "sigmas_exact": True,
                        "all_states_and_vae_exact": True, "comparisons": comparisons,
                        "input_sha256": sha256(source), "output_sha256": sha256(destination)})
        return source
    with torch.inference_mode():
        for index, (report, fixture) in enumerate(origins):
            states = fixture["step_latents"][1:] + [fixture["model_latent"]]
            execute(f"trajectory-{index}", fixture["noise"], fixture["predictions"], fixture["sigmas"], states, fixture["vae_latent"])
            records[-1].update(sources=report["sources"], trajectory_report_sha256=sha256(args.trajectory[index] / "report.json"))
        # 另覆盖 12 步和非方形输入；固定速度避免把调度误差藏在模型误差中。
        noise = torch.arange(128, dtype=torch.float32).reshape(1, 16, 2, 4) / 128
        velocities, sigmas = [torch.full_like(noise, .2)] * 12, simple_flow_sigmas(12)
        states, latent = [], noise
        for velocity, sigma, next_sigma in zip(velocities, sigmas[:-1], sigmas[1:]):
            latent = euler_flow_step(latent, velocity, float(sigma), float(next_sigma))
            states.append(latent)
        source = execute("twelve-step", noise, velocities, sigmas, states, model_to_vae_latent(latent))
    # CLI 应在计算成功前拒绝损坏文件，不写出伪成功产物。
    valid = source.read_bytes()
    nonfinite = bytearray(valid)
    struct.pack_into("<f", nonfinite, 20, float("nan"))
    rejected = []
    for label, raw in (("magic", b"INVALID!" + valid[8:]), ("truncated", valid[:-4]),
                       ("trailing", valid + b"x"), ("nonfinite", nonfinite)):
        bad_source, bad_output = args.output / f"{label}.bin", args.output / f"{label}-output.bin"
        bad_source.write_bytes(raw)
        try:
            compiler.execute(binary, [compiler.path(bad_source), compiler.path(bad_output)], f"{label}.log")
        except ContractError:
            if bad_output.exists():
                raise ContractError("invalid Flow input published an output")
            rejected.append(label)
        else:
            raise ContractError("invalid Flow input accepted")
    if fingerprints != {name: sha256(HERE / name) for name in tracked}:
        raise ContractError("Flow verification source changed during execution")
    report = {"schema_version": 1, "status": "native_flow_host_verified", "source_sha256": fingerprints,
              "records": records, "elf_dependencies": dependencies, "binary_sha256": sha256(args.output / "flow_host_math"),
              "api_tests": api_report, "invalid_files_rejected": rejected,
              "commands": {"build": build, "execute": commands, "api_build": api_build, "api_execute": api_command},
              "execution_host": "Linux x86_64", "device_executed": False,
              "limits": ["Recorded model velocities supplied by Python; no native DiT or NPU execution.",
                         "Input noise supplied by the caller; no native seed/RNG implementation."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "trajectories": len(origins), "all_states_exact": True}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
