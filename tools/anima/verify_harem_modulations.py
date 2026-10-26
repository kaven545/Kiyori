"""以完整公开AMOD验证Android共用C++路由，含ASan/UBSan；不连接手机。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import subprocess

from anima_toolchain import ContractError, HERE, run_checked, sha256
from harem_modulation_contract import audit, identity, source_rows


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--extra-assets", type=Path)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("requires new output directory")
    tracked = ("verify_harem_modulations.py", "harem_modulations.h", "harem_modulations.cpp", "harem_modulations_probe.cpp",
               "neuron_runtime.h", "neuron_compiled_source.h", "harem_modulation_contract.py", "harem_containers.py", "harem_1mp_contract.py",
               "harem_1mp_source.json", "harem_extra_steps_source.json", "anima_toolchain.py")
    hashes = {name: sha256(HERE / name) for name in tracked}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    contract = audit(args.assets, args.extra_assets)
    rows = source_rows(args.assets, args.extra_assets)
    args.output.mkdir(parents=True)
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]
    commands, records, artifacts = {}, [], {}

    def linux(path):
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        if result.returncode:
            raise ContractError("Harem AMOD WSL path translation failed")
        return result.stdout.decode("utf-8").strip()

    def run(name, tail):
        commands[name] = prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    run("compiler", ["g++", "--version"])
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        binary = args.output / ("amod-probe-" + variant)
        run("build-" + variant, ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-fast-math", "-ffp-contract=off",
            *extra, linux(HERE / "harem_modulations.cpp"), linux(HERE / "harem_modulations_probe.cpp"), "-o", linux(binary)])
        artifacts[binary.name] = {"bytes": binary.stat().st_size, "sha256": sha256(binary)}
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [linux(binary)]
        run("test-" + variant, launch)
        log = (args.output / ("test-" + variant + ".log")).read_text(encoding="utf-8", errors="replace")
        match = re.search(r'(\{"status":"harem_amod_native_tests_passed"[^\n]*\})', log)
        if not match:
            raise ContractError("Harem AMOD native test report missing")
        tests = json.loads(match[1])
        if tests != {"status": "harem_amod_native_tests_passed", "accepted": 4, "rejected": 27}:
            raise ContractError("Harem AMOD native test coverage mismatch")
        cases = []
        for file in contract["files"]:
            source = rows[file["steps"]][0] / Path(file["source"]["path"]).name
            name = f"real-{variant}-{file['steps']}"
            output, report = args.output / (name + ".bin"), args.output / (name + ".json")
            run(name, launch + [linux(source), linux(output), linux(report)])
            value = json.loads(report.read_text(encoding="utf-8"))
            steps = file["steps"]
            if value != {"status": "harem_amod_native_bound", "steps": steps, "graphs": steps * 4,
                          "vectors": steps * 254, "vector_bytes": 4096, "storage": "int16", "device_executed": False}:
                raise ContractError("Harem AMOD native binding report mismatch")
            # Python按独立的逐层/逐向量路由收集原始字节；不仅比较总长度或输入计数。
            original, actual = source.read_bytes(), output.read_bytes()
            expected = b"".join(original[binding["offset"]:binding["offset"] + binding["bytes"]]
                                for graph in file["bindings"] for binding in graph["route"])
            if actual != expected or expected != original[20:]:
                raise ContractError("Harem AMOD native routes differ from complete original payload")
            cases.append({"steps": steps, "payload_bytes": len(actual), "sha256": sha256(output), "byte_exact": True})
        records.append({"variant": variant, "tests": tests, "cases": cases})
        print(json.dumps(records[-1]), flush=True)
    for row in contract["graph_sources"]:
        identity(args.assets / Path(row["path"]).name, row)
    for directory, row in rows.values():
        identity(directory / Path(row["path"]).name, row)
    if (hashes != {name: sha256(HERE / name) for name in tracked} or sha256(cmake) != cmake_hash or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("Harem AMOD verification source/artifact changed")
    result = {"schema_version": 1, "status": "harem_amod_native_binding_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "contract": contract, "records": records, "artifacts": artifacts,
              "commands": commands, "device_executed": False, "execution_compatible": False,
              "limits": ["Owned raw INT16 modulation views only; callers must preserve owner until synchronous execution returns.",
                         "No sigma/timestep semantic, target DLA, NPU execution or high-resolution image acceptance."]}
    (args.output / "report.json").write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": result["status"], "variants": len(records), "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
