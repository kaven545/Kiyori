"""五种真实图尺度的主机量化/布局与独立Torch对照；O2、ASan/UBSan及旧Flow回归，不连接手机。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, run_checked, sha256
from harem_1mp_contract import audit, SOURCE
from harem_containers import read_npug
from harem_host_reference import auxiliary_contract, expected
from harem_modulation_contract import identity


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires new output directory and pinned CPU Torch")
    torch.set_num_threads(4)
    contract = audit(args.assets)
    source = json.loads(SOURCE.read_bytes())
    graphs = [read_npug(args.assets / (name + ".npug"), stub_only=True) for name in source["graphs"]]
    auxiliary = [auxiliary_contract(graph) for graph in graphs]
    # 导入参考依赖后再冻结来源；报告既覆盖原生消费者，也覆盖真正参与计算的Python模块。
    from sampling_reference import euler_flow_step  # noqa: F401
    tracked = {path.name: path for path in (HERE / name for name in (
        "verify_harem_host.py", "harem_host_reference.py", "harem_host_kernels.cpp", "harem_host_kernels.h",
        "harem_host_probe.cpp", "flow_host_kernels.cpp", "flow_host_kernels.h", "flow_host_kernels_test.cpp",
        "harem_1mp_source.json", "harem_modulations.h", "neuron_runtime.h", "neuron_compiled_source.h"))}
    for module in tuple(sys.modules.values()):
        file = getattr(module, "__file__", None)
        if file and Path(file).resolve().parent == HERE.resolve() and Path(file).suffix == ".py":
            tracked[Path(file).name] = Path(file)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]
    commands, records, artifacts = {}, [], {}

    def linux(path: Path) -> str:
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError("Harem host WSL path translation failed")
        return result.stdout.decode("utf-8").strip()

    def run(name: str, tail: list[str]):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path: Path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    fixtures = []
    for index, canvas in enumerate(contract["canvases"]):
        height, width = canvas["latent_height"], canvas["latent_width"]
        vae = read_npug(args.assets / (canvas["vae"] + ".npug"), stub_only=True)
        scales = [graphs[0].operands[graphs[0].inputs[0]].scale, graphs[0].operands[graphs[0].inputs[1]].scale,
                  graphs[3].operands[graphs[3].outputs[0]].scale,
                  vae.operands[vae.inputs[0]].scale, vae.operands[vae.outputs[0]].scale]
        if any(graph.operands[graph.inputs[1]].scale != scales[1] for graph in graphs):
            raise ContractError("Harem context scales differ between graphs")
        generator = torch.Generator().manual_seed(1277 + index)
        latent = torch.randn(1, 16, height, width, generator=generator)
        context = torch.randn(1, 256, 1024, generator=generator) * .2
        context[:, 67:] = 0  # 同时检验实际文本链的补零区域在量化后仍精确为0。
        prediction = ((torch.arange(4032 * 64, dtype=torch.int64) * 7919) % 65536 - 32768).to(torch.int16)
        decoded = ((torch.arange(height * width * 64 * 3, dtype=torch.int64) * 347) % 65536 - 32768).to(torch.int16)
        outputs = expected(latent, context, prediction, decoded, scales)
        directory = args.output / f"fixture-{height}x{width}"
        directory.mkdir()
        (directory / "grid.u32").write_bytes(struct.pack("<II", height, width))
        (directory / "scales.f32").write_bytes(struct.pack("<5f", *scales))
        for name, value in (("latent.f32", latent), ("context.f32", context),
                            ("prediction.i16", prediction), ("decoded.i16", decoded)):
            (directory / name).write_bytes(value.numpy().tobytes())
        for path in directory.iterdir():
            artifact(path)
        fixtures.append((directory, canvas, scales, outputs))

    run("compiler", ["g++", "--version"])
    for variant, flags in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        common = ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off", *flags]
        binary, legacy = args.output / ("host-" + variant), args.output / ("flow-" + variant)
        run("build-" + variant, common + [linux(HERE / name) for name in (
            "flow_host_kernels.cpp", "harem_host_kernels.cpp", "harem_host_probe.cpp")] + ["-o", linux(binary)])
        run("build-legacy-" + variant, common + [linux(HERE / name) for name in (
            "flow_host_kernels.cpp", "flow_host_kernels_test.cpp")] + ["-o", linux(legacy)])
        artifact(binary)
        artifact(legacy)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else [])
        run("test-" + variant, launch + [linux(binary)])
        # WSL可能先输出UTF-16宿主网络提示；原始日志保留，JSON仍须完整精确匹配。
        log = (args.output / ("test-" + variant + ".log")).read_text(encoding="utf-8", errors="replace")
        match = re.search(r'(\{"status":"harem_host_tests_passed"[^\n]*\})', log)
        if not match:
            raise ContractError("Harem host test report missing")
        tests = json.loads(match[1])
        if tests["rejected"] != 57:
            raise ContractError("Harem host rejected call coverage mismatch")
        legacy_report = args.output / ("legacy-" + variant + ".json")
        run("test-legacy-" + variant, launch + [linux(legacy), linux(legacy_report)])
        legacy_result = json.loads(legacy_report.read_bytes())
        if legacy_result != {"valid_cases": 3, "invalid_calls_rejected": 14}:
            raise ContractError("legacy Flow regression coverage mismatch")
        artifact(legacy_report)
        cases = []
        for fixture, canvas, scales, expected_outputs in fixtures:
            name = f"case-{variant}-{canvas['latent_height']}x{canvas['latent_width']}"
            directory = args.output / name
            directory.mkdir()
            for path in fixture.iterdir():
                shutil.copyfile(path, directory / path.name)
            run(name, launch + [linux(binary), linux(directory)])
            checked = {}
            for filename, value in expected_outputs.items():
                path = directory / filename
                reference = value.contiguous().numpy().tobytes()
                actual = path.read_bytes()
                if actual != reference:
                    raise ContractError(f"Harem host {name}/{filename} differs from independent tensor reference")
                artifact(path)
                checked[filename] = {"elements": value.numel(), "bytes": len(actual), "byte_exact": True,
                                     "sha256": sha256(path)}
            cases.append({"canvas": canvas, "scales": scales, "outputs": checked})
        records.append({"variant": variant, "tests": tests, "legacy": legacy_result, "cases": cases})
        print(json.dumps({"variant": variant, "canvases": len(cases), "legacy": legacy_result,
                          "rejected": tests["rejected"]}), flush=True)
    for row in source["files"]:
        if row["path"].startswith("aot/stub/"):
            identity(args.assets / Path(row["path"]).name, row)
    if (hashes != {name: sha256(path) for name, path in tracked.items()} or cmake_hash != sha256(cmake) or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("Harem host source/artifact changed during verification")
    report = {"schema_version": 1, "status": "harem_host_layout_sampling_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "auxiliary": auxiliary, "records": records,
              "metadata_source_sha256": contract["source_sha256"], "artifacts": artifacts, "commands": commands,
              "device_executed": False, "execution_compatible": False,
              "limits": ["Structured independent tensor fixtures, not a denoising trajectory from an executed Harem model.",
                         "Zero auxiliary binding follows audited reference packing; input remains live in all graphs.",
                         "Continuous shift-3 Euler recipe is explicit; AMOD numerical timestep semantics still require target/model acceptance.",
                         "No target DLA execution, whole-VAE conformance, phone performance, image quality or 2K/4K generation proof."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "variants": len(records), "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
