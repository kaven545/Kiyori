"""直接原始ATXW的MNN表达式Qwen/Adapter完整链，与独立冻结Harem参考比较。"""

from __future__ import annotations

import argparse
import importlib.metadata
import json
from pathlib import Path
import re
import shutil

from anima_toolchain import ContractError, HERE, run_checked, sha256
from export_harem_text import REFERENCE_SOURCES, VERSIONS, load_fixtures, reference_inputs
from harem_text_contract import TEXT_SOURCE
from mnn_host_provenance import MnnHost


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--weights", type=Path, required=True)
    parser.add_argument("--reference", type=Path, required=True)
    parser.add_argument("--host-build", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or {name: importlib.metadata.version(name) for name in VERSIONS} != VERSIONS:
        raise ContractError("requires pinned reference runtime and new output")
    if args.weights.stat().st_size != TEXT_SOURCE["size"] or sha256(args.weights) != TEXT_SOURCE["sha256"]:
        raise ContractError("raw Harem text identity mismatch")
    import numpy as np
    import torch
    from harem_text_reference import compare
    torch.set_num_threads(4)
    reference, inputs = reference_inputs(args.reference)
    fixtures = load_fixtures(args.reference, reference)
    tracked = (*REFERENCE_SOURCES, "verify_harem_text_encoder.py", "export_harem_text.py",
               "harem_text_weights.h", "harem_text_weights.cpp", "embedding_storage.h",
               "harem_text_encoder.h", "harem_text_encoder.cpp", "harem_text_encoder_probe.cpp",
               "mnn_host_provenance.py", "build_mnn_host.py", "requirements-harem-export-windows.txt")
    hashes = {name: sha256(HERE / name) for name in tracked}
    cmake = HERE.parent.parent / "libraries/mnn/anima.cmake"
    cmake_hash = sha256(cmake)
    args.output.mkdir(parents=True)
    host = MnnHost(args.host_build, args.wsl_distribution, args.output)
    commands, artifacts, records = {}, {}, []

    def run(name, tail):
        commands[name] = host.prefix + tail
        run_checked(commands[name], args.output / (name + ".log"))

    def artifact(path):
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    # 冻结提示词样例之外，独立Python数学实际执行最短及合法上限，不只验证越界拒绝。
    from harem_text_reference import HaremWeights, adapter, context_256, qwen
    raw = HaremWeights(args.weights)
    heldout = []
    with torch.inference_mode():
        for qcount, tcount in ((1, 1), (512, 256)):
            qids = torch.tensor([[3 + i * 293 % 151933 for i in range(qcount)]], dtype=torch.int64)
            qids[0, -1] = 151935
            tids = torch.tensor([[3 + i * 127 % 32125 for i in range(tcount)]], dtype=torch.int64)
            tids[0, -1] = 1
            token_weights = torch.linspace(.5, 1.5, tcount, dtype=torch.float32).reshape(1, tcount, 1)
            token_weights[0, -1, 0] = 1
            hidden = qwen(raw, qids)
            adapted = adapter(raw, hidden, tids)
            fixture = {"qwen_ids": qids, "t5_ids": tids, "t5_weights": token_weights,
                       "qwen_hidden": hidden, "adapter_output": adapted,
                       "context": context_256(adapted, tids, token_weights)}
            path = args.output / f"heldout-{qcount}-{tcount}.pt"
            torch.save(fixture, path)
            artifact(path)
            fixtures.append(fixture)
            heldout.append({"qwen_tokens": qcount, "target_tokens": tcount, "file": path.name})
            print(json.dumps({"heldout_reference_computed": heldout[-1]}), flush=True)
    raw.check_unchanged(full=True)

    source_fixtures = []
    for index, value in enumerate(fixtures):
        directory = args.output / f"fixture-{index}"
        directory.mkdir()
        for filename, key, dtype in (("qwen.ids", "qwen_ids", "<u4"), ("t5.ids", "t5_ids", "<u4"),
                                     ("weights.f32", "t5_weights", "<f4"), ("expected-qwen.f32", "qwen_hidden", "<f4")):
            value[key].numpy().astype(dtype).tofile(directory / filename)
        for path in directory.iterdir():
            artifact(path)
        source_fixtures.append(directory)
    run("compiler", ["g++", "--version"])
    modes = ("reject", "qcancel0", "qcancel1", "qcancel28", "acancel0", "acancel1", "acancel7", "qthrow1", "athrow1")
    for variant, extra in (("O2", ["-O2"]), ("sanitized", ["-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer"])):
        binary = args.output / ("text-" + variant)
        # 固定MNN自身以-fno-rtti构建。匹配其ABI；跨该库的UBSan vptr需要不存在的typeinfo。
        # ASan及其余UBSan保持开启，不能为此换一份MNN或关闭整个undefined sanitizer。
        run("build-" + variant, ["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fno-rtti", "-fno-fast-math", "-ffp-contract=off",
            *extra, "-I" + host.linux(host.source / "include"),
            *[host.linux(HERE / name) for name in ("harem_text_weights.cpp", "harem_text_encoder.cpp", "harem_text_encoder_probe.cpp")],
            "-Wl,--whole-archive", host.linux(host.library), "-Wl,--no-whole-archive", "-pthread", "-ldl", "-o", host.linux(binary)])
        artifact(binary)
        launch = (["env", "ASAN_OPTIONS=halt_on_error=1:detect_leaks=1", "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"]
                  if variant == "sanitized" else []) + [host.linux(binary), host.linux(args.weights)]
        cases = []
        for index, fixture in enumerate(fixtures):
            directory = args.output / f"case-{variant}-{index}"
            shutil.copytree(source_fixtures[index], directory)
            run(f"execute-{variant}-{index}", launch + [host.linux(directory), "normal"])
            execution = json.loads((directory / "execution.json").read_bytes())
            if (execution.get("status") != "harem_raw_text_cpu_executed" or execution.get("qwen_layers") != 28 or
                    execution.get("adapter_graphs") != 7 or not execution.get("caller_executor_restored") or execution.get("device_executed") is not False):
                raise ContractError("Harem raw text execution identity mismatch")
            for name in ("qwen", "adapter"):
                row = execution[name]
                if (not row["actual_cpu_backends"] or not set(row["actual_cpu_backends"]) <= {0, 13} or
                        not all(np.isfinite(row[key]) and row[key] >= 0 for key in ("load_seconds", "compute_seconds"))):
                    raise ContractError("Harem raw text CPU/timing contract mismatch")
            comparisons = {}
            for filename, key in (("actual-qwen.f32", "qwen_hidden"), ("actual-adapter.f32", "adapter_output"), ("actual-context.f32", "context")):
                raw = np.fromfile(directory / filename, dtype="<f4")
                if raw.size != fixture[key].numel():
                    raise ContractError("raw Harem text output extent mismatch")
                actual = torch.from_numpy(raw).reshape(fixture[key].shape)
                comparisons[key] = compare(actual, fixture[key], 1e-4)
                if key == "context" and torch.count_nonzero(actual[:, fixture["t5_ids"].shape[1]:]):
                    raise ContractError("raw Harem context padding differs from exact zero")
            for path in directory.iterdir():
                artifact(path)
            cases.append({"index": index, "qwen_tokens": fixture["qwen_ids"].shape[1], "target_tokens": fixture["t5_ids"].shape[1],
                          "execution": execution, "comparisons": comparisons})
            print(json.dumps({"variant": variant, **cases[-1]}), flush=True)
        failures = []
        for mode in modes:
            directory = args.output / f"test-{variant}-{mode}"
            shutil.copytree(source_fixtures[0], directory)
            name = f"test-{variant}-{mode}"
            run(name, launch + [host.linux(directory), mode])
            text = (args.output / (name + ".log")).read_text(encoding="utf-8", errors="replace")
            matches = re.findall(r'(\{[^\n]*"caller_executor_restored":true[^\n]*\})', text)
            expected = ({"rejected": 20, "caller_executor_restored": True} if mode == "reject" else
                        {"cancelled": "cancel" in mode, "observer_rejected": "throw" in mode,
                         "caller_executor_restored": True, "partial_output": False})
            if (len(matches) != 1 or json.loads(matches[0]) != expected or
                    any(path.name.startswith("actual-") or path.name == "execution.json" for path in directory.iterdir())):
                raise ContractError("Harem raw text failure/cancellation published output or altered caller executor")
            failures.append({"mode": mode, "status": expected})
        records.append({"variant": variant, "cases": cases, "failure_tests": failures})
    host.verify_unchanged()
    if (args.weights.stat().st_size != TEXT_SOURCE["size"] or sha256(args.weights) != TEXT_SOURCE["sha256"] or
            hashes != {name: sha256(HERE / name) for name in tracked} or sha256(cmake) != cmake_hash or
            any(sha256(Path(path)) != digest for path, digest in inputs.items()) or
            any(sha256(args.output / name) != row["sha256"] for name, row in artifacts.items())):
        raise ContractError("Harem raw text source/artifact changed during verification")
    result = {"schema_version": 1, "status": "harem_raw_text_cpu_verified", "source_sha256": hashes,
              "android_cmake_sha256": cmake_hash, "weights": TEXT_SOURCE, "mnn_inputs": host.inputs,
              "reference_inputs": inputs, "heldout_references": heldout, "records": records, "artifacts": artifacts, "commands": commands,
              "device_executed": False, "execution_compatible": False,
              "limits": ["MNN static library is the existing pinned build; sanitizers instrument new Kiyori code, not upstream MNN objects.",
                         "Pinned MNN uses -fno-rtti; wrapper matches it, so UBSan vptr across MNN is unavailable. Other ASan/UBSan checks remain enabled.",
                         "Timings include host WSL/file/graph costs; not phone throughput, peak memory or NPU inference.",
                         "Raw text only; Android installation, request routing and full Harem image generation remain pending."]}
    (args.output / "report.json").write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": result["status"], "device_executed": False}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
