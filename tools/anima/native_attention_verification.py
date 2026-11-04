"""独立验证 FP32 Q/K RMSNorm、RoPE 与布局；不执行 NPU 或完整模型。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import struct
import time

import torch
from torch.nn import functional as F

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, NeuronHostCompiler, host_elf_dependencies, sha256
from block_reference import rotate_split_half
from native_host_verification import metrics, read_output
from neuron_graph import write_tensor_storage


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or args.output.exists():
        raise ContractError("attention verification requires pinned torch and a new output directory")
    torch.set_num_threads(2)
    torch.use_deterministic_algorithms(True)
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    tracked = ("attention_host_kernels.h", "attention_host_kernels.cpp", "attention_host_math.cpp",
               "attention_host_kernels_test.cpp", "native_attention_verification.py", "block_reference.py",
               "neuron_graph.py", "native_host_verification.py", "anima_toolchain.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    binary, build = compiler.build("attention_host_math.cpp", extra_sources=("attention_host_kernels.cpp",), link_neuron=False)
    api = args.output / "api"
    api.mkdir()
    api_compiler = NeuronHostCompiler(args.sdk, api, args.wsl_distribution, lock)
    api_binary, api_build = api_compiler.build("attention_host_kernels_test.cpp",
        extra_sources=("attention_host_kernels.cpp",), link_neuron=False)
    api_execute = api_compiler.execute(api_binary, [api_compiler.path(api / "report.json")])
    api_report = json.loads((api / "report.json").read_text())
    if api_report != {"valid_cases": 3, "invalid_calls_rejected": 16}:
        raise ContractError("attention API tests did not complete every required case")
    generator = torch.Generator().manual_seed(74)
    records, commands = [], []
    with torch.inference_mode():
        for label, kind, query_rows, key_rows in (("self-small", 0, 8, 8), ("self-512-grid", 0, 1024, 1024),
                                                 ("cross-padded", 1, 4, 512), ("self-zero", 0, 2, 2)):
            query = torch.randn(1, query_rows, 16, 128, generator=generator) * 200
            key = torch.randn(1, key_rows, 16, 128, generator=generator) * 200
            if kind == 1:
                key[:, 128:] = 0
            if label == "self-zero":
                query.zero_()
                key.zero_()
            query_norm, key_norm = torch.linspace(-3, 3, 128), torch.linspace(.1, 2.3, 128)
            angle = torch.linspace(-3, 3, query_rows * 64).reshape(1, query_rows, 1, 64)
            cosine, sine = (angle.cos(), angle.sin()) if kind == 0 else (torch.empty(0), torch.empty(0))
            expected_q = F.rms_norm(query, (128,), query_norm, eps=1e-6)
            expected_k = F.rms_norm(key, (128,), key_norm, eps=1e-6)
            if kind == 0:
                expected_q = rotate_split_half(expected_q, cosine, sine)
                expected_k = rotate_split_half(expected_k, cosine, sine)
            expected_q, expected_k = expected_q.permute(0, 2, 1, 3), expected_k.permute(0, 2, 1, 3)
            source, destination = args.output / f"{label}-input.bin", args.output / f"{label}-output.bin"
            with source.open("xb") as stream:
                stream.write(b"ANIMAQ01" + struct.pack("<3I", kind, query_rows, key_rows))
                for value in (query, key, query_norm, key_norm, cosine, sine):
                    if value.numel():
                        write_tensor_storage(stream, value)
            started = time.perf_counter()
            commands.append(compiler.execute(binary, [compiler.path(source), compiler.path(destination)], f"{label}.log"))
            seconds = time.perf_counter() - started
            flat = read_output(destination, query.numel() + key.numel())
            actual_q = flat[:query.numel()].reshape(expected_q.shape)
            actual_k = flat[query.numel():].reshape(expected_k.shape)
            torch.testing.assert_close(actual_q, expected_q, atol=1e-5, rtol=3e-6)
            torch.testing.assert_close(actual_k, expected_k, atol=1e-5, rtol=3e-6)
            errors = {"query": metrics(actual_q, expected_q), "key": metrics(actual_k, expected_k)}
            if max(row["relative_rmse"] for row in errors.values()) > 2e-6:
                raise ContractError("attention host output diverges from independent torch normalization")
            records.append({"label": label, "query_rows": query_rows, "key_rows": key_rows, "errors": errors,
                "naive_fp16_query_squares_nonfinite": int((~torch.isfinite(query.half().square())).count_nonzero()),
                "host_command_seconds": seconds, "input_sha256": sha256(source), "output_sha256": sha256(destination)})
    valid = source.read_bytes()
    nonfinite = bytearray(valid)
    struct.pack_into("<f", nonfinite, 20, float("nan"))
    rejected = []
    for label, raw in (("magic", b"INVALID!" + valid[8:]), ("truncated", valid[:-4]),
                       ("trailing", valid + b"x"), ("nonfinite", nonfinite)):
        source, destination = args.output / f"bad-{label}.bin", args.output / f"bad-{label}-output.bin"
        source.write_bytes(raw)
        try:
            compiler.execute(binary, [compiler.path(source), compiler.path(destination)], f"bad-{label}.log")
        except ContractError:
            if destination.exists():
                raise ContractError("invalid attention fixture produced an output")
            rejected.append(label)
        else:
            raise ContractError("invalid attention fixture was accepted")
    dependencies = host_elf_dependencies((args.output / "attention_host_math").read_bytes())
    if any("neuron" in name.lower() for name in dependencies) or hashes != {name: sha256(HERE / name) for name in tracked}:
        raise ContractError("attention source or dependency contract changed")
    report = {"schema_version": 1, "status": "native_attention_host_verified", "source_sha256": hashes,
        "records": records, "api_tests": api_report, "invalid_files_rejected": rejected,
        "commands": {"build": build, "execute": commands, "api_build": api_build, "api_execute": api_execute},
        "elf_dependencies": dependencies, "device_executed": False,
        "limits": ["Synthetic inputs; not a complete model or NPU execution.",
                   "Naive FP16 square overflow demonstrates a precision risk, not actual compiler fusion or device behavior.",
                   "This kernel is not yet connected to a revised NPU partition."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "cases": len(records), "api_tests": api_report}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
