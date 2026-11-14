"""Check pinned tool presence and actual build declarations; no installs or device access."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import tomllib


# Temurin 的 CPU/PSU 修订可以有五段（如 27.0.1.0.2+1）；仍拒绝预发布和浮动版本。
RELEASE = re.compile(r"\d+(?:\.\d+){0,4}(?:\+\d+)?\Z")


def read_contract(repository: Path) -> dict:
    contract = json.loads((repository / "toolchains.json").read_text(encoding="utf-8"))
    if contract.get("schemaVersion") != 1:
        raise ValueError("Unsupported toolchain contract schema")
    for section, field in (
        ("flutter", "version"), ("flutter", "dartVersion"), ("rust", "version"),
        ("flutterRustBridge", "version"), ("android", "agp"), ("android", "kotlin"),
        ("android", "gradle"), ("android", "ndk"), ("jdk", "version"),
        ("cmake", "version"), ("ninja", "version"), ("python", "version"), ("python", "pipVersion"),
        ("node", "version"), ("go", "version"), ("windows", "visualStudioVersion"),
        ("windows", "msvcVersion"), ("windows", "sdkVersion"), ("windows", "sdkPlatformVersion"),
    ):
        value = contract[section][field]
        if not isinstance(value, str) or not RELEASE.fullmatch(value):
            raise ValueError(f"Stable exact version required: {section}.{field}")
    if contract["flutter"]["channel"] != "stable":
        raise ValueError("Flutter must use the stable channel")
    return contract


def build_declaration_checks(repository: Path, contract: dict) -> list[dict]:
    checks = []
    versions = tomllib.loads((repository / "gradle/libs.versions.toml").read_text(encoding="utf-8"))["versions"]
    for key in ("agp", "kotlin"):
        expected = contract["android"][key]
        checks.append({"name": f"host.{key}", "expected": expected, "actual": versions[key], "ok": versions[key] == expected})
    wrapper = (repository / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8")
    for name, expected in (("gradle", f"gradle-{contract['android']['gradle']}-bin.zip"), ("gradleSha256", contract["android"]["gradleDistributionSha256"])):
        checks.append({"name": f"host.{name}", "expected": expected, "ok": expected in wrapper})
    properties = (repository / "gradle.properties").read_text(encoding="utf-8")
    expected = f"kiyori.android.ndkVersion={contract['android']['ndk']}"
    checks.append({"name": "host.ndk", "expected": expected, "ok": expected in properties.splitlines()})
    app_build = (repository / "apps/android/build.gradle.kts").read_text(encoding="utf-8")
    # 两个 Android JNI 任务与 JVM 回归的真实 JNI 都必须核对；只匹配第一处会漏掉半升级。
    rust_versions = re.findall(r'rustToolchain\.set\("([^"]+)"\)', app_build)
    expected_rust = contract["rust"]["version"]
    checks.append({"name": "host.androidJniRust", "expected": [expected_rust, expected_rust],
                   "actual": rust_versions, "ok": rust_versions == [expected_rust, expected_rust]})
    host_rust = re.findall(r'args\("\+([^"]+)", "build", "--locked", "-p", "kiyori_runtime_jni"', app_build)
    checks.append({"name": "host.testJniRust", "expected": [expected_rust],
                   "actual": host_rust, "ok": host_rust == [expected_rust]})
    expected = f"kiyori.android.cmakeVersion={contract['cmake']['version']}"
    root_build = (repository / "build.gradle.kts").read_text(encoding="utf-8")
    checks.append({"name": "host.cmakeConvention", "expected": expected,
                   "ok": expected in properties.splitlines() and
                   'dsl.externalNativeBuild.cmake.version = selectedCmake.get()' in root_build and
                   'extensions.configure<LibraryAndroidComponentsExtension>' in root_build and
                   'extensions.configure<ApplicationAndroidComponentsExtension>' in root_build})
    # The fixed terminal gitlink is deliberately overridden through the reviewed root convention.
    # This static check is not a substitute for inspecting the resulting CMake cache/build command.
    for base, pattern in ((repository / "apps/android", "build.gradle.kts"), (repository / "libraries", "*/build.gradle.kts")):
        for build in base.glob(pattern):
            if build.parent.name == "terminal":
                continue
            text = build.read_text(encoding="utf-8")
            for version in re.findall(r'version\s*=\s*"(\d+\.\d+\.\d+)"', text):
                if "cmake" in text and version != contract["cmake"]["version"]:
                    checks.append({"name": f"host.cmake:{build.relative_to(repository).as_posix()}", "expected": contract["cmake"]["version"], "actual": version, "ok": False})
    return checks


def command_check(name: str, executable: Path, arguments: list[str], expected: str, *, machine_json: bool = False) -> dict:
    result = {"name": name, "path": str(executable), "expected": expected, "ok": False}
    if not executable.is_file():
        result["error"] = "missing_pinned_executable"
        return result
    try:
        invocation = [str(executable), *arguments]
        if executable.suffix.lower() in {".bat", ".cmd"}:
            invocation = ["cmd.exe", "/d", "/c", *invocation]
        process = subprocess.run(invocation, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=60)
        # Flutter 的机器协议只在 stdout；启动锁/更新提示可写入 stderr。
        # 合并两条流会把有效 JSON 变成 Extra data，诊断仍独立保留，不能截断后假装可解析。
        output = (process.stdout if machine_json else process.stdout + process.stderr).strip()
        if process.stderr.strip():
            result["stderr"] = process.stderr.strip()[:2000]
        result["exitCode"] = process.returncode
        # Command version output contains public metadata only, and stays bounded.
        result["actual"] = output[:2000]
        version_pattern = rf"(?<![\d.]){re.escape(expected)}(?![\d.])"
        result["ok"] = process.returncode == 0 and re.search(version_pattern, output) is not None
    except (OSError, subprocess.TimeoutExpired) as error:
        result["error"] = type(error).__name__
    return result


def windows_file_version(path: Path) -> str | None:
    if not path.is_file() or sys.platform != "win32":
        return None
    import ctypes
    from ctypes import wintypes

    version = ctypes.WinDLL("version", use_last_error=True)
    version.GetFileVersionInfoSizeW.argtypes = [wintypes.LPCWSTR, ctypes.POINTER(wintypes.DWORD)]
    version.GetFileVersionInfoW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD, wintypes.LPVOID]
    version.VerQueryValueW.argtypes = [wintypes.LPCVOID, wintypes.LPCWSTR, ctypes.POINTER(wintypes.LPVOID), ctypes.POINTER(wintypes.UINT)]
    ignored = wintypes.DWORD()
    size = version.GetFileVersionInfoSizeW(str(path), ctypes.byref(ignored))
    if not size:
        return None
    buffer = ctypes.create_string_buffer(size)
    if not version.GetFileVersionInfoW(str(path), 0, size, buffer):
        return None
    address, length = wintypes.LPVOID(), wintypes.UINT()
    if not version.VerQueryValueW(buffer, "\\", ctypes.byref(address), ctypes.byref(length)) or length.value < 52:
        return None
    info = ctypes.cast(address, ctypes.POINTER(wintypes.DWORD))
    if info[0] != 0xFEEF04BD:
        return None
    return ".".join(str(value) for value in (info[2] >> 16, info[2] & 0xFFFF, info[3] >> 16, info[3] & 0xFFFF))


def rust_toolchain_checks(repository: Path, contract: dict) -> list[dict]:
    toolchain = tomllib.loads((repository / "rust-toolchain.toml").read_text(encoding="utf-8"))["toolchain"]
    local = repository / "crates/kiyori_ffi/rust-toolchain.toml"
    local_toolchain = tomllib.loads(local.read_text(encoding="utf-8")).get("toolchain") if local.is_file() else None
    return [
        {"name": "rust.workspaceToolchain", "ok": toolchain["channel"] == contract["rust"]["version"] and set(contract["rust"]["targets"]) <= set(toolchain["targets"])},
        {"name": "rust.nativeAssetsToolchain", "ok": local_toolchain == toolchain},
    ]


def inspect_environment(repository: Path, environment: Path, platform: str) -> dict:
    contract = read_contract(repository)
    flutter = environment / "Toolchains/Flutter" / contract["flutter"]["version"] / "flutter"
    rust = environment / "Toolchains/Rust/cargo/bin"
    checks = [
        command_check("flutter", flutter / "bin/flutter.bat", ["--version", "--machine"], contract["flutter"]["version"], machine_json=True),
        command_check("rust", rust / "rustc.exe", [f"+{contract['rust']['version']}", "--version"], contract["rust"]["version"]),
        command_check("python.venv", repository / ".venv/Scripts/python.exe", ["--version"], contract["python"]["version"]),
        command_check("python.pip", repository / ".venv/Scripts/python.exe", ["-m", "pip", "--version"], contract["python"]["pipVersion"]),
        command_check("cargo", rust / "cargo.exe", [f"+{contract['rust']['version']}", "--version"], contract["rust"]["version"]),
        command_check("frb.codegen", environment / "Tools/FlutterRustBridge" / contract["flutterRustBridge"]["version"] / "bin/flutter_rust_bridge_codegen.exe", ["--version"], contract["flutterRustBridge"]["version"]),
        command_check("ninja", environment / "Tools/Ninja" / contract["ninja"]["version"] / "ninja.exe", ["--version"], contract["ninja"]["version"]),
    ]
    flutter_check = checks[0]
    if flutter_check["ok"]:
        actual = json.loads(flutter_check["actual"])
        flutter_check["ok"] = actual.get("channel") == "stable" and actual.get("frameworkVersion") == contract["flutter"]["version"] and actual.get("dartSdkVersion", "").split()[0] == contract["flutter"]["dartVersion"]
    checks += rust_toolchain_checks(repository, contract)
    targets = subprocess.run([str(rust / "rustup.exe"), "target", "list", "--installed", "--toolchain", contract["rust"]["version"]], capture_output=True, text=True, encoding="utf-8", timeout=30)
    checks.append({"name": "rust.targets", "actual": targets.stdout.splitlines(), "ok": targets.returncode == 0 and set(contract["rust"]["targets"]) <= set(targets.stdout.splitlines())})
    if platform == "android":
        checks += build_declaration_checks(repository, contract)
        sdk = environment / "Toolchains/Android"
        checks += [
            command_check("jdk", environment / "Toolchains/Java" / contract["jdk"]["directory"] / "bin/java.exe", ["--version"], contract["jdk"]["version"]),
            command_check("cmake", environment / "Toolchains/CMake" / contract["cmake"]["version"] / f"cmake-{contract['cmake']['version']}-windows-x86_64/bin/cmake.exe", ["--version"], contract["cmake"]["version"]),
            command_check("node", environment / "Toolchains/NodeJS" / f"node-v{contract['node']['version']}-win-x64/node.exe", ["--version"], contract["node"]["version"]),
            command_check("npm", environment / "Toolchains/NodeJS" / f"node-v{contract['node']['version']}-win-x64/npm.cmd", ["--version"], contract["node"]["npmVersion"]),
            command_check("go", environment / "Toolchains/Go" / f"go{contract['go']['version']}/go/bin/go.exe", ["version"], contract["go"]["version"]),
        ]
        for name, metadata, expected in (
            ("ndk", sdk / "ndk" / contract["android"]["ndk"] / "source.properties", contract["android"]["ndk"]),
            ("sdk.commandLineTools", sdk / "cmdline-tools" / contract["android"]["commandLineTools"] / "source.properties", contract["android"]["commandLineTools"]),
            ("sdk.platformTools", sdk / "platform-tools/source.properties", contract["android"]["platformTools"]),
        ):
            actual = metadata.read_text(encoding="utf-8") if metadata.is_file() else ""
            checks.append({"name": name, "path": str(metadata), "expected": expected, "ok": re.search(rf"Pkg.Revision\s*=\s*{re.escape(expected)}\s*(?:\n|$)", actual) is not None})
    if platform == "windows":
        sdk_root = Path(contract["windows"]["sdkRoot"])
        sdk_platform = contract["windows"]["sdkPlatformVersion"]
        sdk_actual = windows_file_version(sdk_root / f"bin/{sdk_platform}/x64/rc.exe")
        checks.append({"name": "windows.sdk", "expected": contract["windows"]["sdkVersion"], "actual": sdk_actual, "path": str(sdk_root), "ok": sdk_actual == contract["windows"]["sdkVersion"] and all((sdk_root / part).is_file() for part in (f"Include/{sdk_platform}/um/Windows.h", f"Lib/{sdk_platform}/um/x64/kernel32.lib", f"bin/{sdk_platform}/x64/rc.exe"))})
        vswhere = Path("C:/Program Files (x86)/Microsoft Visual Studio/Installer/vswhere.exe")
        check = {"name": "windows.visualStudio", "expected": contract["windows"]["visualStudioVersion"], "ok": False}
        if vswhere.is_file():
            # 显式要求 vswhere 输出 UTF-8，保留本地化字段；不能靠替换损坏字节掩盖编码错误。
            result = subprocess.run([str(vswhere), "-products", "*", "-latest", "-requires", "Microsoft.VisualStudio.Workload.VCTools", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64", "Microsoft.VisualStudio.Component.VC.CMake.Project", "-format", "json", "-utf8"], capture_output=True, text=True, encoding="utf-8", timeout=30)
            installations = json.loads(result.stdout or "[]")
            if installations:
                item = installations[0]
                check.update(actual=item.get("catalog", {}).get("productDisplayVersion"), channel=item.get("channelId"), path=item.get("installationPath"))
                check["ok"] = result.returncode == 0 and not item.get("isPrerelease", True) and check["actual"] == check["expected"] and check["channel"] == contract["windows"]["visualStudioChannel"]
        checks.append(check)
        checks.append(command_check("cmake", environment / "Toolchains/CMake" / contract["cmake"]["version"] / f"cmake-{contract['cmake']['version']}-windows-x86_64/bin/cmake.exe", ["--version"], contract["cmake"]["version"]))
    return {"observedOn": contract["observedOn"], "platform": platform, "ready": all(check["ok"] for check in checks), "checks": checks, "evidence": "local_tool_and_declaration_checks_only"}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--environment-root", type=Path, default=Path("D:/01_Environment"))
    parser.add_argument("--platform", choices=("shared", "android", "windows"), default="shared")
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    try:
        report = inspect_environment(args.repository.resolve(), args.environment_root.resolve(), args.platform)
    except (ValueError, KeyError, OSError, subprocess.TimeoutExpired) as error:
        report = {"ready": False, "error": str(error)}
    encoded = json.dumps(report, ensure_ascii=False, indent=2)
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(encoded + "\n", encoding="utf-8", newline="\n")
    print(encoded)
    return 0 if report["ready"] else 1


if __name__ == "__main__":
    sys.exit(main())
