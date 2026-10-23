"""核验固定工程 MNN converter，再转换并执行 512/T=1 CPU VAE；使用参考 Python。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import subprocess
import time

from anima_toolchain import ContractError, HERE, run_checked, sha256
from build_mnn_host import MNN_COMMIT


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--onnx", type=Path, required=True)
    parser.add_argument("--sampling", type=Path, action="append", required=True)
    parser.add_argument("--decoded", type=Path, action="append", required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if (args.output.exists() or not 1 <= args.threads <= 8 or
            not 1 <= len(args.sampling) <= 4 or len(args.sampling) != len(args.decoded)):
        raise ContractError("requires new output, 1..4 paired references and 1..8 threads")
    tracked = ("verify_mnn_vae.py", "mnn_vae_probe.cpp", "build_mnn_host.py", "export_vae_onnx.py",
        "onnx_exact_nearest.py", "onnx_vae_output.py", "anima_toolchain.py", "block_reference.py", "sampling_reference.py",
        "compare_generation.py", "source_lock.json")
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    host_report, onnx_report = args.host_build / "report.json", args.onnx / "report.json"
    inputs = {str(path.resolve()): sha256(path) for path in (host_report, onnx_report)}
    host = json.loads(host_report.read_text(encoding="utf-8"))
    onnx = json.loads(onnx_report.read_text(encoding="utf-8"))
    contract = HERE.parent.parent / "libraries/mnn/CMakeLists.txt"
    converter = args.host_build / "build/MNNConvert"
    source, library = args.host_build / "source", args.host_build / "build/libMNN.a"
    if (host.get("status") != "project_mnn_host_converter_built" or
            host.get("project_declared_commit") != MNN_COMMIT or
            host.get("project_contract_sha256") != sha256(contract) or
            host.get("tool_sha256") != fingerprints["build_mnn_host.py"] or
            host.get("source_manifest_sha256") != sha256(args.host_build / "source-manifest.json") or
            host.get("artifact", {}).get("path") != "build/MNNConvert" or
            host["artifact"].get("bytes") != converter.stat().st_size or
            host["artifact"].get("sha256") != sha256(converter) or not library.is_file()):
        raise ContractError("MNN host build provenance mismatch")
    # 探针链接的静态库与头文件必须仍来自构建时的源副本。
    source_manifest = json.loads((args.host_build / "source-manifest.json").read_text(encoding="utf-8"))
    for row in source_manifest:
        if row["path"].startswith("include/") and sha256(source / row["path"]) != row["sha256"]:
            raise ContractError("MNN copied public header differs from build manifest")
    inputs[str(library.resolve())] = sha256(library)
    model = args.onnx / "vae-512-fp32.onnx"
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    if (onnx.get("status") != "vae_onnx_cpu_verified" or onnx.get("precision") != "fp32" or
            onnx.get("vae_source") != lock["models"]["vae"] or
            onnx.get("input_shape") != [1, 16, 1, 64, 64] or
            onnx.get("output_shape") != [1, 3, 1, 512, 512] or
            onnx.get("artifact", {}).get("file") != model.name or
            onnx["artifact"].get("bytes") != model.stat().st_size or
            onnx["artifact"].get("sha256") != sha256(model) or
            any(sha256(HERE / name) != value for name, value in onnx["source_sha256"].items())):
        raise ContractError("verified ONNX source/artifact mismatch")
    inputs[str(model.resolve())] = sha256(model)
    import numpy as np
    import torch
    from compare_generation import load_decoded
    from sampling_reference import load_sampling_trajectory

    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("use the verified ComfyUI reference runtime")
    torch.set_num_threads(args.threads)
    pairs = []
    for sampling, decoded in zip(args.sampling, args.decoded):
        report, fixture = load_sampling_trajectory(sampling, lock, allow_hybrid_simulation=True)
        load_decoded(decoded, sampling, report, fixture, lock)
        values = torch.load(decoded / "decoded.pt", weights_only=True, map_location="cpu")
        if fixture["vae_latent"].shape != (1, 16, 1, 64, 64):
            raise ContractError("MNN VAE experiment is fixed to 512/T=1")
        pairs.append((sampling, decoded, fixture["vae_latent"], values["raw_decoded"]))
        for path in (sampling / "report.json", decoded / "report.json", decoded / "decoded.pt"):
            inputs[str(path.resolve())] = sha256(path)
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]

    def linux(path: Path) -> str:
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        with (args.output / "wslpath.log").open("ab") as stream:
            stream.write(result.stderr)
        if result.returncode:
            raise ContractError("MNN verifier wslpath failed")
        return result.stdout.decode("utf-8").strip()

    args.output.mkdir(parents=True)
    commands = {}
    commands["help"] = prefix + [linux(converter), "--help"]
    run_checked(commands["help"], args.output / "converter-help.log")
    converted = args.output / "vae-512-fp32.mnn"
    commands["convert"] = prefix + [linux(converter), "-f", "ONNX", "--modelFile", linux(model),
        "--MNNModel", linux(converted), "--bizCode", "kiyori_anima_vae", "--optimizeLevel", "1",
        "--keepInputFormat", "true"]
    started = time.perf_counter()
    run_checked(commands["convert"], args.output / "convert.log")
    conversion_seconds = time.perf_counter() - started
    # 固定解码器约 25M 参数；微小文件可能只是输入节点，不能因 converter 退出 0 放行。
    if not converted.is_file() or not 1024 ** 2 <= converted.stat().st_size <= 256 * 1024 ** 2:
        raise ContractError("MNN conversion did not produce a bounded model")
    binary = args.output / "mnn_vae_probe"
    # 与固定 converter 的 link.txt 一样保留静态注册器；探针不链接转换/Protobuf 依赖。
    commands["build"] = prefix + ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror",
        "-fno-fast-math", "-ffp-contract=off", "-I" + linux(source / "include"),
        linux(HERE / "mnn_vae_probe.cpp"), "-Wl,--whole-archive", linux(library),
        "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", linux(binary)]
    run_checked(commands["build"], args.output / "probe-build.log")
    records = []
    for index, (sampling, decoded, latent, expected) in enumerate(pairs):
        raw, output, report = [args.output / f"case-{index}-{suffix}" for suffix in ("input.f32", "output.f32", "native.json")]
        latent.numpy().astype("<f4").tofile(raw)
        command = prefix + [linux(binary), linux(converted), linux(raw), linux(output), linux(report), str(args.threads)]
        commands[f"case_{index}"] = command
        run_checked(command, args.output / f"case-{index}.log")
        native = json.loads(report.read_text(encoding="utf-8"))
        if (native.get("status") != "mnn_vae_cpu_executed" or native.get("requested_backend") != 0 or
                native.get("backend") not in (0, 13) or
                native.get("threads") != args.threads or output.stat().st_size != 3 * 512 * 512 * 4):
            raise ContractError("MNN CPU execution report/boundary mismatch")
        actual = torch.from_numpy(np.fromfile(output, dtype="<f4").reshape(1, 3, 1, 512, 512))
        if not bool(torch.isfinite(actual).all()):
            raise ContractError("non-finite MNN VAE output")
        delta = actual.double() - expected.double()
        relative = float(delta.square().mean().sqrt() / expected.double().square().mean().sqrt().clamp_min(1e-30))
        maximum = float(delta.abs().max())
        row = {"sampling_report_sha256": sha256(sampling / "report.json"),
            "decoder_report_sha256": sha256(decoded / "report.json"), "relative_rmse": relative,
            "max_absolute_error": maximum, "native": native, "output_sha256": sha256(output)}
        records.append(row)
        print(json.dumps(row), flush=True)
        if relative > 1e-3 or maximum > 1e-2:
            raise ContractError("MNN FP32 VAE differs from independent ComfyUI decode")
    # 错误输入在加载模型前拒绝；保留原始失败日志，不将非零退出本身当成充分证据。
    failures = 0
    for name, content, threads, message in (
            ("truncated", b"bad", "1", "VAE raw input size mismatch"),
            ("nan", np.full(16 * 64 * 64, np.nan, dtype="<f4").tobytes(), "1", "non-finite VAE input"),
            ("threads", b"bad", "0", "invalid CPU threads")):
        raw, out, report = [args.output / f"bad-{name}-{suffix}" for suffix in ("input.f32", "output.f32", "native.json")]
        raw.write_bytes(content)
        command = prefix + [linux(binary), linux(converted), linux(raw), linux(out), linux(report), threads]
        commands[f"bad_{name}"] = command
        result = subprocess.run(command, capture_output=True, timeout=30)
        (args.output / f"bad-{name}.log").write_bytes(result.stdout + result.stderr)
        if result.returncode == 0 or message not in result.stderr.decode("utf-8", errors="replace") or out.exists() or report.exists():
            raise ContractError("MNN probe did not reject malformed input cleanly")
        failures += 1
    if (fingerprints != {name: sha256(HERE / name) for name in tracked} or
            any(sha256(Path(path)) != value for path, value in inputs.items())):
        raise ContractError("MNN verification source/input changed; no final report")
    report = {"status": "mnn_vae_cpu_verified", "schema_version": 1, "source_sha256": fingerprints,
        "input_sha256": inputs, "project_declared_mnn_commit": MNN_COMMIT, "commands": commands,
        "records": records, "failures_rejected": failures, "conversion_seconds": conversion_seconds,
        "artifact": {"file": converted.name, "bytes": converted.stat().st_size, "sha256": sha256(converted)},
        "probe_sha256": sha256(binary), "device_executed": False,
        "limits": ["Linux x86_64 explicit CPU backend only; not Android execution or memory measurement.",
                   "Fixed 512/T=1 FP32 decoder, not complete generation package or quality acceptance."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "records": len(records), "failures_rejected": failures}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
