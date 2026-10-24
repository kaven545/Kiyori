"""转换并执行七个 FP32 MNN Adapter 图，核验真实条件和无部分发布的取消路径。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import subprocess

from anima_toolchain import ContractError, HERE, run_checked, sha256
from mnn_host_provenance import MnnHost
from model_recipe import validate_sampling_sources


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--adapter", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or not 1 <= args.threads <= 8:
        raise ContractError("requires new output and 1..8 threads")
    tracked = ("verify_mnn_adapter.py", "embedding_storage.h", "mnn_host_provenance.py", "mnn_adapter.h", "mnn_adapter.cpp",
        "mnn_adapter_probe.cpp", "mnn_cpu_graph.h", "mnn_cpu_graph.cpp", "build_mnn_host.py",
        "model_recipe.py", "turbo_source.py", "anima_toolchain.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    report_path = args.adapter / "report.json"
    origin = json.loads(report_path.read_text(encoding="utf-8"))
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    validate_sampling_sources(origin["sources"], lock)
    stems = [f"adapter-layer-{index:02d}" for index in range(6)] + ["adapter-final"]
    expected = {name + ".onnx" for name in stems} | {"embedding.bf16", "fixtures.pt"}
    if (origin.get("status") != "adapter_onnx_cpu_verified" or origin.get("layers") != 6 or
            origin.get("precision") != "fp32" or set(origin.get("artifacts", {})) != expected or
            any(sha256(HERE / name) != value for name, value in origin["source_sha256"].items())):
        raise ContractError("Adapter ONNX source or boundary mismatch")
    inputs = {str(report_path.resolve()): sha256(report_path)}
    for name, row in origin["artifacts"].items():
        path = args.adapter / name
        if path.stat().st_size != row["bytes"] or sha256(path) != row["sha256"]:
            raise ContractError("Adapter ONNX artifact mismatch")
        inputs[str(path.resolve())] = row["sha256"]
    import numpy as np
    import torch
    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("use verified ComfyUI reference runtime")
    torch.set_num_threads(args.threads)
    fixtures = torch.load(args.adapter / "fixtures.pt", weights_only=True, map_location="cpu")
    if not 1 <= len(fixtures) <= 32 or len(fixtures) != len(origin["comparisons"]):
        raise ContractError("Adapter fixture count mismatch")
    args.output.mkdir(parents=True)
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    artifacts, commands = {}, {}
    shutil.copyfile(args.adapter / "embedding.bf16", args.output / "embedding.bf16")
    artifacts["embedding.bf16"] = origin["artifacts"]["embedding.bf16"]
    for stem in stems:
        path = args.output / (stem + ".mnn")
        command = host.prefix + [host.linux(host.converter), "-f", "ONNX", "--modelFile", host.linux(args.adapter / (stem + ".onnx")),
            "--MNNModel", host.linux(path), "--bizCode", "kiyori_anima_adapter", "--optimizeLevel", "1", "--keepInputFormat", "true",
            "--useGeluApproximation", "0"]
        commands[stem] = command
        run_checked(command, args.output / (stem + "-convert.log"))
        if not path.is_file() or not 1024 ** 2 <= path.stat().st_size <= 128 * 1024 ** 2:
            raise ContractError("Adapter converter produced missing/degenerate model")
        artifacts[path.name] = {"bytes": path.stat().st_size, "sha256": sha256(path)}
        print(json.dumps({"converted": stem, "bytes": path.stat().st_size}), flush=True)
    binary = args.output / "mnn_adapter_probe"
    commands["build"] = host.prefix + ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
        "-I" + host.linux(host.source / "include"), *[host.linux(HERE / name) for name in
            ("mnn_cpu_graph.cpp", "mnn_adapter.cpp", "mnn_adapter_probe.cpp")],
        "-Wl,--whole-archive", host.linux(host.library), "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", host.linux(binary)]
    run_checked(commands["build"], args.output / "build.log")
    records = []
    fixture_paths = []
    for index, fixture in enumerate(fixtures):
        paths = [args.output / f"case-{index}-{suffix}" for suffix in
            ("source.f32", "ids.u32", "weights.f32", "output.f32", "context.f32", "native.json")]
        source, ids, weights, output, context, native_path = paths
        fixture["expected"].numpy().astype("<f4").tofile(source)
        fixture["target_ids"].numpy().astype("<u4").tofile(ids)
        fixture["weights"].numpy().astype("<f4").tofile(weights)
        fixture_paths.append(paths)
        commands[f"case_{index}"] = host.prefix + [host.linux(binary), host.linux(args.output),
            *[host.linux(path) for path in paths], str(args.threads), "-1"]
        run_checked(commands[f"case_{index}"], args.output / f"case-{index}.log")
        native = json.loads(native_path.read_text(encoding="utf-8"))
        if (native.get("status") != "adapter_mnn_cpu_executed" or native.get("graphs") != 7 or
                native.get("source_tokens") != fixture["expected"].shape[1] or native.get("target_tokens") != fixture["target_ids"].shape[1] or
                native.get("threads") != args.threads or native.get("requested_backend") != 0 or
                len(native.get("actual_cpu_backends", [])) != 7 or any(value not in (0, 13) for value in native["actual_cpu_backends"])):
            raise ContractError("native Adapter execution boundary mismatch")
        row = {"index": index, "native": native}
        for kind, path, expected_value in (("output", output, fixture["adapter_expected"]), ("context", context, fixture["context_expected"])):
            if path.stat().st_size != expected_value.numel() * 4:
                raise ContractError("native Adapter output byte size mismatch")
            actual = torch.from_numpy(np.fromfile(path, dtype="<f4").reshape(expected_value.shape))
            delta = actual.double() - expected_value.double()
            relative = float(delta.square().sum().sqrt() / expected_value.double().square().sum().sqrt().clamp_min(1e-30))
            maximum = float(delta.abs().max())
            if not bool(torch.isfinite(actual).all()) or relative > 1e-4 or maximum > 1e-2:
                raise ContractError("native Adapter differs from independent ComfyUI condition")
            row[kind] = {"relative_rmse": relative, "max_absolute_error": maximum, "sha256": sha256(path)}
        records.append(row)
        print(json.dumps(row), flush=True)
    failures = []
    base = fixture_paths[0]
    for name, source_data, ids_data, weight_data, threads, stop, code, message in (
        ("source_shape", b"a", base[1].read_bytes(), base[2].read_bytes(), "1", "-1", 1, "adapter probe input size mismatch"),
        ("vocabulary", base[0].read_bytes(), (32128).to_bytes(4, "little"), np.ones(1, dtype="<f4").tobytes(), "1", "-1", 1, "unsupported adapter token ID"),
        ("nonfinite_weight", base[0].read_bytes(), (1).to_bytes(4, "little"), np.array([np.nan], dtype="<f4").tobytes(), "1", "-1", 1, "non-finite adapter weight"),
        ("missing_eos", base[0].read_bytes(), (3).to_bytes(4, "little"), np.ones(1, dtype="<f4").tobytes(), "1", "-1", 1, "adapter requires terminal EOS"),
        ("threads", base[0].read_bytes(), base[1].read_bytes(), base[2].read_bytes(), "0", "-1", 1, "invalid adapter probe configuration"),
        ("cancel_before", base[0].read_bytes(), base[1].read_bytes(), base[2].read_bytes(), "1", "0", 2, "adapter encoding cancelled"),
        ("cancel_layer", base[0].read_bytes(), base[1].read_bytes(), base[2].read_bytes(), "1", "1", 2, "adapter encoding cancelled")):
        paths = [args.output / f"bad-{name}-{suffix}" for suffix in
            ("source.f32", "ids.u32", "weights.f32", "output.f32", "context.f32", "native.json")]
        for path, data in zip(paths[:3], (source_data, ids_data, weight_data)):
            path.write_bytes(data)
        command = host.prefix + [host.linux(binary), host.linux(args.output), *[host.linux(path) for path in paths], threads, stop]
        commands["bad_" + name] = command
        result = subprocess.run(command, capture_output=True, timeout=90)
        (args.output / f"bad-{name}.log").write_bytes(result.stdout + result.stderr)
        if (result.returncode != code or message not in result.stderr.decode("utf-8", errors="replace") or
                any(path.exists() for path in paths[3:])):
            raise ContractError("Adapter rejected/cancelled call published result or failed wrong contract")
        failures.append(name)
    host.verify_unchanged()
    if (hashes != {name: sha256(HERE / name) for name in tracked} or
            any(sha256(Path(path)) != value for path, value in inputs.items()) or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("MNN Adapter source/input/artifact changed during verification")
    report = {"status": "mnn_adapter_native_cpu_verified", "schema_version": 1, "sources": origin["sources"],
        "source_sha256": hashes, "input_sha256": {**inputs, **host.inputs}, "artifacts": artifacts,
        "commands": commands, "records": records, "rejected_or_cancelled_cases": failures,
        "probe_sha256": sha256(binary), "gelu": "erf_exact", "device_executed": False,
        "limits": ["Linux x86_64 CPU execution; Android runtime and actual process peak memory remain unverified.",
                   "Tested token lengths recorded per case; only fixed FP32 CPU backend, no silent device fallback."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "cases": len(records), "rejected": len(failures)}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
