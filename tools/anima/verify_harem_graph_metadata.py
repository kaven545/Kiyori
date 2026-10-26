"""原生有界NPUG stub解析与独立Python完整结构/IO参考对照，不执行模型。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import struct
import sys

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, run_checked, sha256
from harem_1mp_contract import SOURCE, audit
from harem_containers import ContainerError, read_npug


def fixture_bytes() -> tuple[bytes, dict]:
    raw, positions = bytearray(b"NPUG" + struct.pack("<II", 1, 3)), {}
    for index, kind in enumerate((0, 1, 3)):
        positions[f"operand{index}"] = len(raw)
        raw.extend(struct.pack("<BBBBI fi QQ", kind, 2, 0, 1, 1, 0., 0, 0, 4 if kind == 1 else 0))
    positions["operations"] = len(raw)
    raw.extend(struct.pack("<IIIIIIII", 1, 0, 2, 0, 1, 1, 2, 1))
    # 最后一个1为外部输入数量；随后input0、output数量1、output2。
    raw.extend(struct.pack("<III", 0, 1, 2))
    return bytes(raw), positions


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("metadata verification requires new output")
    metadata = audit(args.assets)
    tracked = {name: HERE / name for name in ("verify_harem_graph_metadata.py", "harem_graph_metadata.cpp",
        "harem_graph_metadata.h", "harem_graph_metadata_probe.cpp", "harem_host_kernels.cpp", "harem_host_kernels.h",
        "flow_host_kernels.cpp", "flow_host_kernels.h", "performance_counters.h", "host_parallel.h", "harem_1mp_source.json")}
    for module in tuple(sys.modules.values()):
        path = getattr(module, "__file__", None)
        if path and Path(path).resolve().parent == HERE.resolve() and Path(path).suffix == ".py":
            tracked[Path(path).name] = Path(path)
    hashes = {name: sha256(path) for name, path in tracked.items()}
    args.output.mkdir(parents=True)
    fixture = args.output / "fixture"
    fixture.mkdir()
    invalid = fixture / "invalid"
    invalid.mkdir()
    manifest = json.loads(SOURCE.read_bytes())
    for row in manifest["files"]:
        if not row["path"].startswith("aot/stub/"):
            continue
        graph = read_npug(args.assets / Path(row["path"]).name, stub_only=True)
        data = bytearray()
        for indices in (graph.inputs, graph.outputs):
            data.extend(struct.pack("<I", len(indices)))
            for index in indices:
                operand = graph.operands[index]
                data.extend(struct.pack("<I", len(operand.shape)))
                data.extend(struct.pack("<" + "I" * len(operand.shape), *operand.shape))
                data.extend(struct.pack("<IIif", operand.storage, operand.quantization, operand.zero_point, operand.scale))
        (fixture / (Path(row["path"]).stem + ".io")).write_bytes(data)
    raw, offsets = fixture_bytes()
    (fixture / "valid.npug").write_bytes(raw)
    read_npug(fixture / "valid.npug", stub_only=True)
    malformed = [raw[:count] for count in (1, 4, 8, 11, 20, 45, len(raw) - 1)] + [raw + b"x"]

    def change(offset, fmt, value):
        bad = bytearray(raw)
        struct.pack_into("<" + fmt, bad, offset, value)
        malformed.append(bytes(bad))

    for offset, fmt, value in ((0, "I", 0), (4, "I", 2), (8, "I", 0), (8, "I", 50001)):
        change(offset, fmt, value)
    first, constant, last, op = (offsets[key] for key in ("operand0", "operand1", "operand2", "operations"))
    for offset, fmt, value in ((first, "B", 4), (first + 1, "B", 5), (first + 2, "B", 3),
        (first + 3, "B", 9), (first + 4, "I", 0), (first + 4, "I", 1000001),
        (first + 8, "f", float("nan")), (first + 8, "f", 1.), (first + 12, "i", 1),
        (first + 16, "Q", 1), (first + 24, "Q", 4), (constant + 16, "Q", 2**64 - 1),
        (constant + 24, "Q", 8), (op, "I", 0), (op, "I", 100001), (op + 4, "I", 65536),
        (op + 8, "I", 0), (op + 8, "I", 257), (op + 12, "I", 2), (op + 12, "I", 3),
        (op + 20, "I", 0), (op + 24, "I", 0), (op + 24, "I", 1), (op + 24, "I", 3),
        (op + 28, "I", 2), (op + 32, "I", 1), (op + 36, "I", 0), (op + 40, "I", 0),
        (last, "B", 2)):
        change(offset, fmt, value)
    # 无效channel量化、INT16对称尺度/零点；保持其余布局可解析。
    for quant, storage, scale, zero in ((1, 1, 0., 0), (1, 1, -1., 0), (1, 1, float("inf"), 0),
                                      (1, 1, 1., 1), (1, 2, 1., 0), (2, 0, 0., 0)):
        bad = bytearray(raw)
        struct.pack_into("<BB", bad, first + 1, storage, quant)
        struct.pack_into("<fi", bad, first + 8, scale, zero)
        malformed.append(bytes(bad))
    for index, bad in enumerate(malformed):
        path = invalid / f"bad-{index:03}.npug"
        path.write_bytes(bad)
        try:
            read_npug(path, stub_only=True)
        except ContainerError:
            pass
        else:
            raise ContractError(f"malformed fixture {index} is valid in independent parser")
    lock = json.loads((HERE / "source_lock.json").read_bytes())
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    commands, records = {}, []
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        binary = args.output / ("metadata-" + variant)
        commands[variant] = compiler.prefix + ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror",
            "-fno-fast-math", "-ffp-contract=off", *extra, *[compiler.path(HERE / name) for name in
            ("harem_graph_metadata.cpp", "harem_host_kernels.cpp", "flow_host_kernels.cpp", "harem_graph_metadata_probe.cpp")],
            "-o", compiler.path(binary)]
        run_checked(commands[variant], args.output / ("build-" + variant + ".log"))
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [compiler.path(binary), compiler.path(args.assets), compiler.path(fixture)]
        commands["execute-" + variant] = compiler.prefix + launch
        logfile = args.output / ("execute-" + variant + ".log")
        run_checked(commands["execute-" + variant], logfile)
        matches = re.findall(r'(\{"accepted":[^\n]*\})', logfile.read_text(encoding="utf-8", errors="replace"))
        expected = {"accepted": 16, "rejected": len(malformed) + 28, "real_stub_io_byte_exact": True, "device_executed": False}
        if len(matches) != 1 or json.loads(matches[0]) != expected:
            raise ContractError("metadata validation coverage mismatch")
        records.append({"variant": variant, "tests": expected, "binary_sha256": sha256(binary)})
        print(json.dumps(records[-1]), flush=True)
    audit(args.assets)
    if hashes != {name: sha256(path) for name, path in tracked.items()}:
        raise ContractError("metadata producer changed during verification")
    report = {"schema_version": 1, "status": "harem_native_graph_metadata_verified", "source_sha256": hashes,
              "metadata_source_sha256": metadata["source_sha256"], "records": records, "commands": commands,
              "malformed_fixtures": len(malformed), "device_executed": False,
              "limits": ["NPUG stub structure, topology and IO metadata only; no DLA or NPU execution."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
