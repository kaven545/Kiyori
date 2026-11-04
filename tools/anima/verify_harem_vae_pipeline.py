"""五桶VAE量化输入与RGB输出的动态ABI/资源验证；mock图算子，不执行NPU或模型VAE。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import struct
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, run_checked, sha256
from harem_1mp_contract import audit, SOURCE
from harem_containers import read_npug
from harem_host_reference import quantize
from harem_modulation_contract import identity
from sampling_reference import model_to_vae_latent


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires pinned CPU Torch and new output directory")
    torch.set_num_threads(4)
    metadata = audit(args.assets)
    source = json.loads(SOURCE.read_bytes())
    lock = json.loads((HERE / "source_lock.json").read_bytes())
    tracked = {name: HERE / name for name in (
        "verify_harem_vae_pipeline.py", "neuron_harem_vae.cpp", "neuron_harem_vae.h", "neuron_harem_vae_probe.cpp",
        "neuron_runtime.cpp", "neuron_runtime.h", "neuron_compiled_source.h", "neuron_runtime_mock.cpp", "host_parallel.h", "performance_counters.h",
        "harem_host_kernels.cpp", "harem_host_kernels.h", "flow_host_kernels.cpp", "flow_host_kernels.h",
        "source_lock.json", "harem_1mp_source.json")}
    for module in tuple(sys.modules.values()):
        file = getattr(module, "__file__", None)
        if file and Path(file).resolve().parent == HERE.resolve() and Path(file).suffix == ".py":
            tracked[Path(file).name] = Path(file)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    commands, artifacts, records = {}, {}, []

    def run(name, tail):
        commands[name] = compiler.prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    fixtures = []
    for index, canvas in enumerate(source["canvases"]):
        h, w = canvas["latent_height"], canvas["latent_width"]
        graph = read_npug(args.assets / (canvas["vae"] + ".npug"), stub_only=True)
        input_scale, output_scale = graph.operands[graph.inputs[0]].scale, graph.operands[graph.outputs[0]].scale
        dla = next(row for row in source["files"] if row["path"] == f"aot/mt6991/{canvas['vae']}.dla")
        if not 0 < dla["size"] <= 64 * 1024 * 1024:
            raise ContractError("frozen VAE DLA exceeds runtime source policy")
        generator = torch.Generator().manual_seed(431 + index)
        latent = torch.randn(1, 16, h, w, generator=generator)
        latent[:, :, :2] = 0  # 对零latent也必须执行mean/std，捕获省略或重复仿射。
        transformed = model_to_vae_latent(latent).squeeze(2).permute(0, 2, 3, 1).contiguous()
        expected_input = quantize(transformed, input_scale).contiguous().numpy().tobytes()
        decoded = ((torch.arange(h * w * 64 * 3, dtype=torch.int64) * 347) % 65536 - 32768).to(torch.int16)
        pixels = ((decoded.float() * output_scale).clamp(-1, 1) + 1) * 127.5
        expected_rgb = torch.floor(pixels.double() + .5).to(torch.uint8).numpy().tobytes()
        directory = args.output / f"fixture-{h}x{w}"
        directory.mkdir()
        (directory / "grid.u32").write_bytes(struct.pack("<II", h, w))
        (directory / "scales.f32").write_bytes(struct.pack("<5f", 0, 0, 0, input_scale, output_scale))
        (directory / "latent.f32").write_bytes(latent.numpy().tobytes())
        (directory / "expected-input.i16").write_bytes(expected_input)
        (directory / "expected.rgb").write_bytes(expected_rgb)
        for path in directory.iterdir():
            artifact(path)
        fixtures.append((directory, canvas, input_scale, output_scale, dla))
    run("compiler", ["g++", "--version"])
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        flags = ["g++", "-std=c++17", "-pthread", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
                 "-I" + compiler.include, *extra]
        mock, binary = args.output / ("libvae-" + variant + ".so"), args.output / ("vae-" + variant)
        run("build-mock-" + variant, flags + ["-fPIC", "-shared", compiler.path(HERE / "neuron_runtime_mock.cpp"), "-o", compiler.path(mock)])
        run("build-" + variant, flags + [compiler.path(HERE / name) for name in (
            "neuron_harem_vae.cpp", "neuron_runtime.cpp", "harem_host_kernels.cpp", "flow_host_kernels.cpp", "neuron_harem_vae_probe.cpp")]
            + ["-ldl", "-o", compiler.path(binary)])
        artifact(mock)
        artifact(binary)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [compiler.path(binary), compiler.path(mock)]
        cases = []
        for fixture, canvas, input_scale, output_scale, dla in fixtures:
            name = f"case-{variant}-{canvas['latent_height']}x{canvas['latent_width']}"
            directory = args.output / name
            shutil.copytree(fixture, directory)
            run(name, launch + [compiler.path(directory)])
            for actual, expected in (("bound-input.i16", "expected-input.i16"), ("decoded.rgb", "expected.rgb")):
                if (directory / actual).read_bytes() != (fixture / expected).read_bytes():
                    raise ContractError("Harem VAE native byte pipeline differs from independent reference")
                artifact(directory / actual)
            tests = json.loads((directory / "vae-report.json").read_bytes())
            if tests != {"valid_cases": 3, "failures_rejected": 42, "cancelled_without_rgb": 3,
                          "mock_runtime": True, "device_executed": False}:
                raise ContractError("Harem VAE cancellation/error coverage mismatch")
            artifact(directory / "vae-report.json")
            cases.append({"canvas": canvas, "input_scale": input_scale, "output_scale": output_scale,
                          "frozen_dla_source": dla, "tests": tests, "input_byte_exact": True, "rgb_byte_exact": True,
                          "input_sha256": sha256(directory / "bound-input.i16"), "rgb_sha256": sha256(directory / "decoded.rgb")})
        records.append({"variant": variant, "cases": cases})
        print(json.dumps({"variant": variant, "canvases": len(cases), "mock_runtime": True}), flush=True)
    for row in source["files"]:
        if row["path"].startswith("aot/stub/"):
            identity(args.assets / Path(row["path"]).name, row)
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or sha256(cmake) != cmake_hash or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("Harem VAE source/artifact changed during verification")
    result = {"schema_version": 1, "status": "harem_vae_byte_pipeline_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "metadata_source_sha256": metadata["source_sha256"],
              "sdk_archive_sha256": lock["sdk"]["sha256"], "records": records, "commands": commands, "artifacts": artifacts,
              "mock_runtime": True, "device_executed": False, "execution_compatible": False,
              "limits": ["Real frozen canvas metadata/scales, mock graph output; no VAE model weights or target DLA execution.",
                         "Boundary layout, single affine transform, quantization, RGB conversion and resource/cancellation contract only.",
                         "No Android worker/model installation, image quality, phone performance or 2K/4K generation acceptance."]}
    (args.output / "report.json").write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": result["status"], "variants": len(records), "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
