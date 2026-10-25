"""执行实际 Harem FP16 embedding 与35张MNN图，对照独立FP32参考并检查失败不发布。"""

from __future__ import annotations

import argparse
import importlib.metadata
import json
from pathlib import Path
import shutil
import subprocess
import time

from anima_toolchain import ContractError, HERE, run_checked, sha256
from export_harem_text import REFERENCE_SOURCES, VERSIONS, load_fixtures, reference_inputs
from harem_text_contract import TEXT_SOURCE
from mnn_host_provenance import MnnHost


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--export", dest="export_root", type=Path, required=True)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or not 1 <= args.threads <= 8:
        raise ContractError("requires new output and 1..8 threads")
    if {name: importlib.metadata.version(name) for name in VERSIONS} != VERSIONS:
        raise ContractError("requires pinned Harem export runtime")
    import numpy as np
    import torch
    from harem_text_reference import compare
    torch.set_num_threads(args.threads)
    tracked = (*REFERENCE_SOURCES, "export_harem_text.py", "verify_harem_text_mnn.py",
               "requirements-harem-export-windows.txt", "requirements-reference-windows.txt",
               "embedding_storage.h", "mnn_text_encoder.h", "mnn_text_encoder.cpp", "mnn_text_probe.cpp",
               "mnn_adapter.h", "mnn_adapter.cpp", "mnn_adapter_probe.cpp", "mnn_cpu_graph.h",
               "mnn_cpu_graph.cpp", "mnn_host_provenance.py", "build_mnn_host.py")
    hashes = {name: sha256(HERE / name) for name in tracked}
    export_path = args.export_root / "report.json"
    origin = json.loads(export_path.read_text(encoding="utf-8"))
    qstems = [f"qwen/qwen-layer-{i:02d}" for i in range(28)]
    astems = [f"adapter/adapter-layer-{i:02d}" for i in range(6)] + ["adapter/adapter-final"]
    reference, reference_hashes = reference_inputs(args.export_root / "reference")
    fixtures = load_fixtures(args.export_root / "reference", reference)
    expected = {stem + ".onnx" for stem in qstems + astems} | {
        "qwen/embedding.fp16", "qwen/final-norm.f32", "adapter/embedding.fp16", "reference/report.json"} | {
        f"reference/condition-{i:02d}.pt" for i in range(len(fixtures))}
    export_sources = (*REFERENCE_SOURCES, "export_harem_text.py", "requirements-harem-export-windows.txt",
                      "requirements-reference-windows.txt")
    if (origin.get("status") != "harem_text_onnx_exported" or origin.get("text_source") != TEXT_SOURCE or
            origin.get("versions") != VERSIONS or origin.get("embedding_storage") != "fp16" or
            origin.get("context_tokens") != 256 or set(origin.get("artifacts", {})) != expected or
            origin.get("graphs") != [stem + ".onnx" for stem in qstems + astems] or
            origin.get("source_sha256") != {name: hashes[name] for name in export_sources}):
        raise ContractError("Harem ONNX producer/boundary identity mismatch")
    inputs = {str(export_path.resolve()): sha256(export_path), **reference_hashes}
    for name, row in origin["artifacts"].items():
        path = args.export_root / name
        if path.stat().st_size != row["bytes"] or sha256(path) != row["sha256"]:
            raise ContractError("Harem export artifact identity mismatch")
        inputs[str(path.resolve())] = row["sha256"]
    args.output.mkdir(parents=True)
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    artifacts, commands, records, failures = {}, {}, [], []
    started = time.perf_counter()

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    def run(name, tail):
        commands[name] = host.prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    for kind, stems in (("qwen", qstems), ("adapter", astems)):
        (args.output / kind).mkdir()
        for name in (["embedding.fp16", "final-norm.f32"] if kind == "qwen" else ["embedding.fp16"]):
            path = args.output / kind / name
            shutil.copyfile(args.export_root / kind / name, path)
            if sha256(path) != origin["artifacts"][kind + "/" + name]["sha256"]:
                raise ContractError("Harem copied embedding/norm mismatch")
            artifact(path)
        for stem in stems:
            path = args.output / (stem + ".mnn")
            command = [host.linux(host.converter), "-f", "ONNX", "--modelFile",
                       host.linux(args.export_root / (stem + ".onnx")), "--MNNModel", host.linux(path),
                       "--bizCode", "kiyori_anima_harem_text", "--optimizeLevel", "1", "--keepInputFormat", "true"]
            if kind == "adapter":
                command += ["--useGeluApproximation", "0"]
            run("convert-" + Path(stem).name, command)
            if not path.is_file() or not 1024 ** 2 <= path.stat().st_size <= 128 * 1024 ** 2:
                raise ContractError("Harem converter produced missing/degenerate model")
            artifact(path)
            print(json.dumps({"converted": stem, "bytes": path.stat().st_size}), flush=True)
        sources = (["mnn_text_encoder.cpp", "mnn_text_probe.cpp"] if kind == "qwen" else
                   ["mnn_cpu_graph.cpp", "mnn_adapter.cpp", "mnn_adapter_probe.cpp"])
        binary = args.output / ("probe-" + kind)
        run("build-" + kind, ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror",
            "-fno-fast-math", "-ffp-contract=off", "-I" + host.linux(host.source / "include"),
            *[host.linux(HERE / name) for name in sources], "-Wl,--whole-archive", host.linux(host.library),
            "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", host.linux(binary)])
        artifact(binary)

    def checked_report(path, kind, source_tokens, target_tokens=0):
        value = json.loads(path.read_text(encoding="utf-8"))
        count = 28 if kind == "qwen" else 7
        if (value.get("status") != ("qwen_mnn_cpu_executed" if kind == "qwen" else "adapter_mnn_cpu_executed") or
                value.get("requested_backend") != 0 or value.get("embedding_storage") != "fp16" or
                value.get("threads") != args.threads or value.get("device_executed") is not False or
                value.get("layers" if kind == "qwen" else "graphs") != count or
                value.get("tokens" if kind == "qwen" else "source_tokens") != source_tokens or
                len(value.get("actual_cpu_backends", [])) != count or
                any(item not in (0, 13) for item in value["actual_cpu_backends"]) or
                (kind == "adapter" and (value.get("target_tokens") != target_tokens or value.get("context_tokens") != 256))):
            raise ContractError("Harem native execution boundary mismatch")
        return value

    def read_compare(path, expected_value):
        if path.stat().st_size != expected_value.numel() * 4:
            raise ContractError("Harem native output byte size mismatch")
        actual = torch.from_numpy(np.fromfile(path, dtype="<f4").reshape(expected_value.shape))
        result = compare(actual, expected_value, 1e-4)
        return {**result, "sha256": sha256(path)}

    for index, fixture in enumerate(fixtures):
        base = args.output / f"case-{index}"
        ids, hidden, report = [Path(str(base) + suffix) for suffix in ("-qwen.u32", "-hidden.f32", "-qwen.json")]
        fixture["qwen_ids"].numpy().astype("<u4").tofile(ids)
        qcommand = [host.linux(args.output / "probe-qwen"), host.linux(args.output / "qwen"),
                    *[host.linux(path) for path in (ids, hidden, report)], str(args.threads), "-1", "fp16",
                    host.linux(args.output / "qwen/embedding.fp16")]
        run(f"qwen-case-{index}", qcommand)
        row = {"index": index, "qwen": {"native": checked_report(report, "qwen", fixture["qwen_ids"].shape[1]),
                                       **read_compare(hidden, fixture["qwen_hidden"])}}
        tids, weights, independent = [Path(str(base) + suffix) for suffix in ("-t5.u32", "-weights.f32", "-reference-hidden.f32")]
        fixture["t5_ids"].numpy().astype("<u4").tofile(tids)
        fixture["t5_weights"].numpy().astype("<f4").tofile(weights)
        fixture["qwen_hidden"].numpy().astype("<f4").tofile(independent)
        for mode, source in (("isolated", independent), ("end_to_end", hidden)):
            paths = [Path(str(base) + f"-{mode}-{suffix}") for suffix in ("output.f32", "context.f32", "native.json")]
            acommand = [host.linux(args.output / "probe-adapter"), host.linux(args.output / "adapter"),
                        *[host.linux(path) for path in (source, tids, weights, *paths)], str(args.threads), "-1",
                        "fp16", host.linux(args.output / "adapter/embedding.fp16"), "256"]
            run(f"adapter-{index}-{mode}", acommand)
            native = checked_report(paths[2], "adapter", fixture["qwen_ids"].shape[1], fixture["t5_ids"].shape[1])
            row[mode] = {"native": native, "output": read_compare(paths[0], fixture["adapter_output"]),
                         "context": read_compare(paths[1], fixture["context"])}
            padding = np.fromfile(paths[1], dtype="<f4").reshape(256, 1024)[fixture["t5_ids"].shape[1]:]
            if np.count_nonzero(padding):
                raise ContractError("Harem native context padding is not exactly zero")
        records.append(row)
        print(json.dumps(row), flush=True)
    # 使用真实转换图验证取消，禁止只测试预先返回的mock路径。
    for kind, command, output_indices, stop_index, message in (
            ("qwen", qcommand, (3, 4), 6, "Qwen encoding cancelled"),
            ("adapter", acommand, (5, 6, 7), 9, "adapter encoding cancelled")):
        for stop in ("0", "1"):
            command = list(command)
            destinations = []
            for output_index in output_indices:
                path = args.output / f"cancel-{kind}-{stop}-{output_index}"
                command[output_index] = host.linux(path)
                destinations.append(path)
            command[stop_index] = stop
            name = f"cancel-{kind}-{stop}"
            commands[name] = host.prefix + command
            result = subprocess.run(commands[name], capture_output=True, timeout=90)
            (args.output / (name + ".log")).write_bytes(result.stdout + result.stderr)
            if result.returncode != 2 or message not in result.stderr.decode("utf-8", errors="replace") or any(path.exists() for path in destinations):
                raise ContractError("Harem cancellation published output or failed wrong contract")
            failures.append(name)
    # 错误路径在同一真实执行入口检查，输出路径每次独立，避免残留文件掩盖部分发布。
    invalid = [
        ("qwen_truncated_ids", qcommand, {2: b"bad"}, (3, 4), "Qwen ID file size mismatch"),
        ("qwen_vocabulary", qcommand, {2: (151936).to_bytes(4, "little")}, (3, 4), "unsupported Qwen token ID"),
        ("qwen_padding", qcommand, {2: (151643).to_bytes(4, "little")}, (3, 4), "unsupported Qwen token ID"),
        ("qwen_embedding_size", qcommand, {8: b"bad"}, (3, 4), "Qwen host weight size mismatch"),
        ("adapter_vocabulary", acommand, {3: (32128).to_bytes(4, "little"), 4: np.ones(1, dtype="<f4").tobytes()},
         (5, 6, 7), "unsupported adapter token ID"),
        ("adapter_missing_eos", acommand, {3: (3).to_bytes(4, "little"), 4: np.ones(1, dtype="<f4").tobytes()},
         (5, 6, 7), "adapter requires terminal EOS"),
        ("adapter_nonfinite_weight", acommand,
         {3: (1).to_bytes(4, "little"), 4: np.array([np.nan], dtype="<f4").tobytes()},
         (5, 6, 7), "non-finite adapter weight"),
        ("adapter_context_overflow", acommand,
         {3: np.ones(257, dtype="<u4").tobytes(), 4: np.ones(257, dtype="<f4").tobytes()},
         (5, 6, 7), "invalid adapter input lengths or threads"),
        ("adapter_embedding_size", acommand, {11: b"bad"}, (5, 6, 7), "adapter embedding size mismatch"),
    ]
    for name, base_command, mutations, output_indices, message in invalid:
        command = list(base_command)
        for index, content in mutations.items():
            path = args.output / f"bad-{name}-input-{index}"
            path.write_bytes(content)
            command[index] = host.linux(path)
        destinations = []
        for index in output_indices:
            path = args.output / f"bad-{name}-output-{index}"
            command[index] = host.linux(path)
            destinations.append(path)
        commands[name] = host.prefix + command
        result = subprocess.run(commands[name], capture_output=True, timeout=90)
        (args.output / (name + ".log")).write_bytes(result.stdout + result.stderr)
        if result.returncode != 1 or message not in result.stderr.decode("utf-8", errors="replace") or any(path.exists() for path in destinations):
            raise ContractError("Harem invalid input published output or failed wrong contract: " + name)
        failures.append(name)
    host.verify_unchanged()
    if (hashes != {name: sha256(HERE / name) for name in tracked} or
            any(sha256(Path(path)) != value for path, value in inputs.items()) or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("Harem MNN verification inputs/source/artifact changed")
    report = {"schema_version": 1, "status": "harem_text_mnn_native_cpu_verified", "text_source": TEXT_SOURCE,
              "source_sha256": hashes, "input_sha256": {**inputs, **host.inputs}, "artifacts": artifacts,
              "commands": commands, "records": records, "rejected_or_cancelled_cases": failures,
              "embedding_storage": "fp16", "context_tokens": 256, "versions": VERSIONS,
              "host_seconds": time.perf_counter() - started, "device_executed": False,
              "limits": ["Linux x86_64 CPU text execution, not Android execution or NPU denoising.",
                         "Real recorded token lengths only; dynamic dimensions do not prove every possible length.",
                         "No Harem Android install manifest, 1MP image or phone performance acceptance."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "cases": len(records), "rejected_or_cancelled": len(failures)}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
