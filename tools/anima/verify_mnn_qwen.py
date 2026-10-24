"""转换固定 28 层 Qwen ONNX，执行自有 native 文本编码并对照独立 ComfyUI hidden。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import subprocess

from anima_toolchain import ContractError, HERE, run_checked, sha256
from build_mnn_host import MNN_COMMIT


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--qwen", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or not 1 <= args.threads <= 8:
        raise ContractError("requires new output and 1..8 CPU threads")
    tracked = ("verify_mnn_qwen.py", "embedding_storage.h", "mnn_text_encoder.h", "mnn_text_encoder.cpp", "mnn_text_probe.cpp",
               "build_mnn_host.py", "anima_toolchain.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    host_path, qwen_path = args.host_build / "report.json", args.qwen / "report.json"
    inputs = {str(path.resolve()): sha256(path) for path in (host_path, qwen_path)}
    host = json.loads(host_path.read_text(encoding="utf-8"))
    qwen = json.loads(qwen_path.read_text(encoding="utf-8"))
    converter, library = args.host_build / "build/MNNConvert", args.host_build / "build/libMNN.a"
    source = args.host_build / "source"
    contract = HERE.parent.parent / "libraries/mnn/CMakeLists.txt"
    if (host.get("status") != "project_mnn_host_converter_built" or host.get("project_declared_commit") != MNN_COMMIT or
            host.get("project_contract_sha256") != sha256(contract) or host.get("tool_sha256") != hashes["build_mnn_host.py"] or
            host.get("source_manifest_sha256") != sha256(args.host_build / "source-manifest.json") or
            host.get("artifact", {}).get("path") != "build/MNNConvert" or
            host["artifact"].get("bytes") != converter.stat().st_size or host["artifact"].get("sha256") != sha256(converter)):
        raise ContractError("MNN host converter provenance mismatch")
    for row in json.loads((args.host_build / "source-manifest.json").read_text(encoding="utf-8")):
        if row["path"].startswith("include/") and sha256(source / row["path"]) != row["sha256"]:
            raise ContractError("MNN public header changed after host build")
    inputs[str(library.resolve())] = sha256(library)
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    expected = {f"qwen-layer-{index:02d}.onnx" for index in range(28)} | {"embedding.bf16", "final-norm.f32", "fixtures.pt"}
    if (qwen.get("status") != "qwen_fp32_and_onnx_verified" or qwen.get("layers_count") != 28 or
            qwen.get("text_encoder") != lock["models"]["text_encoder"] or set(qwen.get("artifacts", {})) != expected or
            qwen.get("input_names") != ["hidden", "bias", "cosine", "sine"] or qwen.get("output_names") != ["next_hidden"] or
            any(sha256(HERE / name) != value for name, value in qwen["source_sha256"].items())):
        raise ContractError("Qwen ONNX source/boundary mismatch")
    for name, row in qwen["artifacts"].items():
        path = args.qwen / name
        if path.stat().st_size != row["bytes"] or sha256(path) != row["sha256"]:
            raise ContractError("Qwen ONNX/fixture/host weight file mismatch")
        inputs[str(path.resolve())] = row["sha256"]
    import numpy as np
    import torch
    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("use the verified ComfyUI reference runtime")
    torch.set_num_threads(args.threads)
    fixtures = torch.load(args.qwen / "fixtures.pt", weights_only=True, map_location="cpu")
    if not 1 <= len(fixtures) <= 32 or len(fixtures) != len(qwen["comparisons"]):
        raise ContractError("invalid Qwen fixture count")
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]
    args.output.mkdir(parents=True)

    def linux(path: Path) -> str:
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        with (args.output / "wslpath.log").open("ab") as stream:
            stream.write(result.stderr)
        if result.returncode:
            raise ContractError("MNN Qwen wslpath failed")
        return result.stdout.decode("utf-8").strip()

    artifacts, commands = {}, {}
    for name in ("embedding.bf16", "final-norm.f32"):
        shutil.copyfile(args.qwen / name, args.output / name)
        if sha256(args.output / name) != qwen["artifacts"][name]["sha256"]:
            raise ContractError("Qwen copied host weight mismatch")
        artifacts[name] = qwen["artifacts"][name]
    for index in range(28):
        name = f"qwen-layer-{index:02d}"
        path = args.output / (name + ".mnn")
        command = prefix + [linux(converter), "-f", "ONNX", "--modelFile", linux(args.qwen / (name + ".onnx")),
            "--MNNModel", linux(path), "--bizCode", "kiyori_anima_qwen", "--optimizeLevel", "1", "--keepInputFormat", "true"]
        commands[name] = command
        run_checked(command, args.output / (name + "-convert.log"))
        if not path.is_file() or not 1024 ** 2 <= path.stat().st_size <= 128 * 1024 ** 2:
            raise ContractError("Qwen MNN layer conversion produced missing/degenerate model")
        artifacts[path.name] = {"bytes": path.stat().st_size, "sha256": sha256(path)}
        print(json.dumps({"converted_layer": index, "bytes": path.stat().st_size}), flush=True)
    binary = args.output / "mnn_text_probe"
    commands["build"] = prefix + ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
        "-I" + linux(source / "include"), linux(HERE / "mnn_text_encoder.cpp"), linux(HERE / "mnn_text_probe.cpp"),
        "-Wl,--whole-archive", linux(library), "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", linux(binary)]
    run_checked(commands["build"], args.output / "build.log")
    records = []
    for index, fixture in enumerate(fixtures):
        raw, output, native_path = [args.output / f"case-{index}-{suffix}" for suffix in ("ids.u32", "hidden.f32", "native.json")]
        ids = fixture["ids"]
        if ids.dtype != torch.int64 or ids.shape[0] != 1 or not 1 <= ids.shape[1] <= 512:
            raise ContractError("invalid Qwen native fixture IDs")
        ids.numpy().astype("<u4").tofile(raw)
        commands[f"case_{index}"] = prefix + [linux(binary), linux(args.output), linux(raw), linux(output), linux(native_path), str(args.threads), "-1"]
        run_checked(commands[f"case_{index}"], args.output / f"case-{index}.log")
        native = json.loads(native_path.read_text(encoding="utf-8"))
        if (native.get("status") != "qwen_mnn_cpu_executed" or native.get("requested_backend") != 0 or native.get("layers") != 28 or
                native.get("tokens") != ids.shape[1] or native.get("threads") != args.threads or
                len(native.get("actual_cpu_backends", [])) != 28 or any(v not in (0, 13) for v in native["actual_cpu_backends"]) or
                output.stat().st_size != ids.shape[1] * 1024 * 4):
            raise ContractError("native Qwen execution boundary mismatch")
        actual = torch.from_numpy(np.fromfile(output, dtype="<f4").reshape(1, ids.shape[1], 1024))
        delta = actual.double() - fixture["expected"].double()
        relative = float(delta.square().mean().sqrt() / fixture["expected"].double().square().mean().sqrt().clamp_min(1e-30))
        maximum = float(delta.abs().max())
        row = {"index": index, "native": native, "relative_rmse": relative, "max_absolute_error": maximum, "output_sha256": sha256(output)}
        records.append(row)
        print(json.dumps(row), flush=True)
        if not bool(torch.isfinite(actual).all()) or relative > 1e-4 or maximum > 1e-2:
            raise ContractError("complete native Qwen differs from independent ComfyUI hidden")
    failures = []
    for name, content, threads, stop, code, message in (
        ("truncated", b"bad", "1", "-1", 1, "Qwen ID file size mismatch"),
        ("vocabulary", (151936).to_bytes(4, "little"), "1", "-1", 1, "unsupported Qwen token ID"),
        ("padding", (151643).to_bytes(4, "little"), "1", "-1", 1, "unsupported Qwen token ID"),
        ("threads", b"bad", "0", "-1", 1, "invalid Qwen CPU threads"),
        ("cancel_before", (10).to_bytes(4, "little"), "1", "0", 2, "Qwen encoding cancelled"),
        ("cancel_layer", (10).to_bytes(4, "little"), "1", "1", 2, "Qwen encoding cancelled")):
        raw, output, native = [args.output / f"bad-{name}-{suffix}" for suffix in ("ids.u32", "hidden.f32", "native.json")]
        raw.write_bytes(content)
        command = prefix + [linux(binary), linux(args.output), linux(raw), linux(output), linux(native), threads, stop]
        commands[f"bad_{name}"] = command
        result = subprocess.run(command, capture_output=True, timeout=60)
        (args.output / f"bad-{name}.log").write_bytes(result.stdout + result.stderr)
        if result.returncode != code or message not in result.stderr.decode("utf-8", errors="replace") or output.exists() or native.exists():
            raise ContractError("Qwen malformed/cancelled call published result or failed wrong contract")
        failures.append(name)
    if hashes != {name: sha256(HERE / name) for name in tracked} or any(sha256(Path(path)) != value for path, value in inputs.items()):
        raise ContractError("MNN Qwen input/source changed during verification")
    if any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items()):
        raise ContractError("MNN Qwen model changed during verification")
    report = {"status": "mnn_qwen_native_cpu_verified", "schema_version": 1, "source_sha256": hashes,
        "input_sha256": inputs, "artifacts": artifacts, "commands": commands, "records": records,
        "rejected_or_cancelled_cases": failures, "probe_sha256": sha256(binary), "device_executed": False,
        "limits": ["Linux x86_64 CPU implementation; not Android execution or actual RSS/phone peak measurement.",
                   "Upstream tokenizer supplies IDs; Android tokenizer and adapter remain separate work.",
                   "Tested lengths recorded per case; dynamic export does not prove all 1..512 lengths."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "records": len(records), "failures": len(failures)}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
