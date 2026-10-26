"""固定真实DLA的只读文件映射与mock驱动生命周期验证，不访问手机或实际NPU。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, run_checked, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("compiled source verification requires a new output")
    manifest = json.loads((HERE / "harem_1mp_source.json").read_bytes())
    origin = next(row for row in manifest["files"] if row["path"] == "aot/mt6991/" + manifest["graphs"][0] + ".dla")
    source = args.assets / Path(origin["path"]).name
    if source.stat().st_size != origin["size"] or sha256(source) != origin["sha256"]:
        raise ContractError("compiled DLA source identity mismatch")
    tracked = ("verify_neuron_compiled_source.py", "neuron_compiled_source.h", "neuron_compiled_source.cpp",
               "neuron_compiled_source_probe.cpp", "neuron_runtime.h", "neuron_runtime.cpp", "neuron_runtime_mock.cpp",
               "neuron_harem_backend.h", "neuron_harem_backend.cpp", "neuron_harem_vae.h", "neuron_harem_vae.cpp",
               "harem_sampler.h", "harem_modulations.h", "harem_host_kernels.h", "harem_host_kernels.cpp",
               "flow_host_kernels.h", "flow_host_kernels.cpp", "performance_counters.h", "host_parallel.h",
               "anima_toolchain.py", "source_lock.json", "harem_1mp_source.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    lock = json.loads((HERE / "source_lock.json").read_bytes())
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    commands, artifacts, records = {}, {}, []

    def run(name, tail):
        commands[name] = compiler.prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    expected = bytearray()
    with source.open("rb") as stream:
        for index in range(9):
            stream.seek((origin["size"] - 65536) * index // 8)
            value = stream.read(65536)
            if len(value) != 65536:
                raise ContractError("compiled source reference window truncated")
            expected.extend(value)
    run("compiler", ["g++", "--version"])
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        flags = ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
                 "-pthread", "-I" + compiler.include, *extra]
        mock, binary = args.output / ("libcompiled-" + variant + ".so"), args.output / ("compiled-" + variant)
        directory = args.output / variant
        directory.mkdir()
        run("build-mock-" + variant, flags + ["-shared", "-fPIC", compiler.path(HERE / "neuron_runtime_mock.cpp"), "-o", compiler.path(mock)])
        run("build-" + variant, flags + [compiler.path(HERE / name) for name in (
            "neuron_compiled_source.cpp", "neuron_runtime.cpp", "neuron_harem_backend.cpp", "neuron_harem_vae.cpp",
            "harem_host_kernels.cpp", "flow_host_kernels.cpp", "neuron_compiled_source_probe.cpp")]
            + ["-ldl", "-o", compiler.path(binary)])
        artifact(mock)
        artifact(binary)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [compiler.path(binary), compiler.path(mock), compiler.path(directory),
                                                         compiler.path(source), str(origin["size"])]
        run("execute-" + variant, launch)
        text = (args.output / ("execute-" + variant + ".log")).read_text(encoding="utf-8", errors="replace")
        matches = re.findall(r'(\{"status":"mapped_neuron_source_verified"[^\n]*\})', text)
        status = {"status": "mapped_neuron_source_verified", "accepted": 7, "rejected": 30, "cancelled_without_rgb": 3,
                  "readonly_file_backed": True, "fd_lifetimes_verified": True, "mock_runtime": True, "device_executed": False}
        if len(matches) != 1 or json.loads(matches[0]) != status:
            raise ContractError("mapped source lifetime/error coverage mismatch")
        windows = directory / "mapped-windows.bin"
        if windows.read_bytes() != expected:
            raise ContractError("mapped DLA windows differ bytewise from independent file reads")
        artifact(windows)
        records.append({"variant": variant, "tests": status, "real_dla_window_count": 9,
                        "real_dla_window_bytes": 65536, "real_dla_windows_byte_exact": True})
        print(json.dumps(records[-1]), flush=True)
    if (source.stat().st_size != origin["size"] or sha256(source) != origin["sha256"] or
            hashes != {name: sha256(HERE / name) for name in tracked} or sha256(cmake) != cmake_hash or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("compiled source/producer/artifact changed during verification")
    report = {"schema_version": 1, "status": "neuron_compiled_source_mapping_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "dla_source": origin, "sdk_sha256": lock["sdk"]["sha256"],
              "records": records, "artifacts": artifacts, "commands": commands, "device_executed": False,
              "limits": ["Mock runtime only. Real DLA is mapped/read, not restored or executed.",
                         "File-backed readonly mapping and source lifetime do not prove phone PSS, peak RSS, driver copies or speed.",
                         "Model owner must hold immutable private files and lease for the full driver lifetime; stat guards do not resist concurrent root writes."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
