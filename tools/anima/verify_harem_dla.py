"""离线校验冻结Harem DLA/stub并用锁定SDK恢复查询；不执行图或访问手机。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import struct

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, run_checked, sha256
from harem_containers import read_npug
from harem_1mp_contract import SOURCE


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--graph", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--wsl-distribution")
    args = parser.parse_args()
    source = json.loads(SOURCE.read_text(encoding="utf-8"))
    allowed = source["graphs"] + [canvas["vae"] for canvas in source["canvases"]]
    if args.graph not in allowed or args.output.exists():
        raise ContractError("unknown frozen graph or output already exists")
    identities = {}
    for suffix, prefix in ((".npug", "aot/stub/"), (".dla", "aot/mt6991/")):
        name = args.graph + suffix
        item = next(value for value in source["files"] if value["path"] == prefix + name)
        path = args.assets / name
        if path.stat().st_size != item["size"] or sha256(path) != item["sha256"]:
            raise ContractError("frozen Harem file identity mismatch")
        identities[name] = item
    graph = read_npug(args.assets / (args.graph + ".npug"), stub_only=True)
    args.output.mkdir(parents=True)
    io = args.output / "io.bin"
    with io.open("xb") as stream:
        for indices in (graph.inputs, graph.outputs):
            stream.write(struct.pack("<Q", len(indices)))
            for index in indices: stream.write(struct.pack("<Q", graph.operands[index].bytes))
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    binary = args.output / "audit_harem_dla"
    sources = ("audit_harem_dla.cpp", "neuron_runtime.cpp", "neuron_runtime.h", "neuron_compiled_source.h", "performance_counters.h", "verify_harem_dla.py")
    fingerprints = {name: sha256(HERE / name) for name in sources}
    run_checked(compiler.prefix + ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-I" + compiler.include]
        + [compiler.path(HERE / name) for name in sources if name.endswith(".cpp")]
        + ["-ldl", "-o", compiler.path(binary)], args.output / "build.log")
    compiler.execute(compiler.path(binary), [compiler.library + "/libneuron_adapter.so",
        compiler.path(args.assets / (args.graph + ".dla")), compiler.path(io), compiler.path(args.output / "native.json")], "restore.log")
    native = json.loads((args.output / "native.json").read_text(encoding="utf-8"))
    if fingerprints != {name: sha256(HERE / name) for name in sources}:
        raise ContractError("audit sources changed during execution")
    for name, item in identities.items():
        if sha256(args.assets / name) != item["sha256"]: raise ContractError("audit input changed")
    report = {"status": "harem_host_restore_verified", "graph": args.graph, "files": identities,
              "native": native, "sdk_sha256": lock["sdk"]["sha256"], "source_sha256": fingerprints,
              "device_executed": False, "android_runtime_verified": False}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "graph": args.graph, "native": native}))
    return 0


if __name__ == "__main__": raise SystemExit(main())
