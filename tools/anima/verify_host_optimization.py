"""对同一非零512边界比较O0/O2数值与热路径耗时；宿主结果不代表Android加速倍数。"""
from __future__ import annotations

import argparse
import json
import statistics
from pathlib import Path

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, run_checked, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("benchmark requires new output directory")
    args.output.mkdir(parents=True)
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    sources = ("host_performance_benchmark.cpp", "host_kernels.cpp", "attention_host_kernels.cpp", "performance_counters.h", "host_parallel.h")
    fingerprints = {name: sha256(HERE / name) for name in sources}
    reports = {}
    for name, optimization, threads in (("O0", "O0", 1), ("O2", "O2", 1), ("O2-4threads", "O2", 4)):
        binary = args.output / name
        flags = ["g++", "-std=c++17", "-" + optimization, "-march=native", "-pthread", "-fno-fast-math", "-ffp-contract=off"]
        run_checked(compiler.prefix + flags + [compiler.path(HERE / name) for name in sources if name.endswith(".cpp")]
                    + ["-o", compiler.path(binary)], args.output / (name + "-build.log"))
        samples = []
        for attempt in range(3):
            output = args.output / f"{name}-{attempt}.bin"
            timing = args.output / f"{name}-{attempt}.json"
            compiler.execute(compiler.path(binary), [compiler.path(output), compiler.path(timing), str(threads)], f"{name}-{attempt}.log")
            samples.append({**json.loads(timing.read_text(encoding="utf-8")), "sha256": sha256(output)})
        reports[name] = {"samples": samples, "median_us": statistics.median(sample["elapsed_us"] for sample in samples)}
    if len({sample["sha256"] for result in reports.values() for sample in result["samples"]}) != 1:
        raise ContractError("O0/O2 CPU results differ")
    if fingerprints != {name: sha256(HERE / name) for name in sources}:
        raise ContractError("benchmark source changed during execution")
    report = {"status": "bit_exact_host_optimization", "execution_host": "Linux x86_64 -march=native",
              "device_executed": False, "source_sha256": fingerprints, "results": reports,
              "host_speedup": reports["O0"]["median_us"] / reports["O2"]["median_us"]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "host_speedup": report["host_speedup"],
                      "O0_median_us": reports["O0"]["median_us"], "O2_median_us": reports["O2"]["median_us"]}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
