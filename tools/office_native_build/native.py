"""核验真实 ARM64 办公依赖并生成与资源清单绑定的本地 APK 输入。"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

try:
    from . import prepare, resources
except ImportError:
    import prepare
    import resources


SYSTEM_LIBRARIES = frozenset({"libc.so", "libdl.so", "libm.so", "liblog.so", "libz.so",
                              "libandroid.so", "libjnigraphics.so", "libGLESv2.so"})
BOOTSTRAP_SYMBOLS = {"libreofficekit_initialize", "libreofficekit_hook_2", "libreofficekit_set_javavm"}


def readelf(tool: Path, path: Path, *arguments: str) -> str:
    return subprocess.run([str(tool), *arguments, "-W", str(path)], check=True,
                          capture_output=True, text=True, errors="strict").stdout


def symbols(text: str) -> tuple[set[str], set[str]]:
    """弱未定义符号可为空；强引用必须由实际依赖图提供，保留版本名称供匹配。"""
    imports, exports = set(), set()
    for line in text.splitlines():
        fields = line.split()
        if len(fields) < 8 or not fields[0].rstrip(":").isdigit():
            continue
        if fields[4] not in {"GLOBAL", "WEAK", "UNIQUE"}:
            continue
        name = fields[7]
        if fields[6] == "UND":
            if fields[4] != "WEAK":
                imports.add(name)
        elif fields[5] in {"DEFAULT", "PROTECTED"}:
            exports.add(name.replace("@@", "@"))
            # 默认版本也可满足未指定版本的引用，非默认版本不能冒充默认导出。
            if "@@" in name:
                exports.add(name.split("@@", 1)[0])
    return imports, exports


def inspect_elf(path: Path, tool: Path, minimum_alignment: int) -> dict:
    header = readelf(tool, path, "-h")
    for pattern in (r"Class:\s+ELF64", r"Data:\s+2's complement, little endian",
                    r"Machine:\s+AArch64", r"Type:\s+DYN"):
        if not re.search(pattern, header):
            raise prepare.BuildInputError(f"非 Android ARM64 共享库：{path.name}")
    dynamic = readelf(tool, path, "-d")
    sonames = re.findall(r"\(SONAME\).*\[([^\]]+)\]", dynamic)
    if sonames != [path.name] or re.search(r"\((RPATH|RUNPATH|TEXTREL)\)", dynamic):
        raise prepare.BuildInputError(f"SONAME/加载路径不符合合同：{path.name}")
    alignments = [int(line.split()[-1], 16) for line in readelf(tool, path, "-l").splitlines()
                  if line.lstrip().startswith("LOAD ")]
    if not alignments or any(value < minimum_alignment for value in alignments):
        raise prepare.BuildInputError(f"ELF LOAD 未达到 16 KiB：{path.name} {alignments}")
    imports, exports = symbols(readelf(tool, path, "--dyn-syms"))
    return {"needed": set(re.findall(r"\(NEEDED\).*\[([^\]]+)\]", dynamic)),
            "imports": imports, "exports": exports, "load_alignments": alignments}


def audit_closure(libraries: dict[str, Path], tool: Path, api_libraries: Path, lock: dict) -> list[dict]:
    if set(libraries) != set(lock["native_outputs"]):
        raise prepare.BuildInputError("办公库集合与 source lock 不符")
    metadata = {name: inspect_elf(path, tool, lock["minimum_elf_load_alignment"])
                for name, path in libraries.items()}
    core = metadata["liblo-native-code.so"]
    if "libc++_shared.so" not in core["needed"] or not BOOTSTRAP_SYMBOLS <= core["exports"]:
        raise prepare.BuildInputError("办公核心缺少共享 C++ 依赖或 bootstrap 导出")
    system = {}
    for name, item in metadata.items():
        unknown = item["needed"] - metadata.keys() - SYSTEM_LIBRARIES
        if unknown:
            raise prepare.BuildInputError(f"未声明的原生依赖：{name}: {sorted(unknown)}")
        for dependency in item["needed"] & SYSTEM_LIBRARIES:
            if dependency not in system:
                stub = api_libraries / dependency
                if not stub.is_file():
                    raise prepare.BuildInputError(f"API {lock['android_api']} 系统库缺失：{dependency}")
                system[dependency] = symbols(readelf(tool, stub, "--dyn-syms"))[1]
    for name, item in metadata.items():
        available = set(item["exports"])
        pending, visited = list(item["needed"]), set()
        while pending:
            dependency = pending.pop()
            if dependency in visited:
                continue
            visited.add(dependency)
            if dependency in system:
                available.update(system[dependency])
            else:
                available.update(metadata[dependency]["exports"])
                pending.extend(metadata[dependency]["needed"])
        missing = item["imports"] - available
        if missing:
            raise prepare.BuildInputError(f"原生强引用无法由依赖闭包/API {lock['android_api']} 满足：{name}: {sorted(missing)}")
    return [{"path": name, "size": path.stat().st_size, "sha256": resources.digest(path),
             "needed": sorted(metadata[name]["needed"]), "load_alignments": metadata[name]["load_alignments"]}
            for name, path in sorted(libraries.items())]


def generate(source: Path, resource_root: Path, player_aar: Path, tool: Path, api_libraries: Path,
             output: Path, lock: dict, verify_source) -> dict:
    if output.exists() or output.is_symlink():
        raise prepare.BuildInputError("原生包输出必须为新目录")
    if any(output.resolve().is_relative_to(parent.resolve()) for parent in (source, resource_root)):
        raise prepare.BuildInputError("原生包输出不能写入源码或资源输入树")
    manifest_path = resource_root / "assets/office/manifest.json"
    resource_hash = resources.digest(manifest_path)
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if (manifest.get("schema") != 1 or manifest.get("artifact") != "office_resources" or
            manifest.get("source_commit") != lock["commit"] or
            manifest.get("source_patches") != prepare.source_patches(lock)):
        raise prepare.BuildInputError("办公资源来源与核心锁不符")
    verify_source()
    output.parent.mkdir(parents=True, exist_ok=True)
    staging = Path(tempfile.mkdtemp(prefix=".office-native-", dir=output.parent))
    try:
        assets = staging / "assets"
        seen = set()
        for row in manifest["files"]:
            relative = row["path"]
            if (relative in seen or not re.fullmatch(r"[A-Za-z0-9_.@+/-]+", relative) or
                    any(part in {"", ".", ".."} for part in relative.split("/"))):
                raise prepare.BuildInputError("资源路径重复或无效")
            seen.add(relative)
            original = resource_root / "assets" / relative
            if not original.resolve().is_relative_to((resource_root / "assets").resolve()) or not original.is_file():
                raise prepare.BuildInputError(f"资源缺失或越界：{relative}")
            if original.stat().st_size != row["size"] or resources.digest(original) != row["sha256"]:
                raise prepare.BuildInputError(f"资源摘要已变化：{relative}")
            destination = assets / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(original, destination)
            if resources.digest(destination) != row["sha256"]:
                raise prepare.BuildInputError(f"资源复制不一致：{relative}")
        shutil.copyfile(manifest_path, assets / "office/manifest.json")
        if resources.digest(assets / "office/manifest.json") != resource_hash:
            raise prepare.BuildInputError("资源清单在复制期间变化")
        jni = staging / "jniLibs" / lock["abi"]
        jni.mkdir(parents=True)
        libraries = {}
        source_hashes = {}
        for name in lock["native_outputs"]:
            original = resources.input_file(source, f"android/jniLibs/{lock['abi']}/{name}")
            source_hashes[name] = resources.digest(original)
            if name == "libc++_shared.so":
                # 最终 APK 只有播放器 AAR 这一处 C++ runtime owner；验证其真实字节而不 pickFirst。
                destination = staging / name
                with zipfile.ZipFile(player_aar) as aar:
                    member = f"jni/{lock['abi']}/{name}"
                    if aar.namelist().count(member) != 1:
                        raise prepare.BuildInputError("播放器 C++ runtime 缺失或重复")
                    with aar.open(member) as incoming, destination.open("xb") as outgoing:
                        shutil.copyfileobj(incoming, outgoing)
            else:
                destination = jni / name
                shutil.copyfile(original, destination)
                if resources.digest(destination) != source_hashes[name]:
                    raise prepare.BuildInputError(f"原生库复制期间发生变化：{name}")
            libraries[name] = destination
        rows = audit_closure(libraries, tool, api_libraries, lock)
        result = {"schema": 1, "artifact": "office_native", "abi": lock["abi"],
                  "android_api": lock["android_api"], "source_commit": lock["commit"],
                  "resource_manifest_sha256": resource_hash, "libraries": rows,
                  "source_libraries_sha256": source_hashes, "player_aar_sha256": resources.digest(player_aar),
                  "bootstrap_symbols": sorted(BOOTSTRAP_SYMBOLS), "device_verified": False}
        (assets / "office/native-manifest.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8", newline="\n")
        libraries["libc++_shared.so"].unlink()
        verify_source()
        for name, expected in source_hashes.items():
            if resources.digest(source / f"android/jniLibs/{lock['abi']}/{name}") != expected:
                raise prepare.BuildInputError(f"生成期间原生输入已变化：{name}")
        if output.exists() or output.is_symlink():
            raise prepare.BuildInputError("原生包输出已存在")
        staging.rename(output)
        return result
    finally:
        if staging.exists():
            shutil.rmtree(staging)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True)
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--resources", type=Path, required=True)
    parser.add_argument("--player-aar", type=Path, required=True)
    parser.add_argument("--readelf", type=Path, required=True)
    parser.add_argument("--api-libraries", type=Path, required=True, help="NDK sysroot/usr/lib/aarch64-linux-android/26")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        source = prepare.absolute_directory(args.source)
        lock = prepare.load_lock(Path(__file__).with_name("source_lock.json"))
        host = prepare.Host(args.wsl_distribution)
        def verify_source():
            if prepare.source_patch_state(host, lock, source) != "applied":
                raise prepare.BuildInputError("原生构建必须保持完整固定补丁")
        if args.wsl_distribution:
            if os.name != "nt" or not re.fullmatch(r"[A-Za-z0-9.-]+", args.wsl_distribution):
                raise prepare.BuildInputError("无效 WSL 主机")
            local_source = Path("//wsl.localhost") / args.wsl_distribution / source.lstrip("/")
        else:
            local_source = Path(source)
        if args.api_libraries.name != str(lock["android_api"]) or args.api_libraries.parent.name != "aarch64-linux-android":
            raise prepare.BuildInputError("系统符号必须来自 ARM64 API 26")
        result = generate(local_source, args.resources, args.player_aar, args.readelf, args.api_libraries,
                          args.output.absolute(), lock, verify_source)
        print(json.dumps({"output": str(args.output.absolute()), "libraries": len(result["libraries"]),
                          "device_verified": False}))
        return 0
    except (OSError, ValueError, KeyError, prepare.BuildInputError, subprocess.CalledProcessError, zipfile.BadZipFile) as error:
        print(f"Office native: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
