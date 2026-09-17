"""固定 LibreOffice Android 源码和工具链的只读检查/显式配置入口。

不安装依赖，不下载源码，不复制 native 输出到 app。Windows 从仓库 .venv 启动，
通过结构化 wsl 参数调用已存在的 Linux 工具链；任何缺项都阻止执行 autogen。
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path, PurePosixPath


class BuildInputError(RuntimeError):
    pass


class Host:
    def __init__(self, distribution: str | None):
        self.distribution = distribution

    def run(self, arguments: list[str], cwd: str | None = None) -> subprocess.CompletedProcess[str]:
        prefix = []
        if self.distribution:
            prefix = ["wsl.exe", "--distribution", self.distribution]
            if cwd:
                prefix += ["--cd", cwd]
            prefix += ["--exec"]
        # 路径与参数始终分离；不通过 PowerShell/bash 字符串插值执行外部源码。
        return subprocess.run(
            prefix + arguments, cwd=None if self.distribution else cwd,
            text=True, encoding="utf-8", errors="replace", capture_output=True,
            check=False,
        )


def absolute_directory(value: str) -> str:
    path = PurePosixPath(value)
    if not path.is_absolute() or ".." in path.parts or "\x00" in value or "\n" in value:
        raise BuildInputError("source/ndk/sdk 必须是无父目录跳转的 Linux 绝对路径")
    return str(path)


def load_lock(path: Path) -> dict:
    lock = json.loads(path.read_text(encoding="utf-8"))
    if lock.get("schema") != 1 or not re.fullmatch(r"[0-9a-f]{40}", lock.get("commit", "")):
        raise BuildInputError("源码锁必须使用 schema 1 和完整 commit")
    if lock.get("abi") != "arm64-v8a" or lock.get("distro") != "LibreOfficeAndroidAarch64":
        raise BuildInputError("当前宿主只支持已审阅的 ARM64 Android 构建")
    if not re.fullmatch(r"\d+\.\d+\.\d+", lock.get("ndk_revision", "")):
        raise BuildInputError("NDK 必须固定完整版本")
    if lock.get("android_api") != 26 or lock.get("sdk_platform") != 35:
        raise BuildInputError("Android API/SDK 与已审阅构建不符")
    return lock


def inspect(host: Host, lock: dict, source: str, ndk: str, sdk: str) -> dict:
    errors = []
    facts = {}

    def check(name: str, arguments: list[str], expected: str | None = None, cwd: str | None = None):
        result = host.run(arguments, cwd)
        output = result.stdout.strip()
        if result.returncode != 0 or (expected is not None and output != expected):
            errors.append(name)
        return output

    check("仅支持 Linux 构建主机（Windows 使用 --wsl-distribution）", ["uname", "-s"], "Linux")
    check("构建主机必须是 x86_64", ["uname", "-m"], "x86_64")
    facts["commit"] = check("源码 commit 不匹配", ["git", "-C", source, "rev-parse", "HEAD"], lock["commit"])
    check("源码有已跟踪改动；请先审阅并固定补丁", ["git", "-C", source, "status", "--porcelain", "--untracked-files=no"], "")
    for relative in lock["source_inputs"]:
        check(f"缺少源码输入：{relative}", ["test", "-f", f"{source}/{relative}"])
    properties = check("缺少 NDK source.properties", ["cat", f"{ndk}/source.properties"])
    match = re.search(r"^Pkg\.Revision\s*=\s*(\S+)\s*$", properties, re.MULTILINE)
    facts["ndk_revision"] = match.group(1) if match else None
    if facts["ndk_revision"] != lock["ndk_revision"]:
        errors.append(f"NDK 版本必须为 {lock['ndk_revision']}")
    toolchain = f"{ndk}/toolchains/llvm/prebuilt/linux-x86_64/bin"
    for tool in ("clang", "llvm-ar", "llvm-readelf", "llvm-strip"):
        check(f"缺少可执行 Linux NDK 工具：{tool}", ["test", "-x", f"{toolchain}/{tool}"])
    check("缺少 SDK android.jar", ["test", "-f", f"{sdk}/platforms/android-{lock['sdk_platform']}/android.jar"])
    for tool in lock["host_tools"]:
        check(f"缺少宿主工具：{tool}", ["which", tool])
    for package in lock["host_pkg_config"]:
        check(f"缺少宿主开发库：{package}", ["pkg-config", "--exists", package])
    return {"ready": not errors, "facts": facts, "errors": errors, "packaging_status": lock["packaging_status"]}


def configure_arguments(lock: dict, ndk: str, sdk: str, jobs: int) -> list[str]:
    if jobs not in range(1, 65):
        raise BuildInputError("并行度必须在 1 到 64 之间")
    return [
        "./autogen.sh", f"--with-distro={lock['distro']}", f"--with-android-ndk={ndk}",
        f"--with-android-sdk={sdk}", f"--with-android-api-level={lock['android_api']}",
        "--enable-android-editing", "--with-vendor=Kiyori", "--with-android-package-name=com.kiyori",
        f"--with-parallelism={jobs}",
    ]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True)
    parser.add_argument("--ndk", required=True)
    parser.add_argument("--sdk", required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--jobs", type=int, default=8)
    parser.add_argument("--configure", action="store_true", help="检查通过后在指定源码目录执行 autogen")
    args = parser.parse_args()
    try:
        source, ndk, sdk = map(absolute_directory, (args.source, args.ndk, args.sdk))
        lock = load_lock(Path(__file__).with_name("source_lock.json"))
        arguments = configure_arguments(lock, ndk, sdk, args.jobs)
        host = Host(args.wsl_distribution)
        report = inspect(host, lock, source, ndk, sdk)
        report["configure_arguments"] = arguments
        print(json.dumps(report, ensure_ascii=False, indent=2), flush=True)
        if not report["ready"]:
            return 1
        if args.configure:
            result = host.run(arguments, cwd=source)
            print(result.stdout, end="")
            print(result.stderr, end="", file=sys.stderr)
            return result.returncode
        return 0
    except (BuildInputError, OSError, ValueError, KeyError) as failure:
        print(f"Office build inputs: {failure}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
