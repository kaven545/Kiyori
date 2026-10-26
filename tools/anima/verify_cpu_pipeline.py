"""执行实际安装布局的 Qwen→Adapter 与可复用 VAE；不声称执行 NPU。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import subprocess

from anima_toolchain import ContractError, HERE, run_checked, sha256
from mnn_host_provenance import MnnHost
from package_contract import validate_manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", type=Path, required=True)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--qwen-fixtures", type=Path, required=True)
    parser.add_argument("--adapter-fixtures", type=Path, required=True)
    parser.add_argument("--vae-reference", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("requires new output")
    args.output.mkdir(parents=True)
    source_names = ("package_assets.h", "package_assets.cpp", "generation_pipeline.h", "generation_pipeline.cpp",
        "mnn_vae_decoder.h", "mnn_vae_decoder.cpp", "mnn_cpu_graph.h", "mnn_cpu_graph.cpp", "mnn_text_encoder.h",
        "mnn_text_encoder.cpp", "mnn_adapter.h", "mnn_adapter.cpp", "engine_core.h", "engine_core.cpp",
        "dit_host_kernels.h", "dit_host_kernels.cpp", "host_kernels.h", "host_kernels.cpp", "flow_host_kernels.h",
        "flow_host_kernels.cpp", "attention_host_kernels.h", "attention_host_kernels.cpp", "neuron_backend.h",
        "neuron_backend.cpp", "neuron_runtime.h", "neuron_runtime.cpp", "neuron_compiled_source.h", "cpu_pipeline_probe.cpp", "verify_cpu_pipeline.py",
        "mnn_host_provenance.py", "package_contract.py", "source_lock.json")
    sources = {name: sha256(HERE / name) for name in source_names}
    manifest_path = args.model / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    validate_manifest(manifest)
    inputs = {str(path.resolve()): sha256(path) for path in
        (manifest_path, args.qwen_fixtures, args.adapter_fixtures, args.vae_reference / "report.json")}
    for row in manifest["files"]:
        path = args.model / row["path"]
        if not path.is_file() or path.is_symlink() or path.stat().st_size != row["bytes"] or sha256(path) != row["sha256"]:
            raise ContractError("installed layout file differs from manifest")
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    sdk_header = args.sdk / "v8_0_10/host/include/neuron/api/NeuronAdapter.h"
    inputs[str(sdk_header.resolve())] = sha256(sdk_header)
    binary = args.output / "cpu_pipeline_probe"
    command = host.prefix + ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
        "-I" + host.linux(host.source / "include"), "-I" + host.linux(sdk_header.parents[2]),
        *[host.linux(HERE / name) for name in source_names if name.endswith(".cpp")],
        "-Wl,--whole-archive", host.linux(host.library), "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", host.linux(binary)]
    run_checked(command, args.output / "build.log")
    import numpy as np
    import torch
    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("use verified ComfyUI reference runtime")
    qwen = torch.load(args.qwen_fixtures, weights_only=True, map_location="cpu")
    adapter = torch.load(args.adapter_fixtures, weights_only=True, map_location="cpu")
    if len(qwen) != 2 or len(adapter) != 2:
        raise ContractError("requires both held-out fixtures")
    records, rejections = [], []

    def execute(mode: str, output: Path, phase: int, paths: list[Path], expected_code: int = 0):
        command = host.prefix + [host.linux(binary), mode, host.linux(args.model), host.linux(output), str(phase),
            *[host.linux(path) for path in paths]]
        result = subprocess.run(command, capture_output=True, timeout=600)
        (args.output / (output.name + ".log")).write_bytes(result.stdout + result.stderr)
        if result.returncode != expected_code or (expected_code != 0 and output.exists()):
            raise ContractError("CPU pipeline execution/rejection mismatch")

    for index, (q, a) in enumerate(zip(qwen, adapter, strict=True)):
        if not torch.equal(q["expected"], a["expected"]):
            raise ContractError("Qwen and Adapter fixture source mismatch")
        paths = [args.output / f"case-{index}-{name}" for name in ("qwen.u32", "t5.u32", "weights.f32")]
        for tensor, path, dtype in zip((q["ids"], a["target_ids"], a["weights"]), paths, ("<u4", "<u4", "<f4"), strict=True):
            tensor.numpy().astype(dtype).tofile(path)
        output = args.output / f"case-{index}-condition.f32"
        execute("condition", output, 0, paths)
        actual = np.fromfile(output, dtype="<f4").reshape(1, 512, 1024).astype(np.float64)
        expected = a["context_expected"].numpy().astype(np.float64)
        delta = actual - expected
        relative = float(np.sqrt(np.mean(delta ** 2)) / max(np.sqrt(np.mean(expected ** 2)), 1e-30))
        maximum = float(np.max(np.abs(delta)))
        if not np.isfinite(actual).all() or relative > 1e-4 or maximum > 1e-3:
            raise ContractError("combined Qwen Adapter numerical mismatch")
        records.append({"kind": "condition", "index": index, "relative_rmse": relative, "maximum_absolute_error": maximum,
            "output_sha256": sha256(output)})
        if index == 0:
            for phase in (1, 2, 4):
                execute("condition", args.output / f"cancel-{phase}.f32", phase, paths, 2)
                rejections.append(f"cancel_phase_{phase}")
    for index in range(2):
        latent, reference = (args.vae_reference / f"case-{index}-{name}.f32" for name in ("input", "output"))
        inputs.update({str(path.resolve()): sha256(path) for path in (latent, reference)})
        output = args.output / f"case-{index}-vae.f32"
        execute("vae", output, 0, [latent])
        actual, expected = (np.fromfile(path, dtype="<f4") for path in (output, reference))
        if actual.shape != (3 * 512 * 512,) or not np.isfinite(actual).all() or not np.array_equal(actual, expected):
            raise ContractError("reusable VAE differs from verified standalone probe")
        records.append({"kind": "vae", "index": index, "bit_exact_to_verified_probe": True, "output_sha256": sha256(output)})
    host.verify_unchanged()
    if any(sha256(HERE / name) != value for name, value in sources.items()) or any(sha256(Path(path)) != value for path, value in inputs.items()):
        raise ContractError("CPU pipeline verification input changed")
    report = {"status": "cpu_pipeline_verified", "source_sha256": sources, "input_sha256": inputs,
        "host_inputs_sha256": host.inputs, "build_command": command, "binary_sha256": sha256(binary),
        "comparisons": records, "rejections": rejections, "device_executed": False}
    (args.output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"status": report["status"], "comparisons": records, "rejections": rejections}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
