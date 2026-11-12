"""核验完整 APK 的原版类定义、进程接线和固定制品，不推断真机功能。"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile

from integration import ROOT, audit, digest

sys.path.insert(0, str(ROOT / "tools/cross_platform"))
from audit_android import inspect_elf, verify_cpp_closure, verify_retired_image_runtime


def dex_definitions(data: bytes) -> set[str]:
    """读取 class_defs；出现在字符串池中的未实现引用不能当成已打包类。"""
    if not data.startswith(b"dex\n") or len(data) < 112:
        raise ValueError("Invalid DEX header")
    def u32(offset: int) -> int:
        return struct.unpack_from("<I", data, offset)[0]
    def table(size_at: int, width: int) -> tuple[int, int]:
        count, offset = u32(size_at), u32(size_at + 4)
        if offset + count * width > len(data):
            raise ValueError("DEX table exceeds file")
        return count, offset
    strings_n, strings = table(56, 4)
    types_n, types = table(64, 4)
    classes_n, classes = table(96, 32)
    result = set()
    for i in range(classes_n):
        type_idx = u32(classes + i * 32)
        if type_idx >= types_n:
            raise ValueError("Invalid DEX class type")
        string_idx = u32(types + type_idx * 4)
        if string_idx >= strings_n:
            raise ValueError("Invalid DEX descriptor index")
        position = u32(strings + string_idx * 4)
        for _ in range(5):
            if position >= len(data):
                raise ValueError("Truncated DEX string")
            value = data[position]
            position += 1
            if value < 128:
                break
        else:
            raise ValueError("Invalid DEX ULEB128")
        end = data.find(b"\0", position)
        if end < 0:
            raise ValueError("Unterminated DEX descriptor")
        result.add(data[position:end].decode("utf-8"))
    return result


def components(tree: str) -> list[dict[str, str]]:
    stack: list[tuple[int, str]] = []
    current = None
    result = []
    for line in tree.splitlines():
        element = re.match(r"^(\s*)E: ([\w-]+)(?:\s|$)", line)
        if element:
            depth, name = len(element[1]), element[2]
            while stack and stack[-1][0] >= depth:
                stack.pop()
            parent = stack[-1][1] if stack else None
            current = {"kind": name} if parent == "application" else None
            if current is not None:
                result.append(current)
            stack.append((depth, name))
        elif current is not None:
            attr = re.match(r'^\s*A: android:(\w+)\([^)]*\)=(.*)$', line)
            if attr:
                raw = attr[2].strip()
                value = re.match(r'^"([^"]*)"', raw)
                current[attr[1]] = value[1] if value else raw
    return result


def inspect(apk: Path, aapt: Path) -> dict:
    lock = audit()
    verify_retired_image_runtime(apk)
    all_classes = set()
    native_elf = {}
    exports, imports = {}, {}
    rebuilt = {"libnmjs.so": ("nmjs.c",), "libnmqnn.so": ("nmqnn.cpp", "nmportrait.cpp")}
    rebuilt_evidence = {}
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK entries")
        if any(re.search(r"res/(?:mipmap[^/]*/nightmare_|drawable[^/]*/nightmare_brand_logo)", name) for name in names):
            raise ValueError("Retired upstream product icon is still packaged")
        for original, meta in lock["native"]["files"].items():
            target = original.replace("libstable_diffusion_core.so", "libnightmare_diffusion_core.so")
            data = z.read(target)
            library = Path(target).name
            if library not in rebuilt and (len(data) != meta["bytes"] or digest(data) != meta["sha256"]):
                raise ValueError(f"Packaged original native changed: {target}")
            if target.startswith("lib/"):
                alignment, exports[target], imports[target] = inspect_elf(data)
                native_elf[target] = alignment
                if library in rebuilt:
                    source = ROOT / "libraries/nightmare/upstream/app/src/main/cpp"
                    expected = set().union(*(set(re.findall(r"\bJava_[A-Za-z0-9_]+", (source / name).read_text(encoding="utf-8"))) for name in rebuilt[library]))
                    actual = {name for name in exports[target] if name.startswith("Java_")}
                    if not expected or actual != expected:
                        raise ValueError(f"Original JNI exports differ: {library}: {actual ^ expected}")
                    rebuilt_evidence[library] = {"sha256": digest(data), "jniExports": len(actual)}
        cpp = "lib/arm64-v8a/libc++_shared.so"
        _, exports[cpp], imports[cpp] = inspect_elf(z.read(cpp))
        # 独立可执行引擎不能借宿主 JNI 的导出来掩盖自己的 C++ 缺失。
        core = "lib/arm64-v8a/libnightmare_diffusion_core.so"
        verify_cpp_closure({core: exports[core]}, {core: imports[core]})
        verify_cpp_closure({k: v for k, v in exports.items() if k != core},
                           {k: v for k, v in imports.items() if k != core})
        # 源码 assets 与字体必须仍是原字节，资源重命名不能更换内容。
        for original, meta in lock["files"].items():
            prefix = "app/src/main/"
            if original.startswith(prefix + "assets/"):
                target = original[len(prefix):]
            elif original.startswith(prefix + "res/font/"):
                target = "res/font/nightmare_" + Path(original).name
            else:
                continue
            if digest(z.read(target)) != meta["sha256"]:
                raise ValueError(f"Original asset changed: {target}")
        for name in names:
            if re.fullmatch(r"classes\d*\.dex", name):
                all_classes |= dex_definitions(z.read(name))
        required = {
            "com/abrah/nightmare/MainActivity", "com/abrah/nightmare/HarnessViewModel",
            "com/abrah/nightmare/Executor", "com/abrah/nightmare/BackendProcess",
            "com/abrah/nightmare/JsRuntime", "com/abrah/nightmare/JsException",
            "com/abrah/nightmare/npu/NativeQnn", "com/abrah/nightmare/portrait/NativePortrait",
            "com/abrah/nightmare/embedded/NightmareContext",
            "com/abrah/nightmare/embedded/NightmareFileProvider",
            "com/abrah/nightmare/embedded/NightmareLocales",
            "com/abrah/nightmare/embedded/ImageGenerationDesign",
            "com/abrah/nightmare/embedded/ImageGenerationStartupKt",
            "com/kiyori/integration/imagegeneration/KiyoriImageGenerationChrome",
            "com/kiyori/ui/components/KiyoriModalSideDrawerKt",
            "io/github/yinvoker/foxlet/NativeBridge",
        }
        missing = {f"L{name};" for name in required} - all_classes
        if missing:
            raise ValueError(f"Original class definitions missing: {sorted(missing)}")
        if any("SupportDialog" in name and name.startswith("Lcom/abrah/nightmare/") for name in all_classes):
            raise ValueError("Retired sponsorship dialog is still packaged")
        for name in ("LICENSE", "NOTICE"):
            if z.read("assets/nightmare-origin/" + name) != (ROOT / "libraries/nightmare/upstream" / name).read_bytes():
                raise ValueError("Original license/attribution missing")
        if z.read("assets/nightmare-origin/foxlet-LICENSE") != (ROOT / "libraries/nightmare/foxlet/LICENSE").read_bytes():
            raise ValueError("Foxlet license missing")
        if not z.read("assets/nightmare-origin/quickjs-LICENSE") or not z.read("assets/nightmare-origin/qairt-LICENSE.pdf"):
            raise ValueError("JNI build input licenses missing")
    def run(*args: str) -> str:
        return subprocess.check_output([str(aapt), *args], encoding="utf-8")
    badging = run("dump", "badging", str(apk))
    resources = run("dump", "resources", str(apk))
    if re.search(r"\b(?:string/nightmare_(?:support_\w+|drawer_support)|drawable/nightmare_brand_logo)\b", resources):
        raise ValueError("Retired sponsorship or product branding resource is still packaged")
    for expected in ("package: name='com.kiyori' versionCode='1' versionName='0.1.0'",
                     "sdkVersion:'26'", "targetSdkVersion:'36'"):
        if expected not in badging:
            raise ValueError(f"Host identity changed: {expected}")
    tree = run("dump", "xmltree", str(apk), "AndroidManifest.xml")
    rows = components(tree)
    required_components = {
        "com.abrah.nightmare.MainActivity": "activity",
        "com.abrah.nightmare.OpService": "service",
        "com.abrah.nightmare.BackendKeepAliveService": "service",
        "com.abrah.nightmare.api.ApiService": "service",
        "com.abrah.nightmare.embedded.NightmareFileProvider": "provider",
    }
    for name, kind in required_components.items():
        found = [r for r in rows if r.get("name") == name and r["kind"] == kind]
        if len(found) != 1 or found[0].get("process") != ":nightmare":
            raise ValueError(f"Missing isolated component: {name}")
        row = found[0]
        if name.endswith("OpService"):
            if row.get("permission") != "android.permission.DUMP":
                raise ValueError("Original harness permission missing")
        elif row.get("exported") != "(type 0x12)0x0":
            raise ValueError(f"Unexpected exported component: {name}")
        if kind == "provider" and row.get("authorities") != "com.kiyori.nightmare.share":
            raise ValueError("Sharing authority overlaps host")
    launchers = re.findall(r"^launchable-activity:", badging, re.MULTILINE)
    if len(launchers) != 1:
        raise ValueError("Expected one host launcher")
    with apk.open("rb") as stream:
        apk_sha = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"apk": str(apk.resolve()), "sha256": apk_sha,
            "sourceRevision": lock["revision"], "originalNativeFiles": len(lock["native"]["files"]),
            "bytePreservedOriginalFiles": len(lock["native"]["files"]) - len(rebuilt),
            "nativeElfAlignment": native_elf, "originalClassDefinitions": len(required),
            "isolatedComponents": len(required_components), "hostIdentityVerified": True,
            "cppSymbolClosureVerified": True,
            "relinkedOriginalJni": rebuilt_evidence,
            "deviceVerified": False, "visualParityVerified": False}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--aapt", type=Path)
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    if args.aapt is None:
        sdk = os.environ.get("ANDROID_HOME")
        if not sdk:
            parser.error("Set ANDROID_HOME or pass --aapt")
        chain = json.loads((ROOT / "toolchains.json").read_text(encoding="utf-8"))
        args.aapt = Path(sdk) / "build-tools" / chain["android"]["buildTools"] / ("aapt.exe" if os.name == "nt" else "aapt")
    result = inspect(args.apk, args.aapt)
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        with args.report.open("x", encoding="utf-8", newline="\n") as f:
            json.dump(result, f, ensure_ascii=False, indent=2)
            f.write("\n")
    print(json.dumps(result, ensure_ascii=False))
