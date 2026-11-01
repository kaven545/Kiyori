"""用固定 NDK Clang/MSVC SDK 构建 QNN 模型 DLL，再离线编译 SM8850/v81 context。"""
from __future__ import annotations

import argparse
from contextlib import nullcontext
import hashlib
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import tarfile
import time


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def verify_constant_free(cpp):
    """不把丢失权重当作无常量：要求没有静态张量、权重包和外部raw符号。"""
    if cpp.with_suffix('.bin').exists():
        raise ValueError('constant-free graph must not have a model weight archive')
    net = json.loads(cpp.with_name(cpp.stem + '_net.json').read_text(encoding='utf-8'))
    if (any(row['type'] == 4 for row in net['graph']['tensors'].values()) or
            '_binary_obj_binary_' in cpp.read_text(encoding='utf-8')):
        raise ValueError('constant-free graph contains external/static tensor storage')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--model", type=Path, required=True, help="Converter generated .cpp")
    parser.add_argument("--visual-studio", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--resume-link", action="store_true", help="Recheck owned converter/raw inputs and relink a prior host build")
    parser.add_argument("--host-only", action="store_true", help="Build and verify one graph DLL for an explicit multi-graph context")
    parser.add_argument("--htp-timeout-seconds", type=int, help="Explicit resource-probe deadline; full model builds have no default deadline")
    parser.add_argument('--no-constants', action='store_true', help='Explicit audited graph without converter weight archive')
    args = parser.parse_args()
    if args.htp_timeout_seconds is not None and args.htp_timeout_seconds < 1:
        raise ValueError("HTP probe timeout must be positive")
    root = Path(__file__).resolve().parents[3]
    contract = json.loads((root / "toolchains.json").read_text(encoding="utf-8"))
    sdk, cpp, output, vs = (p.resolve() for p in (args.sdk, args.model, args.output, args.visual_studio))
    if (os.name != "nt" or output.exists() != args.resume_link or not cpp.is_file() or
            (not args.no_constants and not cpp.with_suffix(".bin").is_file())):
        raise ValueError("Requires Windows, converter outputs and a new output directory")
    if args.no_constants:
        verify_constant_free(cpp)
    if not (vs / f"VC/Tools/MSVC/{contract['windows']['msvcVersion']}").is_dir():
        raise ValueError("Visual Studio does not contain the pinned MSVC SDK")
    source_audit = json.loads((sdk / "source-audit.json").read_text(encoding="utf-8"))
    if source_audit["archive_sha256"] != "9b4ca798902f02a2543857f5de4d233830c044d19701b92fc66a12fdc292211f":
        raise ValueError("Requires the audited official QAIRT 2.51.0.260929 archive")
    rows = {row["path"]: row for row in source_audit["files"]}
    for key in ("bin/x86_64-windows-msvc/object-generator.exe", "bin/x86_64-windows-msvc/qnn-context-binary-generator.exe",
            "lib/x86_64-windows-msvc/QnnHtp.dll", "lib/x86_64-windows-msvc/QnnHtpNetRunExtensions.dll"):
        if digest(sdk / key) != rows[key]["sha256"]:
            raise ValueError("SDK input changed: " + key)
    sdk_root = Path("D:/01_Environment/Toolchains/Android")
    ndk = sdk_root / "ndk" / contract["android"]["ndk"]
    clang = ndk / "toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
    cmake = Path(f"D:/01_Environment/Toolchains/CMake/{contract['cmake']['version']}/cmake-{contract['cmake']['version']}-windows-x86_64/bin/cmake.exe")
    ninja = Path(f"D:/01_Environment/Tools/Ninja/{contract['ninja']['version']}/ninja.exe")
    if not all(p.is_file() for p in (clang, cmake, ninja)):
        raise ValueError("Pinned native host tools are missing")
    # SDK 默认 ClangCL 工具集在本机未安装。显式使用同一已固定 Clang 的 MSVC target，
    # 避免修改 SDK、降级工具链，或以 MSVC 编译不受支持的 C99 compound literals。
    def quote(value):
        return "'" + str(value).replace("'", "''") + "'"
    command = f"Import-Module {quote(vs / 'Common7/Tools/Microsoft.VisualStudio.DevShell.dll')}; Enter-VsDevShell -VsInstallPath {quote(vs)} -SkipAutomaticLocation -DevCmdArguments '-arch=x64 -host_arch=x64' | Out-Null; Get-ChildItem Env: | Where-Object Name -in @('PATH','INCLUDE','LIB','LIBPATH','WindowsSdkDir','WindowsSDKVersion','VCToolsInstallDir','VSINSTALLDIR') | Select-Object Name,Value | ConvertTo-Json -Compress"
    captured = subprocess.check_output(["powershell.exe", "-NoProfile", "-Command", command], text=True)
    environment = dict(os.environ)
    # DevShell 会输出欢迎文字；只解析最后的 JSON，不把进程环境写入日志或报告。
    line = next(line for line in reversed(captured.splitlines()) if line.startswith("[{"))
    environment.update({row["Name"].upper(): row["Value"] for row in json.loads(line)})
    environment["QNN_SDK_ROOT"] = str(sdk)
    environment["PATH"] = str(sdk / "lib/x86_64-windows-msvc") + os.pathsep + environment["PATH"]
    output.mkdir(parents=True, exist_ok=args.resume_link)
    started = time.perf_counter()
    logs = {}
    def run(label, command):
        print(label, flush=True)
        path = output / (label + ".log")
        index = 1
        while path.exists():
            path = output / f"{label}-{index:02d}.log"; index += 1
        logs[label] = path.name
        with path.open("xb") as log:
            # 期限作用于实际HTP子进程，避免只终止外层Python而遗留编译任务。
            subprocess.run([str(arg) for arg in command], cwd=output, env=environment, stdout=log,
                stderr=subprocess.STDOUT, check=True, timeout=args.htp_timeout_seconds if label == "htp" else None)
    raw, objects, source = output / "raw", output / "objects", output / "source"
    for directory in (raw, objects, source):
        directory.mkdir(exist_ok=args.resume_link)
    names = set(); raw_records = {}
    with (nullcontext(()) if args.no_constants else tarfile.open(cpp.with_suffix(".bin"))) as archive:
        for entry in archive:
            name = Path(entry.name)
            if not entry.isfile() or name.name != entry.name or not re.fullmatch(r"[A-Za-z0-9_]+\.raw", entry.name) or entry.name in names:
                raise ValueError("Unexpected model weight archive member")
            names.add(entry.name)
            with archive.extractfile(entry) as value:
                expected_hash = hashlib.file_digest(value, "sha256").hexdigest()
            target = raw / name
            if args.resume_link:
                if target.is_symlink() or not target.is_file() or target.stat().st_size != entry.size or digest(target) != expected_hash:
                    raise ValueError("Owned raw input changed: " + entry.name)
            else:
                with archive.extractfile(entry) as value, target.open("xb") as destination:
                    shutil.copyfileobj(value, destination, 1024 * 1024)
            raw_records[name.stem] = (entry.size, expected_hash)
    if not names and not args.no_constants:
        raise ValueError("Empty model weight archive")
    # 此 SDK 工具会自行给输出路径加 cwd，传绝对路径会重复拼接盘符。
    if args.resume_link:
        if digest(source / "QnnNetworkModel.cpp") != digest(cpp):
            raise ValueError("Owned generated model source changed")
        if {p.stem for p in objects.glob("*.o")} != set(raw_records):
            raise ValueError("Owned model object coverage changed")
    elif raw_records:
        run("objects", [sdk / "bin/x86_64-windows-msvc/object-generator.exe", raw, "windows-x86_64", objects.relative_to(output)])
    for relative in ("jni/QnnModel.cpp", "jni/QnnWrapperUtils.cpp", "jni/windows/QnnModelPal.cpp",
            "jni/QnnModel.hpp", "jni/QnnModelPal.hpp", "jni/QnnTypeMacros.hpp", "jni/QnnWrapperUtils.hpp"):
        target = source / Path(relative).name
        original = sdk / "share/QNN/converter" / relative
        if args.resume_link:
            if target.is_symlink() or digest(target) != digest(original):
                raise ValueError("Owned SDK wrapper source changed")
        else:
            shutil.copyfile(original, target)
    if not args.resume_link:
        shutil.copyfile(cpp, source / "QnnNetworkModel.cpp")
    # 同字节的常量可共用只读存储；仅链接符号别名，保留 SDK 原始 C++、图名、形状和权重值。
    # 大图重复的 RoPE 常量会使 Windows 宿主 DLL 无法装载，不能靠编译退出码报告成功。
    canonical, aliases = {}, {}
    for name, identity in sorted(raw_records.items()):
        if identity in canonical:
            aliases[name] = canonical[identity]
        else:
            canonical[identity] = name
    object_lines = "\n".join(f'    "${{CMAKE_CURRENT_LIST_DIR}}/../objects/{name}.o"' for name in canonical.values())
    alias_lines = "\n".join(f'#pragma comment(linker, "/alternatename:_binary_obj_binary_{name}_raw_{suffix}=_binary_obj_binary_{target}_raw_{suffix}")'
        for name, target in aliases.items() for suffix in ("start", "end", "size"))
    # MSVC 不展开嵌套 response file。用小对象的 .drectve 承载别名，避免命令行长度上限。
    (source / "aliases.cpp").write_text(alias_lines + "\n", encoding="ascii", newline="\n")
    (source / "CMakeLists.txt").write_text('''cmake_minimum_required(VERSION 4.4)
project(anima_global_qnn LANGUAGES CXX)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_MSVC_RUNTIME_LIBRARY MultiThreaded)
set(OBJECTS
''' + object_lines + '''
)
add_library(model SHARED QnnModel.cpp QnnModelPal.cpp QnnWrapperUtils.cpp QnnNetworkModel.cpp aliases.cpp ${OBJECTS})
target_include_directories(model PRIVATE "$ENV{QNN_SDK_ROOT}/include/QNN")
target_compile_definitions(model PRIVATE "QNN_API=__declspec(dllexport)")
target_compile_options(model PRIVATE -Wno-c99-designator)
''', encoding="utf-8", newline="\n")
    run("configure", [cmake, "-S", source, "-B", output / "build", "-G", "Ninja", f"-DCMAKE_MAKE_PROGRAM={ninja}", "-DCMAKE_BUILD_TYPE=Release",
        f"-DCMAKE_CXX_COMPILER={clang}", "-DCMAKE_CXX_COMPILER_TARGET=x86_64-pc-windows-msvc", "-DCMAKE_LINKER_TYPE=MSVC"])
    run("build", [cmake, "--build", output / "build"])
    import ctypes
    library = ctypes.WinDLL(str(output / "build/model.dll"))
    free = ctypes.WinDLL("kernel32", use_last_error=True).FreeLibrary
    free.argtypes = [ctypes.c_void_p]; free.restype = ctypes.c_int
    if not free(library._handle):
        raise ctypes.WinError(ctypes.get_last_error())
    graph_name = cpp.stem
    config = output / "htp-v81.json"
    config.write_text(json.dumps({"graphs": [{"graph_names": [graph_name], "vtcm_mb": 8, "O": 3}], "devices": [{"soc_id": 87, "dsp_arch": "v81"}]}), encoding="utf-8")
    extension = output / "extension.json"
    extension.write_text(json.dumps({"backend_extensions": {"shared_library_path": str(sdk / "lib/x86_64-windows-msvc/QnnHtpNetRunExtensions.dll"), "config_file_path": str(config)}}), encoding="utf-8")
    if not args.host_only:
        run("htp", [sdk / "bin/x86_64-windows-msvc/qnn-context-binary-generator.exe", "--model", output / "build/model.dll", "--backend", sdk / "lib/x86_64-windows-msvc/QnnHtp.dll",
            "--binary_file", graph_name, "--output_dir", output / "context", "--config_file", extension, "--log_level", "info"])
    binary = output / "build/model.dll" if args.host_only else output / "context" / (graph_name + ".bin")
    if not binary.is_file() or binary.stat().st_size == 0:
        raise ValueError("HTP compilation did not produce a context")
    report = {"schema": 1, "sdk_archive_sha256": source_audit["archive_sha256"], "toolchains_sha256": digest(root / "toolchains.json"),
        "model_cpp_sha256": digest(cpp), "model_data_sha256": None if args.no_constants else digest(cpp.with_suffix(".bin")), "source_sha256": digest(Path(__file__)),
        "constant_free": args.no_constants,
        "soc": "SM8850", "soc_id": 87, "htp_arch": "v81", "graph_name": graph_name,
        "htp_compiled": not args.host_only, "seconds": time.perf_counter() - started,
        "constant_aliases": aliases, "constant_bytes_saved": sum(raw_records[name][0] for name in aliases),
        "host_dll_bytes": (output / "build/model.dll").stat().st_size, "host_dll_sha256": digest(output / "build/model.dll"), "host_load_verified": True,
        "logs": {name: {"file": file, "sha256": digest(output / file)} for name, file in logs.items()},
        "artifact": {"file": binary.name, "bytes": binary.stat().st_size, "sha256": digest(binary)}, "device_executed": False}
    (output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report), flush=True)


if __name__ == "__main__":
    main()
