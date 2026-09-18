"""固定 LibreOffice Android 源码和工具链的只读检查/显式配置入口。

不安装依赖，不下载源码，不复制 native 输出到 app。Windows 从仓库 .venv 启动，
通过结构化 wsl 参数调用已存在的 Linux 工具链；任何缺项都阻止执行 autogen。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path, PurePosixPath


class BuildInputError(RuntimeError):
    pass


LINUX_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"


class Host:
    def __init__(self, distribution: str | None):
        self.distribution = distribution

    def run(self, arguments: list[str], cwd: str | None = None,
            input_bytes: bytes | None = None, *, stream: bool = False) -> subprocess.CompletedProcess[str]:
        prefix = []
        if self.distribution:
            prefix = ["wsl.exe", "--distribution", self.distribution]
            if cwd:
                prefix += ["--cd", cwd]
            # WSL 默认把整个 Windows PATH 追加进来。LibreOffice configure.ac 只要同时看到
            # WSL_DISTRO_NAME 和 PATH 里的 mingw64/clangarm64，就切换成“WSL 仅作 Windows 构建助手”
            # 并要求 strawberry-perl-portable，Android 配置随即失败。构建输入不能取决于调用方
            # 所在的 Windows shell，因此固定 Linux PATH；NDK/SDK 仍按绝对路径显式传入。
            prefix += ["--exec", "/usr/bin/env", f"PATH={LINUX_PATH}"]
        # 路径与参数始终分离；不通过 PowerShell/bash 字符串插值执行外部源码。
        result = subprocess.run(
            prefix + arguments, cwd=None if self.distribution else cwd,
            input=input_bytes, capture_output=not stream, check=False,
        )
        # 补丁必须逐字节送到 git，不经过 Windows 文本流的 CRLF 转换。
        return subprocess.CompletedProcess(result.args, result.returncode,
            (result.stdout or b"").decode("utf-8", errors="replace"), (result.stderr or b"").decode("utf-8", errors="replace"))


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
    patches = source_patches(lock)
    for patch in patches:
        for key in ("sha256", "upstream_sha256", "patched_sha256"):
            if not re.fullmatch(r"[0-9a-f]{64}", patch.get(key, "")):
                raise BuildInputError("原生补丁与前后源码必须固定 SHA-256")
        for key in ("path", "source_path"):
            value = patch.get(key, "")
            if not value or PurePosixPath(value).is_absolute() or any(
                    part in ("", ".", "..") for part in value.split("/")) or re.search(r"[\\\s:]", value):
                raise BuildInputError("补丁路径必须是无跳转的相对路径")
        if patch["upstream_sha256"] == patch["patched_sha256"]:
            raise BuildInputError("补丁前后摘要不能相同")
    for key in ("path", "source_path"):
        if len({patch[key] for patch in patches}) != len(patches):
            raise BuildInputError("锁定补丁不能重复修改同一文件或复用补丁路径")
    return lock


def source_patches(lock: dict) -> list[dict]:
    return [lock.get("source_patch", {})] + lock.get("additional_patches", [])


def locked_patch(lock: dict, directory: Path | None = None) -> bytes:
    return b"".join(locked_patch_file(patch, directory) for patch in source_patches(lock))


def locked_patch_file(patch: dict, directory: Path | None = None) -> bytes:
    base = (directory or Path(__file__).parent).resolve()
    path = base / patch["path"]
    if path.is_symlink() or not path.resolve().is_relative_to(base):
        raise BuildInputError("补丁文件不能通过链接越出构建工具目录")
    content = path.read_bytes()
    if hashlib.sha256(content).hexdigest() != patch["sha256"]:
        raise BuildInputError("加载策略补丁摘要不匹配")
    target = patch["source_path"]
    headers = [line for line in content.decode("utf-8").splitlines() if line.startswith("diff --git ")]
    if headers != [f"diff --git a/{target} b/{target}"]:
        raise BuildInputError("加载策略补丁只能修改锁定的源文件")
    return content


def source_patch_state(host: Host, lock: dict, source: str) -> str:
    states = source_patch_states(host, lock, source)
    return "applied" if all(state == "applied" for state in states.values()) else "required"


def source_patch_states(host: Host, lock: dict, source: str) -> dict[str, str]:
    """允许精确基线或完整锁定补丁，绝不以忽略脏文件的方式放行配置。"""
    def read(arguments: list[str]) -> str:
        result = host.run(arguments)
        if result.returncode != 0:
            raise BuildInputError(f"无法核验原生源码：{arguments[0]}")
        return result.stdout

    if read(["git", "-C", source, "rev-parse", "HEAD"]).strip() != lock["commit"]:
        raise BuildInputError("源码 commit 不匹配")
    patches = source_patches(lock)
    changed = set(filter(None, read(["git", "-C", source, "diff", "HEAD", "--name-only", "-z", "--"]).split("\0")))
    if changed - {patch["source_path"] for patch in patches}:
        raise BuildInputError("源码有锁定补丁以外的已跟踪改动")
    if read(["git", "-C", source, "diff", "HEAD", "--summary", "--"]):
        raise BuildInputError("源码包含文件模式或路径变化")
    # git 的内容 diff 不足以排除工作文件被同内容链接替换。
    states = {}
    for patch in patches:
        relative = patch["source_path"]
        parts = PurePosixPath(relative).parts
        for index in range(1, len(parts) + 1):
            result = host.run(["test", "-L", f"{source}/{'/'.join(parts[:index])}"])
            if result.returncode != 1:
                raise BuildInputError("补丁目标及其父目录不能是符号链接")
        output = read(["sha256sum", "--", f"{source}/{relative}"]).split()
        if not output or not re.fullmatch(r"[0-9a-f]{64}", output[0]):
            raise BuildInputError("无法获取补丁目标的 SHA-256")
        fingerprint = output[0]
        if fingerprint == patch["patched_sha256"] and relative in changed:
            states[relative] = "applied"
        elif fingerprint == patch["upstream_sha256"] and relative not in changed:
            states[relative] = "required"
        else:
            raise BuildInputError("原生源码不是完整基线或锁定补丁，拒绝覆盖")
    return states


def apply_source_patch(host: Host, lock: dict, source: str) -> str:
    # 先验证全部补丁，再一次性应用尚未应用的完整补丁，允许从旧锁的已审阅状态续接。
    content = locked_patch(lock)
    states = source_patch_states(host, lock, source)
    if all(state == "applied" for state in states.values()):
        return "applied"
    if any(state == "applied" for state in states.values()):
        content = b"".join(locked_patch_file(patch) for patch in source_patches(lock)
                           if states[patch["source_path"]] == "required")
    arguments = ["git", "-C", source, "apply", "--whitespace=error-all"]
    checked = host.run(arguments + ["--check", "-"], input_bytes=content)
    if checked.returncode != 0:
        raise BuildInputError("加载策略补丁无法应用；源码未修改")
    # 不使用 --reject、--3way、--index；git apply 默认整份成功或整份拒绝，保留用户 index。
    applied = host.run(arguments + ["-"], input_bytes=content)
    if applied.returncode != 0:
        raise BuildInputError("加载策略补丁应用失败；请检查源码，不自动重试或回滚")
    if source_patch_state(host, lock, source) != "applied":
        raise BuildInputError("补丁应用后的源码校验失败，禁止配置")
    return "applied"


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
    try:
        locked_patch(lock)
        facts["source_patch"] = source_patch_state(host, lock, source)
        if facts["source_patch"] != "applied":
            errors.append("必须先显式 --apply-patches 应用锁定的加载策略补丁")
    except (BuildInputError, OSError, ValueError) as failure:
        facts["source_patch"] = "invalid"
        errors.append(str(failure))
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


def build_arguments(jobs: int) -> list[str]:
    """configure 产生的顶层 Makefile 才是真实构建入口；这里不重复上游目标定义。"""
    if jobs not in range(1, 65):
        raise BuildInputError("并行度必须在 1 到 64 之间")
    # 上游默认 all 还启动 Viewer 的独立 Gradle/签名/UI；Kiyori 只消费 link-so 核心及资源。
    # Make 命令行变量向递归 make 和 recipe 环境传递，覆盖 config_host.mk 的空默认值。
    return ["/usr/bin/make", f"-j{jobs}", "ENABLE_ANDROID_LOK=TRUE"]


def configure_arguments(lock: dict, ndk: str, sdk: str, jobs: int) -> list[str]:
    if jobs not in range(1, 65):
        raise BuildInputError("并行度必须在 1 到 64 之间")
    # autogen.sh 没有 shebang：它以 `:` 开头，再用 `eval 'exec perl -S $0' if 0;` 转交 perl。
    # 交互 shell 靠 ENOEXEC 回退到 /bin/sh 才能运行它，而 `wsl --exec` 直接 execvpe 会
    # 报 Exec format error。这里显式给出解释器，参数仍是数组，不引入 shell 字符串解释。
    return [
        "/bin/sh", "./autogen.sh", f"--with-distro={lock['distro']}", f"--with-android-ndk={ndk}",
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
    parser.add_argument("--apply-patches", action="store_true", help="显式应用锁定的原生加载策略补丁；不安装依赖")
    parser.add_argument("--build", action="store_true", help="在已配置的源码目录执行 make；不打包、不复制产物")
    args = parser.parse_args()
    try:
        source, ndk, sdk = map(absolute_directory, (args.source, args.ndk, args.sdk))
        lock = load_lock(Path(__file__).with_name("source_lock.json"))
        arguments = configure_arguments(lock, ndk, sdk, args.jobs)
        host = Host(args.wsl_distribution)
        if args.apply_patches:
            apply_source_patch(host, lock, source)
        report = inspect(host, lock, source, ndk, sdk)
        report["configure_arguments"] = arguments
        print(json.dumps(report, ensure_ascii=False, indent=2), flush=True)
        if not report["ready"]:
            return 1
        for requested, command in ((args.configure, arguments), (args.build, build_arguments(args.jobs))):
            if not requested:
                continue
            # 长构建逐步写入调用者日志，不把数十分钟的编译输出一直留在内存、结束时才发布。
            result = host.run(command, cwd=source, stream=True)
            print(result.stdout, end="")
            print(result.stderr, end="", file=sys.stderr)
            # configure 失败时不得继续 make，否则会在陈旧配置上产出无法追溯的产物。
            if result.returncode != 0:
                return result.returncode
        return 0
    except (BuildInputError, OSError, ValueError, KeyError) as failure:
        print(f"Office build inputs: {failure}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
