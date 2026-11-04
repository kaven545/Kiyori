"""穷举 16 位 embedding 解码并对真实旧 MNN 模型回归 BF16/FP16、512/256 合同。"""

from __future__ import annotations

import argparse
import ctypes
import json
from pathlib import Path
import struct
import subprocess
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, run_checked, sha256
from harem_text_reference import compare
from mnn_host_provenance import MnnHost


def raw_tensor(value: torch.Tensor) -> bytes:
    if value.device.type != "cpu":
        raise ContractError("raw storage requires CPU tensor")
    value = value.contiguous()
    return ctypes.string_at(value.data_ptr(), value.numel() * value.element_size())


def verify_models(root: Path, fixture: Path, kind: str) -> dict[str, str]:
    report = json.loads((root / "report.json").read_text(encoding="utf-8"))
    expected_status = f"mnn_{kind}_native_cpu_verified"
    if report.get("status") != expected_status or report.get("device_executed") is not False:
        raise ContractError("MNN storage regression requires verified host models")
    fixture_key = str(fixture.resolve())
    if report.get("input_sha256", {}).get(fixture_key) != sha256(fixture):
        raise ContractError("MNN storage regression fixture identity mismatch")
    names = ({f"qwen-layer-{index:02d}.mnn" for index in range(28)} | {"embedding.bf16", "final-norm.f32"}
             if kind == "qwen" else {f"adapter-layer-{index:02d}.mnn" for index in range(6)} |
             {"embedding.bf16", "adapter-final.mnn"})
    if set(report.get("artifacts", {})) != names:
        raise ContractError("MNN storage regression model inventory mismatch")
    inputs = {str((root / "report.json").resolve()): sha256(root / "report.json"), fixture_key: sha256(fixture)}
    for name in sorted(names):
        path, metadata = root / name, report["artifacts"][name]
        if path.stat().st_size != metadata["bytes"] or sha256(path) != metadata["sha256"]:
            raise ContractError("MNN storage regression artifact identity mismatch")
        inputs[str(path.resolve())] = metadata["sha256"]
    return inputs


def convert_embedding(source: Path, target: Path) -> dict:
    maximum = 0.0
    with source.open("rb") as stream, target.open("xb") as output:
        while raw := stream.read(2 * 1024 ** 2):
            value = torch.frombuffer(bytearray(raw), dtype=torch.bfloat16).float()
            converted = value.half()
            if not bool(torch.isfinite(value).all()) or not bool(torch.isfinite(converted).all()):
                raise ContractError("embedding conversion contains non-finite values")
            maximum = max(maximum, float((value - converted.float()).abs().max()))
            output.write(raw_tensor(converted))
    return {"bytes": target.stat().st_size, "sha256": sha256(target), "max_conversion_error": maximum}


def read_output(path: Path, expected: torch.Tensor) -> torch.Tensor:
    if path.stat().st_size != expected.numel() * 4:
        raise ContractError("native text storage output size mismatch")
    return torch.frombuffer(bytearray(path.read_bytes()), dtype=torch.float32).reshape(expected.shape)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--qwen-root", type=Path, required=True)
    parser.add_argument("--adapter-root", type=Path, required=True)
    parser.add_argument("--qwen-fixtures", type=Path, required=True)
    parser.add_argument("--adapter-fixtures", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or sys.byteorder != "little" or args.output.exists():
        raise ContractError("requires pinned little-endian CPU reference and new output directory")
    torch.set_num_threads(8)
    tracked = ("verify_text_storage.py", "embedding_storage.h", "embedding_storage_test.cpp", "mnn_text_encoder.h",
               "mnn_text_encoder.cpp", "mnn_text_probe.cpp", "mnn_adapter.h", "mnn_adapter.cpp", "mnn_adapter_probe.cpp",
               "mnn_cpu_graph.h", "mnn_cpu_graph.cpp", "mnn_host_provenance.py", "harem_text_reference.py",
               "build_mnn_host.py", "anima_toolchain.py")
    hashes = {name: sha256(HERE / name) for name in tracked}
    inputs = {**verify_models(args.qwen_root, args.qwen_fixtures, "qwen"),
              **verify_models(args.adapter_root, args.adapter_fixtures, "adapter")}
    qwen_fixtures = torch.load(args.qwen_fixtures, map_location="cpu", weights_only=True)
    adapter_fixtures = torch.load(args.adapter_fixtures, map_location="cpu", weights_only=True)
    if not 1 <= len(qwen_fixtures) <= 32 or not 1 <= len(adapter_fixtures) <= 32:
        raise ContractError("requires bounded nonempty MNN fixture lists")
    args.output.mkdir(parents=True)
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    commands, converted, records = {}, {}, []
    flags = ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off"]
    binaries = {}
    for kind, sources in (("embedding_storage_test", ("embedding_storage_test.cpp",)),
                          ("qwen", ("mnn_text_encoder.cpp", "mnn_text_probe.cpp")),
                          ("adapter", ("mnn_cpu_graph.cpp", "mnn_adapter.cpp", "mnn_adapter_probe.cpp"))):
        binary = args.output / kind
        command = host.prefix + flags + ["-I" + host.linux(host.source / "include")]
        command += [host.linux(HERE / name) for name in sources]
        if kind != "embedding_storage_test":
            command += ["-Wl,--whole-archive", host.linux(host.library), "-Wl,--no-whole-archive", "-pthread", "-ldl"]
        command += ["-o", host.linux(binary)]
        commands["build_" + kind] = command
        run_checked(command, args.output / f"build-{kind}.log")
        binaries[kind] = binary
    commands["decode"] = host.prefix + [host.linux(binaries["embedding_storage_test"]), host.linux(args.output / "decode.json")]
    run_checked(commands["decode"], args.output / "decode.log")
    decode = json.loads((args.output / "decode.json").read_text(encoding="utf-8"))
    if decode != {"finite_words": 128768, "nonfinite_words_rejected": 2304, "unknown_storage_rejected": True, "device_executed": False}:
        raise ContractError("embedding storage exhaustive coverage mismatch")
    for kind, root, fixtures in (("qwen", args.qwen_root, qwen_fixtures), ("adapter", args.adapter_root, adapter_fixtures)):
        embedding = args.output / f"{kind}-embedding.fp16"
        converted[embedding.name] = convert_embedding(root / "embedding.bf16", embedding)
        for index, fixture in enumerate(fixtures):
            ids = fixture["ids"] if kind == "qwen" else fixture["target_ids"]
            ids_path = args.output / f"{kind}-{index}-ids.u32"
            ids_path.write_bytes(struct.pack("<" + "I" * ids.numel(), *ids.flatten().tolist()))
            if kind == "adapter":
                source, weights = args.output / f"adapter-{index}-source.f32", args.output / f"adapter-{index}-weights.f32"
                source.write_bytes(raw_tensor(fixture["expected"]))
                weights.write_bytes(raw_tensor(fixture["weights"]))
            for storage in ("bf16", "fp16"):
                stem = f"{kind}-{index}-{storage}"
                output, native_path = args.output / (stem + ".f32"), args.output / (stem + ".json")
                base = host.prefix + [host.linux(binaries[kind]), host.linux(root)]
                if kind == "qwen":
                    command = base + [host.linux(ids_path), host.linux(output), host.linux(native_path), "8", "-1"]
                    if storage == "fp16":
                        command += ["fp16", host.linux(embedding)]
                    expected = fixture["expected"]
                else:
                    context = args.output / (stem + "-context.f32")
                    command = base + [host.linux(path) for path in (source, ids_path, weights, output, context, native_path)] + ["8", "-1"]
                    if storage == "fp16":
                        command += ["fp16", host.linux(embedding), "256"]
                    expected = fixture["adapter_expected"]
                commands[stem] = command
                run_checked(command, args.output / (stem + ".log"))
                native = json.loads(native_path.read_text(encoding="utf-8"))
                backends = native.get("actual_cpu_backends", [])
                graphs = 28 if kind == "qwen" else 7
                if (native.get("status") != f"{kind}_mnn_cpu_executed" or native.get("embedding_storage") != storage or
                        native.get("device_executed") is not False or native.get("requested_backend") != 0 or
                        len(backends) != graphs or any(backend not in (0, 13) for backend in backends)):
                    raise ContractError("native storage execution boundary mismatch")
                row = {"kind": kind, "index": index, "storage": storage,
                       "output": compare(read_output(output, expected), expected, 1e-4), "native": native}
                if kind == "adapter":
                    count = 256 if storage == "fp16" else 512
                    if native.get("context_tokens") != count or ids.numel() > count:
                        raise ContractError("native storage context boundary mismatch")
                    expected_context = fixture["context_expected"][:, :count]
                    actual_context = read_output(context, expected_context)
                    row["context"] = compare(actual_context, expected_context, 1e-4)
                    if bool(actual_context[:, ids.numel():].count_nonzero()):
                        raise ContractError("native storage padding is not zero")
                records.append(row)
                print(json.dumps({"case": stem, "output": row["output"]}), flush=True)
    # 失败必须在发布输出前终止，包括格式、超长 context、损坏 embedding 和中途取消。
    failures = []
    for name, kind, tail, marker, code in (
        ("unknown_storage", "adapter", ["int16", host.linux(args.output / "adapter-embedding.fp16"), "256"], "unsupported embedding storage", 1),
        ("unknown_context", "adapter", ["fp16", host.linux(args.output / "adapter-embedding.fp16"), "257"], "unsupported adapter context length", 1),
        ("cancel_qwen", "qwen", [], "Qwen encoding cancelled", 2),
        ("cancel_adapter", "adapter", [], "adapter encoding cancelled", 2),
        ("long_target", "adapter", ["fp16", host.linux(args.output / "adapter-embedding.fp16"), "256"], "invalid adapter input lengths", 1),
    ):
        output, native = args.output / f"bad-{name}.f32", args.output / f"bad-{name}.json"
        if kind == "qwen":
            command = host.prefix + [host.linux(binaries[kind]), host.linux(args.qwen_root),
                host.linux(args.output / "qwen-0-ids.u32"), host.linux(output), host.linux(native), "8", "1"]
            outputs = [output, native]
        else:
            ids_path, weights_path = args.output / "adapter-0-ids.u32", args.output / "adapter-0-weights.f32"
            if name == "long_target":
                ids_path, weights_path = args.output / "long-ids.u32", args.output / "long-weights.f32"
                ids_path.write_bytes(struct.pack("<257I", *([10] * 256 + [1])))
                weights_path.write_bytes(struct.pack("<257f", *([1.0] * 257)))
            context = args.output / f"bad-{name}-context.f32"
            command = host.prefix + [host.linux(binaries[kind]), host.linux(args.adapter_root),
                *[host.linux(path) for path in (args.output / "adapter-0-source.f32", ids_path, weights_path, output, context, native)],
                "8", "1" if name == "cancel_adapter" else "-1"] + tail
            outputs = [output, context, native]
        commands[name] = command
        result = subprocess.run(command, capture_output=True, timeout=120)
        (args.output / f"bad-{name}.log").write_bytes(result.stdout + result.stderr)
        if result.returncode != code or marker not in result.stderr.decode("utf-8", errors="replace") or any(path.exists() for path in outputs):
            raise ContractError("native text storage failure/cancellation published output or returned wrong error")
        failures.append(name)
    host.verify_unchanged()
    if (hashes != {name: sha256(HERE / name) for name in tracked} or
            any(sha256(Path(path)) != digest for path, digest in inputs.items()) or
            any(sha256(args.output / name) != metadata["sha256"] for name, metadata in converted.items())):
        raise ContractError("native storage verification source/input/artifact changed")
    report = {"schema_version": 1, "status": "native_text_storage_verified", "source_sha256": hashes,
              "input_sha256": {**inputs, **host.inputs}, "converted_embeddings": converted, "decode": decode,
              "cases": records, "failures_rejected": failures, "commands": commands,
              "binary_sha256": {kind: sha256(path) for kind, path in binaries.items()}, "device_executed": False,
              "limits": ["Linux x86_64 MNN CPU regression of previously verified official model graphs.",
                         "FP16 embedding/storage and 256 context only; these graphs do not contain Harem Adapter weights.",
                         "No Android, NPU or end-to-end generation evidence."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "cases": len(records), "decode": decode, "failures": failures}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
