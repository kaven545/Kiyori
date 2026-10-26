"""完整真实ATXW的有界原生读取验证；全项数值指纹、选项逐字节对照及ASan/UBSan。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import subprocess
import sys

import numpy as np

from anima_toolchain import ContractError, HERE, run_checked, sha256
from harem_containers import read_atxw
from harem_text_contract import TEXT_SOURCE, validate_index


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--weights", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or sys.byteorder != "little":
        raise ContractError("requires new output and little endian host")
    if args.weights.stat().st_size != TEXT_SOURCE["size"] or sha256(args.weights) != TEXT_SOURCE["sha256"]:
        raise ContractError("Harem ATXW source identity mismatch")
    index = read_atxw(args.weights)
    validate_index(index)
    tracked = ("verify_harem_text_weights.py", "harem_text_weights.h", "harem_text_weights.cpp",
               "harem_text_weights_probe.cpp", "embedding_storage.h", "harem_containers.py",
               "harem_text_contract.py", "anima_toolchain.py")
    hashes = {name: sha256(HERE / name) for name in tracked}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]
    commands, artifacts, records = {}, {}, []

    def linux(path):
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError("ATXW WSL path translation failed")
        return result.stdout.decode("utf-8").strip()

    def run(name, tail):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    selected = {"q.norm", "q.0.qn", "q.0.q", "q.27.down", "a.0.ca_kn", "a.0.fc1", "a.5.fc2", "a.out", "a.norm"}
    expected, outputs = {}, {}
    with args.weights.open("rb") as stream:
        for tensor in index.tensors:
            if tensor.name in ("q.embed", "a.embed"):
                rows = []
                for token in (0, 1, 42, tensor.shape[0] - 1, 42):
                    stream.seek(index.payload_offset + tensor.offset + token * 2048)
                    rows.append(np.frombuffer(stream.read(2048), dtype="<f2").astype("<f4").tobytes())
                outputs[tensor.name] = b"".join(rows)
                continue
            stream.seek(index.payload_offset + tensor.offset)
            values = np.frombuffer(stream.read(tensor.size), dtype="<f2").astype("<f4")
            if values.size != tensor.size // 2 or not np.isfinite(values).all():
                raise ContractError("reference ATXW read incomplete or nonfinite")
            bits = values.view("<u4").astype(np.uint64)
            expected[tensor.name] = (values.size, int(bits.sum(dtype=np.uint64)),
                                     int((bits * np.arange(1, bits.size + 1, dtype=np.uint64)).sum(dtype=np.uint64)))
            if tensor.name in selected:
                outputs[tensor.name] = values.tobytes()
    run("compiler", ["g++", "--version"])
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        binary = args.output / ("weights-" + variant)
        directory = args.output / variant
        directory.mkdir()
        run("build-" + variant, ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
            *extra, linux(HERE / "harem_text_weights.cpp"), linux(HERE / "harem_text_weights_probe.cpp"), "-o", linux(binary)])
        artifact(binary)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [linux(binary), linux(args.weights), linux(directory)]
        run("execute-" + variant, launch)
        log = (args.output / ("execute-" + variant + ".log")).read_text(encoding="utf-8", errors="replace")
        match = re.search(r'(\{"status":"harem_text_weights_decoded"[^\n]*\})', log)
        if not match:
            raise ContractError("ATXW test status missing")
        tests = json.loads(match[1])
        if tests != {"status": "harem_text_weights_decoded", "tensors": 426, "rejected": 60, "device_executed": False}:
            raise ContractError("ATXW test coverage mismatch")
        actual = {}
        for row in (directory / "fingerprints.tsv").read_text(encoding="utf-8").splitlines():
            name, *words = row.split("\t")
            if name in actual:
                raise ContractError("duplicate ATXW decoded fingerprint")
            actual[name] = tuple(int(value) for value in words)
        if actual != expected:
            raise ContractError("ATXW numeric fingerprints differ from independent FP16 reference")
        for name, data in outputs.items():
            if (directory / (name + ".f32")).read_bytes() != data:
                raise ContractError("ATXW selected tensor/embedding differs bytewise from independent FP16 reference")
        for path in directory.iterdir():
            artifact(path)
        records.append({"variant": variant, "tests": tests, "numeric_fingerprints_matched": len(actual),
                        "selected_outputs_byte_exact": sorted(outputs)})
        print(json.dumps(records[-1]), flush=True)
    if (args.weights.stat().st_size != TEXT_SOURCE["size"] or sha256(args.weights) != TEXT_SOURCE["sha256"] or
            hashes != {name: sha256(HERE / name) for name in tracked} or sha256(cmake) != cmake_hash or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("ATXW source/artifact changed during verification")
    result = {"schema_version": 1, "status": "harem_text_weights_native_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "weights": TEXT_SOURCE, "numpy_version": np.__version__,
              "records": records, "artifacts": artifacts, "commands": commands, "device_executed": False,
              "limits": ["Noncryptographic numeric fingerprints cover all 426 nonembedding tensors; 11 selected outputs compare bytewise.",
                         "Embedding reads are selected rows; model owner must verify whole-file SHA and hold installation lease.",
                         "Does not execute Qwen, Adapter, Android worker or NPU."]}
    (args.output / "report.json").write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": result["status"], "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
