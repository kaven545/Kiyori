"""编译并运行统一原生核心的生命周期测试；分支为显式合成后端，不执行 NPU。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, host_elf_dependencies, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("native engine verification requires a new output directory")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    tracked = ("engine_core.h", "engine_core.cpp", "engine_core_test.cpp", "host_kernels.h",
               "host_kernels.cpp", "dit_host_kernels.h", "dit_host_kernels.cpp",
               "flow_host_kernels.h", "flow_host_kernels.cpp", "native_engine_verification.py",
               "anima_toolchain.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    binary, build = compiler.build("engine_core_test.cpp", extra_sources=("engine_core.cpp",
        "host_kernels.cpp", "dit_host_kernels.cpp", "flow_host_kernels.cpp"), link_neuron=False)
    execute = compiler.execute(binary, [compiler.path(args.output / "api-report.json")], "execute.log")
    tests = json.loads((args.output / "api-report.json").read_text(encoding="utf-8"))
    if tests != {"valid_cases": 4, "failures_rejected": 17,
                 "synthetic_backend": True, "device_executed": False}:
        raise ContractError("native engine lifecycle tests did not complete all required cases")
    artifact = args.output / "engine_core_test"
    dependencies = host_elf_dependencies(artifact.read_bytes())
    if any("neuron" in name.lower() for name in dependencies):
        raise ContractError("synthetic lifecycle tests must not link Neuron")
    if hashes != {name: sha256(HERE / name) for name in tracked}:
        raise ContractError("native engine source changed during verification")
    report = {"schema_version": 1, "status": "native_engine_lifecycle_verified",
        "source_sha256": hashes, "api_tests": tests, "commands": {"build": build, "execute": execute},
        "binary_sha256": sha256(artifact), "elf_dependencies": dependencies,
        "execution_host": "Linux x86_64", "device_executed": False,
        "limits": ["Synthetic branch backend; this does not verify model accuracy or NPU execution.",
                   "No Android runtime adapter, tokenizer, VAE decoder, RNG or persistent task owner."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "api_tests": tests}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
