"""实际AMOD/RoPE与五画布的四图调度集成验证；显式合成预测，不执行NPU。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import struct
import subprocess
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, run_checked, sha256
from harem_1mp_contract import audit, SOURCE
from harem_containers import read_npug
from harem_host_reference import continuous_sigmas, expected, input_patches, quantize
from harem_modulation_contract import identity, source_rows, audit as modulation_audit
from sampling_reference import euler_flow_step


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--extra-assets", type=Path)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires pinned CPU Torch and new output directory")
    torch.set_num_threads(4)
    metadata = audit(args.assets, args.assets)
    source = json.loads(SOURCE.read_bytes())
    modulation = modulation_audit(args.assets, args.extra_assets)
    amod_rows = source_rows(args.assets, args.extra_assets)
    graphs = [read_npug(args.assets / (name + ".npug"), stub_only=True) for name in source["graphs"]]
    tracked = {name: HERE / name for name in (
        "verify_harem_sampling.py", "harem_sampler.cpp", "harem_sampler.h", "harem_sampler_probe.cpp",
        "harem_modulations.cpp", "harem_modulations.h", "harem_host_kernels.cpp", "harem_host_kernels.h",
        "flow_host_kernels.cpp", "flow_host_kernels.h", "neuron_runtime.h", "neuron_compiled_source.h", "performance_counters.h", "harem_1mp_source.json", "harem_extra_steps_source.json")}
    for module in tuple(sys.modules.values()):
        file = getattr(module, "__file__", None)
        if file and Path(file).resolve().parent == HERE.resolve() and Path(file).suffix == ".py":
            tracked[Path(file).name] = Path(file)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]
    artifacts, commands, records = {}, {}, []

    def linux(path):
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError("Harem sampling WSL path translation failed")
        return result.stdout.decode("utf-8").strip()

    def run(name, tail):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    fixtures, rows = [], []
    for steps, (source_directory, row) in amod_rows.items():
        identity(source_directory / Path(row["path"]).name, row)
        rows.append(row)
        for index, canvas in enumerate(source["canvases"]):
            h, w = canvas["latent_height"], canvas["latent_width"]
            vae = read_npug(args.assets / (canvas["vae"] + ".npug"), stub_only=True)
            scales = [graphs[0].operands[graphs[0].inputs[0]].scale, graphs[0].operands[graphs[0].inputs[1]].scale,
                      graphs[3].operands[graphs[3].outputs[0]].scale,
                      vae.operands[vae.inputs[0]].scale, vae.operands[vae.outputs[0]].scale]
            generator = torch.Generator().manual_seed(891 + index)
            latent = torch.randn(1, 16, h, w, generator=generator)
            context = torch.randn(1, 256, 1024, generator=generator) * .2
            context[:, 79:] = 0
            prediction = ((torch.arange(4032 * 64, dtype=torch.int64) * 919) % 65536 - 32768).to(torch.int16)
            reference = expected(latent, context, prediction, torch.zeros(1, dtype=torch.int16), scales)
            directory = args.output / f"fixture-{h}x{w}-{steps}"
            directory.mkdir()
            (directory / "grid.u32").write_bytes(struct.pack("<II", h, w))
            (directory / "steps.u32").write_bytes(struct.pack("<I", steps))
            (directory / "scales.f32").write_bytes(struct.pack("<5f", *scales))
            rope = (args.assets / canvas["rope"]).read_bytes()
            (directory / "cosine.i16").write_bytes(rope[:len(rope) // 2])
            (directory / "sine.i16").write_bytes(rope[len(rope) // 2:])
            for name, value in (("latent.f32", latent), ("context.f32", context),
                                ("prediction.i16", prediction), ("condition.i16", reference["condition.i16"])):
                (directory / name).write_bytes(value.contiguous().numpy().tobytes())
            sigmas = continuous_sigmas(steps)
            current = latent.clone()
            for step in range(steps):
                patch = quantize(input_patches(current), scales[0])
                (directory / f"patch-{step}.i16").write_bytes(patch.contiguous().numpy().tobytes())
                current = euler_flow_step(current, reference["velocity.f32"], sigmas[step], sigmas[step + 1])
            if not torch.equal(current, reference[f"euler{steps}.f32"]):
                raise ContractError("independent sampler fixture trajectory changed")
            (directory / "expected.f32").write_bytes(current.contiguous().numpy().tobytes())
            for path in directory.iterdir():
                artifact(path)
            fixtures.append((directory, canvas, steps, row))
    run("compiler", ["g++", "--version"])
    for variant, flags in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        binary = args.output / ("harem-sampling-" + variant)
        run("build-" + variant, ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off", *flags,
            *[linux(HERE / name) for name in ("harem_sampler.cpp", "harem_modulations.cpp", "harem_host_kernels.cpp",
                                             "flow_host_kernels.cpp", "harem_sampler_probe.cpp")], "-o", linux(binary)])
        artifact(binary)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [linux(binary)]
        cases = []
        for fixture, canvas, steps, row in fixtures:
            name = f"case-{variant}-{canvas['latent_height']}x{canvas['latent_width']}-{steps}"
            directory = args.output / name
            shutil.copytree(fixture, directory)
            run(name, launch + [linux(directory), linux(amod_rows[steps][0] / Path(row["path"]).name)])
            actual = directory / "sampled.f32"
            if actual.read_bytes() != (fixture / "expected.f32").read_bytes():
                raise ContractError("Harem complete sampler differs from independent Euler trajectory")
            report = json.loads((directory / "sampler-report.json").read_bytes())
            wanted = {"completed_graphs": steps * 4, "progress_events": steps * 4 + 1,
                      "cancelled_without_latent": steps * 4 + 6 if canvas["latent_height"] == 112 else 5,
                      "failures_rejected": 18, "synthetic_backend": True, "device_executed": False}
            if report != wanted:
                raise ContractError("Harem sampling cancellation/failure coverage mismatch")
            artifact(actual)
            artifact(directory / "sampler-report.json")
            cases.append({"canvas": canvas, "steps": steps, "tests": report,
                          "latent_byte_exact": True, "latent_sha256": sha256(actual)})
        records.append({"variant": variant, "cases": cases})
        print(json.dumps({"variant": variant, "canvas_step_cases": len(cases), "synthetic_backend": True}), flush=True)
    for row in source["files"]:
        if row in rows or row["path"].startswith("aot/stub/") or row["path"].startswith("models/miaomiao8/rope_"):
            identity(args.assets / Path(row["path"]).name, row)
    for directory, row in amod_rows.values():
        identity(directory / Path(row["path"]).name, row)
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or sha256(cmake) != cmake_hash or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("Harem sampling source/artifact identity changed")
    report = {"schema_version": 1, "status": "harem_four_graph_sampling_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "source_manifest_sha256": metadata["source_sha256"],
              "amod_sources": rows, "modulation_contract": modulation, "records": records, "artifacts": artifacts, "commands": commands,
              "synthetic_backend": True, "device_executed": False, "execution_compatible": False,
              "limits": ["Actual frozen modulation/position assets, synthetic graph predictions; no NPU model mathematics.",
                         "No Android model installation, whole-VAE execution, image quality, phone memory/temperature/performance acceptance."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "variants": len(records), "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
