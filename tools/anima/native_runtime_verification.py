"""用独立共享库 mock 核验 Neuron 动态 ABI、错误传播和资源生命周期。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, host_elf_dependencies, run_checked, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("runtime verification requires a new output directory")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    tracked = ("neuron_runtime.h", "neuron_runtime.cpp", "neuron_compiled_source.h", "neuron_compiled_source.cpp", "neuron_runtime_mock.cpp", "neuron_runtime_test.cpp", "neuron_byte_runtime_test.cpp",
               "neuron_harem_backend.h", "neuron_harem_backend.cpp", "neuron_harem_backend_test.cpp", "harem_sampler.h", "harem_modulations.h",
               "neuron_backend.h", "neuron_backend.cpp", "neuron_backend_test.cpp", "engine_core.h", "engine_core.cpp",
               "attention_host_kernels.h", "attention_host_kernels.cpp",
               "host_kernels.h", "host_kernels.cpp", "dit_host_kernels.h", "dit_host_kernels.cpp",
               "flow_host_kernels.h", "flow_host_kernels.cpp", "performance_counters.h", "performance_counters_test.cpp", "host_parallel.h",
               "native_runtime_verification.py", "anima_toolchain.py", "source_lock.json")
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    run_checked(compiler.prefix + ["g++", "--version"], args.output / "host-compiler.log")
    flags = ["g++", "-std=c++17", "-O2", "-pthread", "-Wall", "-Wextra", "-Werror", "-fno-fast-math",
             "-ffp-contract=off", "-I" + compiler.include]
    mock, binary = args.output / "libanima_neuron_mock.so", args.output / "neuron_runtime_test"
    mock_build = compiler.prefix + flags + ["-fPIC", "-shared", compiler.path(HERE / "neuron_runtime_mock.cpp"),
                                           "-o", compiler.path(mock)]
    run_checked(mock_build, args.output / "mock-build.log")
    build = compiler.prefix + flags + [compiler.path(HERE / "neuron_runtime.cpp"), compiler.path(HERE / "neuron_compiled_source.cpp"),
        compiler.path(HERE / "neuron_runtime_test.cpp"), "-ldl", "-o", compiler.path(binary)]
    run_checked(build, args.output / "build.log")
    execute = compiler.execute(compiler.path(binary), [compiler.path(mock), compiler.path(args.output / "api-report.json")], "execute.log")
    tests = json.loads((args.output / "api-report.json").read_text(encoding="utf-8"))
    if tests != {"valid_cases": 4, "failures_rejected": 36, "mock_runtime": True, "device_executed": False}:
        raise ContractError("runtime ABI tests did not complete every required case")
    byte_binary = args.output / "neuron_byte_runtime_test"
    byte_build = compiler.prefix + flags + [compiler.path(HERE / "neuron_runtime.cpp"), compiler.path(HERE / "neuron_compiled_source.cpp"),
        compiler.path(HERE / "neuron_byte_runtime_test.cpp"), "-ldl", "-o", compiler.path(byte_binary)]
    run_checked(byte_build, args.output / "byte-build.log")
    byte_execute = compiler.execute(compiler.path(byte_binary),
        [compiler.path(mock), compiler.path(args.output / "byte-api-report.json")], "byte-execute.log")
    byte_tests = json.loads((args.output / "byte-api-report.json").read_text(encoding="utf-8"))
    if byte_tests != {"valid_cases": 4, "failures_rejected": 39, "mock_runtime": True, "device_executed": False}:
        raise ContractError("raw byte runtime ABI tests did not complete every required case")
    backend_binary = args.output / "neuron_backend_test"
    backend_sources = ("neuron_backend_test.cpp", "neuron_backend.cpp", "neuron_runtime.cpp", "neuron_compiled_source.cpp", "engine_core.cpp",
                       "host_kernels.cpp", "dit_host_kernels.cpp", "flow_host_kernels.cpp", "attention_host_kernels.cpp")
    backend_build = compiler.prefix + flags + [compiler.path(HERE / name) for name in backend_sources]
    backend_build += ["-ldl", "-o", compiler.path(backend_binary)]
    run_checked(backend_build, args.output / "backend-build.log")
    backend_execute = compiler.execute(compiler.path(backend_binary),
        [compiler.path(mock), compiler.path(args.output / "backend-api-report.json")], "backend-execute.log")
    backend_tests = json.loads((args.output / "backend-api-report.json").read_text(encoding="utf-8"))
    if backend_tests != {"valid_cases": 8, "failures_rejected": 22, "mock_runtime": True, "device_executed": False}:
        raise ContractError("native backend integration did not complete every required case")
    harem_binary = args.output / "neuron_harem_backend_test"
    harem_build = compiler.prefix + flags + [compiler.path(HERE / name) for name in (
        "neuron_harem_backend_test.cpp", "neuron_harem_backend.cpp", "neuron_runtime.cpp", "neuron_compiled_source.cpp")]
    harem_build += ["-ldl", "-o", compiler.path(harem_binary)]
    run_checked(harem_build, args.output / "harem-build.log")
    harem_execute = compiler.execute(compiler.path(harem_binary),
        [compiler.path(mock), compiler.path(args.output / "harem-api-report.json")], "harem-execute.log")
    harem_tests = json.loads((args.output / "harem-api-report.json").read_text(encoding="utf-8"))
    if harem_tests != {"valid_cases": 2, "failures_rejected": 39, "cached_graphs": 4,
                       "mock_runtime": True, "device_executed": False}:
        raise ContractError("Harem cached byte backend did not complete every required case")
    sanitizer_flags = [*flags, "-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"]
    sanitized_mock = args.output / "libanima_neuron_sanitized.so"
    sanitized_binary = args.output / "neuron_harem_backend_sanitized"
    run_checked(compiler.prefix + sanitizer_flags + ["-fPIC", "-shared", compiler.path(HERE / "neuron_runtime_mock.cpp"),
        "-o", compiler.path(sanitized_mock)], args.output / "sanitized-mock-build.log")
    run_checked(compiler.prefix + sanitizer_flags + [compiler.path(HERE / name) for name in (
        "neuron_harem_backend_test.cpp", "neuron_harem_backend.cpp", "neuron_runtime.cpp", "neuron_compiled_source.cpp")] + ["-ldl", "-o", compiler.path(sanitized_binary)],
        args.output / "sanitized-harem-build.log")
    run_checked(compiler.prefix + ["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1",
        "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1", compiler.path(sanitized_binary), compiler.path(sanitized_mock),
        compiler.path(args.output / "harem-sanitized-report.json")], args.output / "sanitized-harem-execute.log")
    if json.loads((args.output / "harem-sanitized-report.json").read_bytes()) != harem_tests:
        raise ContractError("sanitized Harem backend coverage mismatch")
    performance_binary = args.output / "performance_counters_test"
    run_checked(compiler.prefix + flags + [compiler.path(HERE / "neuron_runtime.cpp"), compiler.path(HERE / "neuron_compiled_source.cpp"),
        compiler.path(HERE / "performance_counters_test.cpp"), "-ldl", "-pthread", "-o", compiler.path(performance_binary)],
        args.output / "performance-build.log")
    compiler.execute(compiler.path(performance_binary), [compiler.path(mock)], "performance-execute.log")
    dependencies = host_elf_dependencies(binary.read_bytes())
    if any("neuron" in name.lower() for name in dependencies):
        raise ContractError("runtime wrapper must dynamically load its explicitly selected adapter")
    if fingerprints != {name: sha256(HERE / name) for name in tracked}:
        raise ContractError("runtime ABI source changed during verification")
    report = {"schema_version": 1, "status": "native_neuron_abi_verified", "source_sha256": fingerprints,
        "sdk_archive_sha256": lock["sdk"]["sha256"], "api_tests": tests, "byte_api_tests": byte_tests, "backend_tests": backend_tests,
        "harem_backend_tests": harem_tests, "harem_binary_sha256": sha256(harem_binary),
        "harem_asan_ubsan_verified": True, "harem_sanitized_binary_sha256": sha256(sanitized_binary),
        "harem_sanitized_mock_sha256": sha256(sanitized_mock),
        "performance_and_parallel_contract_verified": True,
        "commands": {"mock_build": mock_build, "build": build, "execute": execute,
                     "backend_build": backend_build, "backend_execute": backend_execute,
                     "byte_build": byte_build, "byte_execute": byte_execute},
        "harem_commands": {"build": harem_build, "execute": harem_execute},
        "byte_binary_sha256": sha256(byte_binary),
        "backend_binary_sha256": sha256(backend_binary),
        "binary_sha256": sha256(binary), "mock_sha256": sha256(mock), "elf_dependencies": dependencies,
        "execution_host": "Linux x86_64", "device_executed": False,
        "limits": ["Mock C API only; no genuine Neuron graph restoration or device execution.",
                   "Android linker namespace, compiled/runtime compatibility, padding and execution device remain unverified."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "api_tests": tests, "byte_api_tests": byte_tests,
                      "backend_tests": backend_tests, "harem_backend_tests": harem_tests}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
