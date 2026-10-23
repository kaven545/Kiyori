"""在隔离副本构建项目已固定的 MNN CPU 转换器；不修改 Android 源码缓存或安装软件。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import subprocess
import time

from anima_toolchain import ContractError, HERE, run_checked, sha256


MNN_COMMIT = "ea44a3ebd5dd6348eea501047b17c43aa3ecccb6"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--wsl-distribution", required=True)
    parser.add_argument("--jobs", type=int, default=2)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    contract = HERE.parent.parent / "libraries/mnn/CMakeLists.txt"
    contract_hash, tool_hash = sha256(contract), sha256(Path(__file__))
    if (args.output.exists() or not 1 <= args.jobs <= 4 or
            MNN_COMMIT not in contract.read_text(encoding="utf-8") or
            not (args.source / "tools/converter/CMakeLists.txt").is_file()):
        raise ContractError("requires project-pinned MNN source, new output and 1..4 build jobs")
    prefix = ["wsl.exe", "-d", args.wsl_distribution, "--exec"]
    def linux(path: Path) -> str:
        result = subprocess.run(prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        with (args.output / "wslpath.log").open("ab") as stream:
            stream.write(result.stderr)
        if result.returncode:
            raise ContractError("MNN wslpath failed; inspect wslpath.log")
        # WSL stdout is UTF-8; its independent localhost warning goes to stderr.
        return result.stdout.decode("utf-8").strip()
    source_root = args.source.resolve()
    links = []
    for path in args.source.rglob("*"):
        if path.is_symlink():
            target = path.resolve()
            if not target.is_relative_to(source_root) or not target.is_file():
                raise ContractError("MNN source symlink leaves source root or is not a regular file")
            links.append({"path": path.relative_to(args.source).as_posix(),
                          "target": target.relative_to(source_root).as_posix()})
    files = sorted(path for path in args.source.rglob("*") if path.is_file())
    if not files:
        raise ContractError("MNN source has no regular files")
    manifest = [{"path": path.relative_to(args.source).as_posix(), "bytes": path.stat().st_size,
                 "sha256": sha256(path)} for path in files]
    args.output.mkdir(parents=True)
    source, build = args.output / "source", args.output / "build"
    started = time.perf_counter()
    shutil.copytree(args.source, source)
    if any(sha256(source / row["path"]) != row["sha256"] for row in manifest):
        raise ContractError("MNN isolated source copy mismatch")
    (args.output / "source-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")
    version = prefix + ["cmake", "--version"]
    run_checked(version, args.output / "cmake-version.log")
    configure = prefix + ["cmake", "-S", linux(source), "-B", linux(build), "-DCMAKE_BUILD_TYPE=Release",
        "-DMNN_BUILD_CONVERTER=ON", "-DMNN_BUILD_PROTOBUFFER=ON", "-DMNN_BUILD_SHARED_LIBS=OFF",
        "-DMNN_SEP_BUILD=OFF", "-DMNN_BUILD_TOOLS=OFF", "-DMNN_BUILD_TEST=OFF", "-DMNN_BUILD_LLM=OFF",
        "-DMNN_BUILD_DEMO=OFF", "-DMNN_BUILD_BENCHMARK=OFF", "-DMNN_OPENCL=OFF", "-DMNN_OPENGL=OFF",
        "-DMNN_VULKAN=OFF", "-DMNN_CUDA=OFF", "-DMNN_SUPPORT_TRANSFORMER_FUSE=ON"]
    run_checked(configure, args.output / "configure.log")
    command = prefix + ["cmake", "--build", linux(build), "--target", "MNNConvert", "--parallel", str(args.jobs)]
    # 不用 SDK 的单命令 300 秒预算限制整个第三方构建；保留原始退出状态和完整日志。
    with (args.output / "build.log").open("wb") as stream:
        result = subprocess.run(command, stdout=stream, stderr=subprocess.STDOUT)
    if result.returncode != 0:
        raise ContractError("MNN converter build failed; inspect build.log")
    binary = build / "MNNConvert"
    if not binary.is_file() or not 0 < binary.stat().st_size <= 256 * 1024 ** 2:
        raise ContractError("MNN converter output missing or outside size budget")
    if sha256(contract) != contract_hash or sha256(Path(__file__)) != tool_hash:
        raise ContractError("MNN build contract changed; no final success report")
    report = {"status": "project_mnn_host_converter_built", "schema_version": 1,
        "project_declared_commit": MNN_COMMIT, "project_contract_sha256": contract_hash,
        "source_manifest_sha256": sha256(args.output / "source-manifest.json"),
        "source_files": len(manifest), "tool_sha256": tool_hash,
        "internal_file_links_copied_as_regular_files": links,
        "commands": {"version": version, "configure": configure, "build": command},
        "artifact": {"path": "build/MNNConvert", "bytes": binary.stat().st_size, "sha256": sha256(binary)},
        "host_seconds": time.perf_counter() - started, "device_executed": False,
        "limits": ["Local cached source fingerprint plus project commit declaration; no new upstream archive verification.",
                   "CPU converter only; not an Android runtime or model-quality acceptance."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "source_files": len(manifest), "seconds": report["host_seconds"]}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
