"""完整真实Harem文本/条件资产与mock DLA的原生请求链验证，不操作手机或声称模型出图。"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import struct
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, run_checked, sha256
from export_harem_text import load_fixtures, reference_inputs
from harem_1mp_contract import SOURCE, audit
from harem_containers import read_npug
from harem_host_reference import continuous_sigmas, input_patches, quantize
from harem_modulation_contract import identity, source_rows, audit as modulation_audit
from harem_text_contract import TEXT_SOURCE
from mnn_host_provenance import MnnHost
from sampling_reference import euler_flow_step, model_to_vae_latent


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ("assets", "weights", "reference", "host-build", "sdk", "output"):
        parser.add_argument("--" + key, type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--extra-assets", type=Path)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("pipeline validation requires new output and pinned CPU Torch")
    torch.set_num_threads(4)
    if args.weights.stat().st_size != TEXT_SOURCE["size"] or sha256(args.weights) != TEXT_SOURCE["sha256"]:
        raise ContractError("raw text source identity mismatch")
    metadata = audit(args.assets, args.assets)
    manifest = json.loads(SOURCE.read_bytes())
    modulation = modulation_audit(args.assets, args.extra_assets)
    amod_rows = source_rows(args.assets, args.extra_assets)
    reference, reference_files = reference_inputs(args.reference)
    references = load_fixtures(args.reference, reference)
    tracked = {name: HERE / name for name in ("verify_harem_generation_pipeline.py", "harem_generation_pipeline.h",
        "harem_generation_pipeline.cpp", "harem_generation_pipeline_probe.cpp", "harem_assets.h", "harem_assets.cpp",
        "harem_graph_metadata.h", "harem_graph_metadata.cpp", "generation_pipeline.h", "package_assets.h",
        "harem_text_weights.h", "harem_text_weights.cpp", "embedding_storage.h", "harem_text_encoder.h", "harem_text_encoder.cpp",
        "harem_sampler.h", "harem_sampler.cpp", "harem_modulations.h", "harem_modulations.cpp",
        "harem_host_kernels.h", "harem_host_kernels.cpp", "flow_host_kernels.h", "flow_host_kernels.cpp",
        "neuron_runtime.h", "neuron_runtime.cpp", "neuron_runtime_mock.cpp", "neuron_compiled_source.h", "neuron_compiled_source.cpp",
        "neuron_harem_backend.h", "neuron_harem_backend.cpp", "neuron_harem_vae.h", "neuron_harem_vae.cpp",
        "harem_tiling.h", "harem_tiling.cpp", "harem_tiled_sampler.h", "harem_tiled_sampler.cpp",
        "harem_tiled_decode.h", "harem_tiled_decode.cpp",
        "performance_counters.h", "host_parallel.h", "harem_1mp_source.json", "harem_extra_steps_source.json")}
    for module in tuple(sys.modules.values()):
        path = getattr(module, "__file__", None)
        if path and Path(path).resolve().parent == HERE.resolve() and Path(path).suffix == ".py":
            tracked[Path(path).name] = Path(path)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    sdk = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, json.loads((HERE / "source_lock.json").read_bytes()))
    commands, artifacts, records = {}, {}, []

    def run(name, tail):
        commands[name] = host.prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    root = args.output / "mock-assets"
    root.mkdir()
    source_files = []
    for row in manifest["files"]:
        relative = Path(row["path"])
        if relative.name == "ctx.bin":
            continue  # 目录里不提供预编码context，确保实际执行任意提示词文本网络。
        target = root / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        if relative.suffix == ".dla":
            if relative.stem in manifest["graphs"]:
                header = bytes([65, 78, 73, 77, 10 + manifest["graphs"].index(relative.stem), 0, 0, 0])
            else:
                canvas = next(c for c in manifest["canvases"] if c["vae"] == relative.stem)
                header = bytes([65, 78, 73, 77, 14, canvas["latent_height"], canvas["latent_width"], 0])
            with target.open("xb") as stream:
                stream.write(header)
                stream.truncate(row["size"])
        else:
            source = args.weights if relative.name == "text.bin" else args.assets / relative.name
            identity(source, row)
            if relative.name == "text.bin":
                os.link(source, target)  # 同盘只读fixture，避免复制1.46GB；绝不改写该硬链接。
            else:
                shutil.copyfile(source, target)
            identity(target, row)
            source_files.append((source, target, row))
    for steps, (directory, row) in amod_rows.items():
        if steps in (8, 12):
            continue
        source, target = directory / Path(row["path"]).name, root / row["path"]
        identity(source, row)
        shutil.copyfile(source, target)
        identity(target, row)
        source_files.append((source, target, row))
    graphs = [read_npug(args.assets / (name + ".npug"), stub_only=True) for name in manifest["graphs"]]
    patch_scale = graphs[0].operands[graphs[0].inputs[0]].scale
    context_scale = graphs[0].operands[graphs[0].inputs[1]].scale
    velocity_scale = graphs[3].operands[graphs[3].outputs[0]].scale
    cases = []
    for steps in amod_rows:
        for index, canvas in enumerate(manifest["canvases"]):
            directory = args.output / f"fixture-{index}-{steps}"
            directory.mkdir()
            h, w = canvas["latent_height"], canvas["latent_width"]
            text = references[index % len(references)]
            generator = torch.Generator().manual_seed(1773 + index)
            noise = torch.randn(1, 16, h, w, generator=generator)
            (directory / "grid.u32").write_bytes(struct.pack("<III", h, w, steps))
            for filename, value in (("noise.f32", noise), ("qwen.ids", text["qwen_ids"].to(torch.uint32)),
                                    ("t5.ids", text["t5_ids"].to(torch.uint32)), ("weights.f32", text["t5_weights"])):
                (directory / filename).write_bytes(value.contiguous().numpy().tobytes())
            current = noise.clone()
            velocity = torch.full_like(noise, 3341.) * velocity_scale  # mock末图每字节0x0d。
            sigmas = continuous_sigmas(steps)
            for step in range(steps):
                (directory / f"expected-patch-{step}.i16").write_bytes(quantize(input_patches(current), patch_scale).numpy().tobytes())
                current = euler_flow_step(current, velocity, sigmas[step], sigmas[step + 1])
            vae = read_npug(args.assets / (canvas["vae"] + ".npug"), stub_only=True)
            ins, outs = (vae.operands[indices[0]].scale for indices in (vae.inputs, vae.outputs))
            value = model_to_vae_latent(current).squeeze(2).permute(0, 2, 3, 1).contiguous()
            (directory / "expected-vae.i16").write_bytes(quantize(value, ins).numpy().tobytes())
            decoded = ((torch.arange(1032192 * 3, dtype=torch.int64) * 347) % 65536 - 32768).to(torch.int16)
            rgb = torch.floor(((((decoded.float() * outs).clamp(-1, 1) + 1) * 127.5).double()) + .5).to(torch.uint8)
            (directory / "expected.rgb").write_bytes(rgb.numpy().tobytes())
            (directory / "expected-condition.i16").write_bytes(quantize(text["context"], context_scale).numpy().tobytes())
            for path in directory.iterdir():
                artifact(path)
            cases.append((directory, canvas, steps))
    # 取消路径仍跑真实完整网络；用合法最短token减少重复CPU成本，不注入文本替代执行器。
    failure_fixture = args.output / "failure-fixture"
    failure_fixture.mkdir()
    (failure_fixture / "grid.u32").write_bytes(struct.pack("<III", 144, 112, 8))
    (failure_fixture / "noise.f32").write_bytes(bytes(258048 * 4))
    (failure_fixture / "qwen.ids").write_bytes(struct.pack("<I", 151935))
    (failure_fixture / "t5.ids").write_bytes(struct.pack("<I", 1))
    (failure_fixture / "weights.f32").write_bytes(struct.pack("<f", 1))
    for path in failure_fixture.iterdir():
        artifact(path)
    modes = ("reject", "pre", "t0", "t1", "t28", "a0", "a1", "a7", "d0", "d1", "d4", "dlast", "v0", "v1",
             "tthrow", "dthrow", "vthrow", "dfault", "vfault")
    sources = ("harem_generation_pipeline.cpp", "harem_assets.cpp", "harem_graph_metadata.cpp", "harem_text_weights.cpp",
        "harem_text_encoder.cpp", "harem_sampler.cpp", "harem_modulations.cpp", "harem_host_kernels.cpp", "flow_host_kernels.cpp",
        "neuron_runtime.cpp", "neuron_compiled_source.cpp", "neuron_harem_backend.cpp", "neuron_harem_vae.cpp",
        "harem_tiling.cpp", "harem_tiled_sampler.cpp", "harem_tiled_decode.cpp", "harem_generation_pipeline_probe.cpp")
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        binary, mock = args.output / ("pipeline-" + variant), args.output / ("libpipeline-" + variant + ".so")
        flags = ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-rtti", "-fno-fast-math", "-ffp-contract=off", *extra,
                 "-I" + host.linux(host.source / "include"), "-I" + sdk.include]
        run("build-mock-" + variant, flags + ["-shared", "-fPIC", host.linux(HERE / "neuron_runtime_mock.cpp"), "-o", host.linux(mock)])
        run("build-" + variant, flags + [host.linux(HERE / name) for name in sources] + ["-Wl,--whole-archive", host.linux(host.library),
            "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", host.linux(binary)])
        artifact(binary)
        artifact(mock)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [host.linux(binary), host.linux(mock), host.linux(root)]
        completed = []
        for fixture, canvas, steps in cases:
            name = f"case-{variant}-{canvas['latent_height']}x{canvas['latent_width']}-{steps}"
            directory = args.output / name
            shutil.copytree(fixture, directory)
            run(name, launch + [host.linux(directory), "normal"])
            execution = json.loads((directory / "execution.json").read_bytes())
            progress = [[1, i, 28] for i in range(29)] + [[2, i, 7] for i in range(8)] + [[3, i, steps * 4] for i in range(steps * 4 + 1)] + [[4, 0, 1], [4, 1, 1]]
            expected = {"mock_runtime": True, "device_executed": False, "width": canvas["width"], "height": canvas["height"],
                "restores": 5, "releases": 5, "compute_calls": steps * 4 + 1, "dit_released_before_vae": True,
                "caller_executor_restored": True, "progress": progress}
            if execution != expected:
                raise ContractError("full pipeline phases/lifetimes/counters mismatch")
            for actual, wanted in [(f"patch-{step}.i16", f"expected-patch-{step}.i16") for step in range(steps)] + [("vae-input.i16", "expected-vae.i16"), ("mock.rgb", "expected.rgb")]:
                if (directory / actual).read_bytes() != (fixture / wanted).read_bytes():
                    raise ContractError("full pipeline byte boundary differs from independent trajectory")
                artifact(directory / actual)
            import numpy as np
            bound = np.fromfile(directory / "condition.i16", dtype="<i2").astype(np.int32)
            wanted = np.fromfile(fixture / "expected-condition.i16", dtype="<i2").astype(np.int32)
            error = int(np.abs(bound - wanted).max())
            if bound.shape != wanted.shape or error > 1:
                raise ContractError("complete CPU text condition exceeds independent reference by more than 1 INT16 LSB")
            artifact(directory / "condition.i16")
            artifact(directory / "execution.json")
            completed.append({"canvas": canvas, "steps": steps, "context_max_lsb": error, "other_boundaries_byte_exact": True})
            print(json.dumps({"variant": variant, **completed[-1]}), flush=True)
        failures = []
        for mode in modes:
            directory = args.output / f"test-{variant}-{mode}"
            shutil.copytree(failure_fixture, directory)
            name = f"test-{variant}-{mode}"
            run(name, launch + [host.linux(directory), mode])
            text = (args.output / (name + ".log")).read_text(encoding="utf-8", errors="replace")
            matches = re.findall(r'(\{[^\n]*"partial_output":false[^\n]*\})', text)
            exception = mode in ("tthrow", "dthrow", "vthrow", "dfault", "vfault")
            expected = {"rejected": 41, "partial_output": False} if mode == "reject" else {
                "cancelled": not exception, "exception": exception, "partial_output": False, "caller_executor_restored": True}
            if len(matches) != 1 or json.loads(matches[0]) != expected or sorted(p.name for p in directory.iterdir()) != sorted(p.name for p in failure_fixture.iterdir()):
                raise ContractError("full pipeline failure/cancellation published an output or coverage differs")
            failures.append({"mode": mode, "tests": expected})
        records.append({"variant": variant, "cases": completed, "failure_tests": failures})
    host.verify_unchanged()
    for source, target, row in source_files:
        identity(source, row)
        identity(target, row)
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or sha256(cmake) != cmake_hash or
        any(sha256(Path(path)) != digest for path, digest in reference_files.items()) or
        any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("full pipeline source/artifact changed during verification")
    report = {"schema_version": 1, "status": "harem_native_generation_pipeline_verified", "source_sha256": hashes,
        "android_cmake_sha256": cmake_hash, "metadata_source_sha256": metadata["source_sha256"], "modulation_contract": modulation, "weights": TEXT_SOURCE,
        "mnn_inputs": host.inputs, "reference_inputs": reference_files, "records": records, "artifacts": artifacts,
        "commands": commands, "mock_runtime": True, "device_executed": False,
        "limits": ["Real raw ATXW CPU network, AMOD, RoPE and NPUG metadata; deliberately synthetic sparse ANIM graph files.",
            "No real DLA restoration, NPU mathematics, phone speed/memory/image quality or Android worker/download acceptance.",
            "MNN upstream static objects are not sanitizer-instrumented; wrappers and mock are instrumented, matching upstream no-RTTI ABI."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "variants": len(records), "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
