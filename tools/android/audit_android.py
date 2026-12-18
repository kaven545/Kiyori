"""Audit the actual complete Android Debug APK against source and an explicit signer anchor."""
from __future__ import annotations

import argparse
import hashlib
import gzip
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import struct
import tempfile
import subprocess
import sys
import zipfile

from check_android_mode import verify_android_mode
from export_android import inspect_companions, inspect_identity, sha256
from audit_accessibility import verify_builtin_accessibility


PAGE_SIZE = 16384
IMAGE_PROCESS_PROGRAMS = frozenset(f"lib/arm64-v8a/libkiyori_{name}.so" for name in ("realsr", "realcugan", "mnnsr"))
ANIMA_NATIVE_PROGRAM = "lib/arm64-v8a/libkiyori_anima_core.so"
SEARCH_LIBRARY = "lib/arm64-v8a/libkiyori_search_jni.so"
SEARCH_SYMBOLS = {
    f"Java_com_kiyori_platform_search_KiyoriNativeSearch_{method}"
    for method in ("searchJson", "searchCancellableJson", "openSearchCancellation", "cancelSearch", "closeSearchCancellation")
}
RUNTIME_LIBRARY = "lib/arm64-v8a/libkiyori_runtime_jni.so"
RUNTIME_SYMBOL = "Java_com_kiyori_platform_ai_KiyoriResponsesCore_compileRequest"
RUNTIME_SYMBOLS = {RUNTIME_SYMBOL} | {
    f"Java_com_kiyori_platform_ai_KiyoriResponsesCore_{method}"
    for method in ("compileModelRequest", "applyRequestFeatures", "resolveModelProfile", "projectUsage", "observeUsage", "classifyHttpFailure", "compileToolDiscovery", "compilePromptCacheKey",
                   "openCommittedStream", "committedStreamAction", "closeCommittedStream",
                   "coordinateToolInvocation", "classifyCancellationReceipt")
}
MEMORY_SYMBOLS = {
    f"Java_com_kiyori_platform_memory_KiyoriMemoryCore_{method}"
    for method in ("planDocument", "projectGraph")
}
RUNTIME_SYMBOLS |= MEMORY_SYMBOLS
ANIMA_SYMBOLS = {"Java_com_kiyori_platform_anima_AnimaTokenizerBridge_nativeTokenize"}
RUNTIME_SYMBOLS |= ANIMA_SYMBOLS
ANIMA_GENERATION_LIBRARY = "lib/arm64-v8a/libMNNWrapper.so"
ANIMA_GENERATION_SYMBOLS = {
    f"Java_com_kiyori_platform_anima_AnimaGenerationBridge_{method}"
    for method in ("createTask", "cancelTask", "releaseTask", "generate", "generateHarem", "runtimeVersion")
}
ANIMA_TILED_FUNCTIONS = ("generateHaremHighResolutionImage", "refineHaremTiledFlow", "decodeHaremTiles")
LAUNCHER = "com.ai.assistance.operit.ui.main.MainActivity"
# 已审阅预置输入的公共证书锚点；其他开发机的主应用 Debug 密钥可能不同。
COMPANION_CERTIFICATE_SHA256 = "e72ad950d07adbedfb9c909c48d922fddb3560677012da79b686a127867ae902"
COMMON_CLASSES = (
    "com/kiyori/platform/accessibility/KiyoriAccessibilityService",
    "com/kiyori/platform/ai/KiyoriResponsesCore",
    "com/kiyori/platform/memory/KiyoriMemoryCore",
    "com/kiyori/platform/anima/AnimaTokenizerBridge",
    "com/kiyori/platform/anima/AnimaGenerationBridge",
    "com/kiyori/runtime/anima/AnimaModelTransferService",
    "com/abrah/nightmare/MainActivity",
    "com/abrah/nightmare/HarnessViewModel",
    "com/kiyori/platform/search/KiyoriNativeSearch",
    "com/kiyori/runtime/tools/builtin/standard/TerminalCommandRunner",
    "com/kiyori/platform/terminal/KiyoriTerminalRequestSequence",
)
RETIRED_FLUTTER_CLASSES = tuple(f"com/kiyori/embedding/{name}" for name in (
    "KiyoriFoundationActivity", "KiyoriTerminalChannel", "KiyoriFileAccessChannel",
    "KiyoriBrowserChannel",
)) + ("io/flutter/embedding/engine/FlutterEngine",)
RETIRED_ACCESSIBILITY_CLASSES = (
    "com/ai/assistance/operit/provider/IAccessibilityProvider",
    "com/ai/assistance/operit/provider/IAccessibilityEventCallback",
    "com/kiyori/data/repository/UIHierarchyBindingSession",
    "com/kiyori/runtime/tools/system/AccessibilityProviderInstaller",
)


def execute(arguments: list[str | Path]) -> str:
    return subprocess.check_output([str(value) for value in arguments], text=True,
                                   encoding="utf-8", errors="strict", stderr=subprocess.STDOUT)


def resolve_tools(repository: Path) -> dict[str, Path]:
    contract = json.loads((repository / "toolchains.json").read_text(encoding="utf-8"))
    sdk = Path(os.environ["ANDROID_HOME"]).resolve()
    java_root = Path(os.environ["JAVA_HOME"]).resolve()
    suffix = ".exe" if os.name == "nt" else ""
    build_tools = sdk / "build-tools" / contract["android"]["buildTools"]
    selected = {"aapt": build_tools / f"aapt{suffix}",
                "zipalign": build_tools / f"zipalign{suffix}",
                "apksigner": build_tools / "lib/apksigner.jar",
                "java": java_root / f"bin/java{suffix}"}
    for path in selected.values():
        if not path.is_file():
            raise FileNotFoundError(f"Pinned audit tool is missing: {path}")
    # 使用选中的 JVM，不从 PATH 猜测另一个 Java；精确 build 不匹配必须显式失败。
    version = execute([selected["java"], "-version"])
    if re.search(rf"(?<![\w.+]){re.escape(contract['jdk']['version'])}(?![\w.+])", version) is None:
        raise ValueError("Selected audit Java differs from toolchains.json")
    return selected


def source_identity(repository: Path) -> dict[str, object]:
    text = (repository / "apps/android/build.gradle.kts").read_text(encoding="utf-8")
    result: dict[str, object] = {}
    for key in ("applicationId", "versionName", "versionCode", "minSdk", "targetSdk"):
        pattern = rf'^\s*{key}\s*=\s*' + (r'"([^"]+)"' if key in ("applicationId", "versionName") else r'(\d+)\b')
        values = re.findall(pattern, text, re.MULTILINE)
        if len(values) != 1:
            raise ValueError(f"Expected one literal source declaration for {key}")
        result[key] = values[0] if key in ("applicationId", "versionName") else int(values[0])
    return result


def verify_anima_manifest(tree: str) -> dict[str, bool]:
    """Check the actual binary manifest's direct application child, not a raw string occurrence."""
    stack: list[tuple[int, str]] = []
    declarations: list[dict[str, str]] = []
    current: dict[str, str] | None = None
    for line in tree.splitlines():
        element = re.match(r"^(\s*)E: ([\w-]+)(?:\s|$)", line)
        if element:
            depth, name = len(element[1]), element[2]
            while stack and stack[-1][0] >= depth:
                stack.pop()
            parent = stack[-1][1] if stack else None
            current = {} if name == "uses-native-library" and parent == "application" else None
            if current is not None:
                declarations.append(current)
            stack.append((depth, name))
        elif current is not None:
            attribute = re.match(r'^\s*A: android:(name|required)\([^)]*\)=(.*)$', line)
            if attribute:
                if attribute[1] in current:
                    raise ValueError("Duplicate Anima native library manifest attribute")
                current[attribute[1]] = attribute[2]
    matches = [row for row in declarations
               if re.match(r'^"libneuronusdk_adapter\.mtk\.so"(?:\s|$)', row.get("name", ""))]
    if len(matches) != 1 or not re.fullmatch(r"\(type 0x12\)0x0+", matches[0].get("required", "").strip()):
        raise ValueError("APK must declare exactly one optional Neuron adapter native library")
    matches = [row for row in declarations
               if re.match(r'^"libcdsprpc\.so"(?:\s|$)', row.get("name", ""))]
    if len(matches) != 1 or not re.fullmatch(r"\(type 0x12\)0x0+", matches[0].get("required", "").strip()):
        raise ValueError("APK must declare exactly one optional CDSP FastRPC native library")
    return {"neuronAdapterDeclared": True, "neuronAdapterOptional": True,
            "cdspFastRpcDeclared": True, "cdspFastRpcOptional": True}


def verify_anima_services(tree: str) -> dict[str, bool]:
    """Require packaged service isolation and foreground types, not source-only declarations."""
    stack: list[tuple[int, str]] = []
    services: list[dict[str, str]] = []
    current: dict[str, str] | None = None
    for line in tree.splitlines():
        element = re.match(r"^(\s*)E: ([\w-]+)(?:\s|$)", line)
        if element:
            depth, name = len(element[1]), element[2]
            while stack and stack[-1][0] >= depth:
                stack.pop()
            parent = stack[-1][1] if stack else None
            current = {} if name == "service" and parent == "application" else None
            if current is not None:
                services.append(current)
            stack.append((depth, name))
        elif current is not None:
            attribute = re.match(r'^\s*A: android:(name|exported|enabled|process|foregroundServiceType)\([^)]*\)=(.*)$', line)
            if attribute:
                if attribute[1] in current:
                    raise ValueError("Duplicate Anima service manifest attribute")
                current[attribute[1]] = attribute[2].strip()
    if any('AnimaGenerationService' in row.get("name", "") for row in services):
        raise ValueError("APK contains the retired Anima generation service")
    for name, kind, process in (("AnimaModelTransferService", 1, None),):
        matches = [row for row in services if re.match(
            rf'^"com\.kiyori\.runtime\.anima\.{name}"(?:\s|$)', row.get("name", ""))]
        if len(matches) != 1:
            raise ValueError(f"APK must contain exactly one direct Anima service: {name}")
        row = matches[0]
        value = re.fullmatch(r"\(type 0x11\)0x([0-9a-fA-F]+)", row.get("foregroundServiceType", ""))
        if (not re.fullmatch(r"\(type 0x12\)0x0+", row.get("exported", "")) or
                ("enabled" in row and not re.fullmatch(r"\(type 0x12\)0xffffffff", row["enabled"])) or
                value is None or int(value[1], 16) != kind or
                (process is None and "process" in row) or
                (process is not None and not re.match(rf'^"{re.escape(process)}"(?:\s|$)', row.get("process", "")))):
            raise ValueError(f"APK Anima service type, process or export policy differs: {name}")
    return {"legacyAnimaWorkerRemoved": True, "animaTransferDataSyncMainProcess": True}


def verify_identity(apk: Path, aapt: Path, expected: dict[str, object]) -> dict[str, object]:
    identity = inspect_identity(apk, aapt)
    for key in ("applicationId", "versionName", "versionCode"):
        if identity[key] != expected[key]:
            raise ValueError(f"APK {key} differs from source")
    badging = execute([aapt, "dump", "badging", apk])
    for source_key, apk_key in (("minSdk", "sdkVersion"), ("targetSdk", "targetSdkVersion")):
        matches = re.findall(rf"^{apk_key}:'(\d+)'$", badging, re.MULTILINE)
        if matches != [str(expected[source_key])]:
            raise ValueError(f"APK {source_key} differs from source")
        identity[source_key] = expected[source_key]
    launchers = re.findall(r"^launchable-activity: name='([^']+)'", badging, re.MULTILINE)
    if launchers != [LAUNCHER] or "application-debuggable" not in badging.splitlines():
        raise ValueError("APK must retain the single native launcher and be debuggable")
    identity["launcher"] = launchers[0]
    return identity


def verify_signing(output: str, expected_certificate: str) -> str:
    if re.fullmatch(r"[a-fA-F0-9]{64}", expected_certificate) is None:
        raise ValueError("Expected certificate must be a full SHA-256 digest")
    certificates = [digest.lower() for digest in re.findall(
        r"^(?:Signer #\d+|V[23](?:\.\d+)? Signer):? certificate SHA-256 digest: ([a-fA-F0-9]{64})$", output, re.MULTILINE)]
    if certificates != [expected_certificate.lower()] or "Number of signers: 1" not in output.splitlines() or not re.search(
        r"^Verified using v2 scheme \(APK Signature Scheme v2\): true$", output, re.MULTILINE
    ):
        raise ValueError("APK signer or V2 signature differs from the trusted anchor")
    return certificates[0]


def inspect_elf(data: bytes) -> tuple[list[int], set[str], set[str]]:
    def unpack(format_string: str, offset: int) -> tuple:
        if offset < 0 or offset + struct.calcsize(format_string) > len(data):
            raise ValueError("Truncated ELF structure")
        return struct.unpack_from(format_string, data, offset)

    if len(data) < 64 or data[:7] != b"\x7fELF\x02\x01\x01" or unpack("<H", 18)[0] != 183:
        raise ValueError("Native input must be little-endian AArch64 ELF64")
    program_offset = unpack("<Q", 32)[0]
    entry_size, count = unpack("<HH", 54)
    if entry_size != 56 or count == 0:
        raise ValueError("Invalid ELF program table")
    alignments = []
    dynamic_segment = False
    for index in range(count):
        row = unpack("<IIQQQQQQ", program_offset + index * entry_size)
        dynamic_segment |= row[0] == 2
        if row[0] == 1:
            alignment = row[7]
            if alignment < PAGE_SIZE or alignment & (alignment - 1) or (row[3] - row[2]) % PAGE_SIZE:
                raise ValueError("ELF PT_LOAD violates 16 KB alignment")
            if row[2] + row[5] > len(data) or row[5] > row[6]:
                raise ValueError("Invalid ELF load range")
            alignments.append(alignment)
    if not alignments:
        raise ValueError("ELF has no PT_LOAD")
    section_offset = unpack("<Q", 40)[0]
    section_size, section_count = unpack("<HH", 58)
    if section_size != 64 or section_count == 0:
        raise ValueError("ELF dynamic symbol inspection requires a section table")
    sections = [unpack("<IIQQQQIIQQ", section_offset + index * section_size) for index in range(section_count)]
    defined, required = set(), set()
    dynamic_tables = 0
    for section in sections:
        if section[1] != 11:
            continue
        dynamic_tables += 1
        if section[9] != 24 or section[5] % 24 or section[6] >= section_count:
            raise ValueError("Invalid ELF dynamic symbol table")
        string_section = sections[section[6]]
        if string_section[1] != 3 or string_section[4] + string_section[5] > len(data):
            raise ValueError("Invalid ELF symbol string table")
        strings = data[string_section[4]:string_section[4] + string_section[5]]
        for position in range(section[4], section[4] + section[5], 24):
            name_offset, info, other, index, value, size = unpack("<IBBHQQ", position)
            end = strings.find(b"\0", name_offset)
            if name_offset >= len(strings) or end < 0:
                raise ValueError("Invalid ELF symbol name")
            name = strings[name_offset:end].decode("utf-8", errors="strict")
            # 只有对其他 DSO 可见的 GLOBAL/WEAK 定义能满足导入；LOCAL/HIDDEN 不能虚构闭合。
            if index != 0 and info >> 4 in (1, 2) and other & 3 in (0, 3):
                defined.add(name)
            elif index == 0 and info >> 4 == 1:
                required.add(name)
    # bash/busybox/loader 是静态 ET_EXEC，仅为 Android 分发而用 .so 名称；没有动态导入。
    # 动态库若失去符号表则无法证明 C++ 闭合，仍须失败。
    if not dynamic_tables and (unpack("<H", 16)[0] != 2 or dynamic_segment):
        raise ValueError("ELF has no dynamic symbol table")
    return alignments, defined, required


def cpp_symbol(symbol: str) -> bool:
    return "St6__ndk1" in symbol or symbol.startswith((
        "_ZSt", "_Zn", "_Zd", "_ZTISt", "_ZTVSt", "__cxa_throw", "__cxa_guard_", "__gxx_personality_",
    ))


def verify_cpp_closure(exports: dict[str, set[str]], imports: dict[str, set[str]]) -> None:
    available = set().union(*exports.values())
    missing = {name: sorted(symbol for symbol in required if cpp_symbol(symbol) and symbol not in available)
               for name, required in imports.items()}
    if any(missing.values()):
        raise ValueError(f"Unresolved C++ symbols: {missing}")


def verify_image_process_runtime(apk: Path) -> dict[str, object]:
    # 独立 CLI 使用私有 NCNN/MNN/C++，不与宿主 JNI 共享符号；先验证完整私有组才允许分组检查。
    # 使用当前 Python 调用既有审计入口，子审计只复用本模块 ELF 函数，不递归执行完整 APK 审计。
    verifier = Path(__file__).resolve().parents[1] / "realsr_runtime/audit_apk.py"
    result = json.loads(execute([sys.executable, "-B", verifier, apk]))
    if (result.get("sha256") != sha256(apk) or result.get("isolatedElfCount") != 13 or
            result.get("modelPresets") != 30 or result.get("modelWeightsBundled") is not False or
            any(result.get(key) is not True for key in ("allElf16KB", "cppClosureVerified", "runtimeAssetsChecksumVerified"))):
        raise ValueError("Image-processing private runtime audit is incomplete")
    return result


def verify_anima_tiled_exports(symbols: set[str]) -> None:
    # 这些是尚未开放UI的原生组件；只证明最终二进制包含唯一实现，不证明手机高分辨率可用。
    for name in ANIMA_TILED_FUNCTIONS:
        prefix = f"_ZN6kiyori5anima{len(name)}{name}E"
        if sum(symbol.startswith(prefix) for symbol in symbols) != 1:
            raise ValueError(f"APK is missing or duplicates Anima tiled native function: {name}")


def verify_anima_native_profile(apk: Path) -> dict[str, object]:
    prefix = "assets/local_image/anima_native/"
    with zipfile.ZipFile(apk) as package:
        binary = package.read(ANIMA_NATIVE_PROGRAM)
        _, exports, imports = inspect_elf(binary)
        # 独立引擎静态持有匹配编译器的 C++，不能借宿主或其他 CLI 的导出凑闭包。
        verify_cpp_closure({"anima": exports}, {"anima": imports})
        identity = json.loads(package.read(prefix + "source.json"))
        if (identity.get("profile") != "kiyori.anima.native_global.v1" or
                identity.get("upstreamCommit") != "db162df4d9bb6efc6595250423d8df26241f4c27" or
                identity.get("sdkVersion") != "2.51.0.260929" or
                identity.get("cppRuntime") != "static" or
                identity.get("ndkVersion") != json.loads((Path(__file__).resolve().parents[2] / "toolchains.json").read_text())["android"]["ndk"] or
                identity.get("binarySha256") != hashlib.sha256(binary).hexdigest() or
                not re.fullmatch(r"[a-f0-9]{64}", identity.get("sourceKey", "")) or
                b"kiyori.anima.native_global.v1" not in binary):
            raise ValueError("Anima native profile identity differs from actual ELF")
        licenses = identity.get("licenses")
        if not isinstance(licenses, list) or not licenses or len(licenses) != len(set(licenses)):
            raise ValueError("Anima native profile licenses are missing or duplicated")
        for name in licenses:
            if not isinstance(name, str) or name.startswith("/") or ".." in name.split("/") or "\\" in name or ":" in name:
                raise ValueError("Unsafe Anima native license path")
            if not package.read(prefix + "licenses/" + name):
                raise ValueError("Empty Anima native license")
        ndk_notices = identity.get("ndkNotices", {})
        if set(ndk_notices) != {"NOTICE", "NOTICE.toolchain"}:
            raise ValueError("Anima static C++ attribution is incomplete")
        for name, digest in ndk_notices.items():
            if "ndk/" + name not in licenses or hashlib.sha256(package.read(prefix + "licenses/ndk/" + name)).hexdigest() != digest:
                raise ValueError("Anima static C++ attribution checksum differs")
        if any(name.startswith(prefix) and name != prefix + "source.json" and not name.startswith(prefix + "licenses/")
               for name in package.namelist()):
            raise ValueError("Unexpected Anima native build input in APK")
    return {"profile": identity["profile"], "binarySha256": identity["binarySha256"],
            "sourceKey": identity["sourceKey"], "licenseFiles": len(licenses), "cppRuntime": "static",
            "cppUndefinedClosure": True, "deviceVerified": False}


def flexible_runtime_lock() -> dict:
    return json.loads((Path(__file__).resolve().parents[2] /
                       "tools/local_image_generation/native/flexible-runtime-lock.json").read_text(encoding="utf8"))


def verify_anima_flexible_profile(apk: Path) -> dict[str, object]:
    prefix = "assets/local_image/anima_flexible/"
    lock = flexible_runtime_lock()
    with zipfile.ZipFile(apk) as package:
        identity = json.loads(package.read(prefix + "source.json"))
        if any(identity.get(key) != value for key, value in lock.items()):
            raise ValueError("Anima flexible runtime differs from accepted profile")
        client = package.read("lib/arm64-v8a/libkiyori_attention_client.so")
        _, exports, imports = inspect_elf(client)
        verify_cpp_closure({"attention": exports}, {"attention": imports})
        required = {"kiyori_attention_client_" + suffix for suffix in ("open", "close", "run")}
        if not required <= exports or hashlib.sha256(client).hexdigest() != identity.get("client_sha256"):
            raise ValueError("Anima flexible client differs from actual ELF")
        if not re.fullmatch(r"[a-f0-9]{64}", identity.get("sourceKey", "")):
            raise ValueError("Anima flexible source identity is invalid")
        packed = package.read(prefix + "libkiyori_hmx_skel.so.gzip")
        # 有界解压，不能让受损资源分配无界宿主内存。
        import io
        with gzip.GzipFile(fileobj=io.BytesIO(packed)) as stream:
            kernel = stream.read(1024 * 1024 + 1)
        if (len(kernel) > 1024 * 1024 or len(kernel) != identity.get("dsp_bytes") or
                kernel[:6] != b"\x7fELF\x01\x01" or len(kernel) < 64 or
                int.from_bytes(kernel[18:20], "little") != 164 or
                hashlib.sha256(kernel).hexdigest() != lock["dsp_sha256"] or
                hashlib.sha256(packed).hexdigest() != identity.get("packed_dsp_sha256")):
            raise ValueError("Anima flexible DSP resource differs from accepted kernel")
        notice = "licenses/Hexagon-SDK-Community-Readme.pdf"
        if identity.get("licenses") != [notice] or not package.read(prefix + notice).startswith(b"%PDF-"):
            raise ValueError("Anima flexible runtime attribution is missing")
        allowed = {prefix + name for name in ("source.json", "libkiyori_hmx_skel.so.gzip", notice)}
        if any(name.startswith(prefix) and name not in allowed for name in package.namelist()):
            raise ValueError("Unexpected Anima flexible build input in APK")
        if b"kiyori.anima.flexible.v1" not in package.read(ANIMA_NATIVE_PROGRAM):
            raise ValueError("Anima core does not contain the flexible profile")
    return dict(profile=lock["profile"], clientSha256=identity["client_sha256"],
                dspSha256=lock["dsp_sha256"], sourceKey=identity["sourceKey"], deviceVerified=False)


def verify_retired_image_runtime(apk: Path) -> None:
    """旧执行链退出后必须拒绝残留，不能让新旧后端再次共同打包。"""
    with zipfile.ZipFile(apk) as package:
        retired = {ANIMA_NATIVE_PROGRAM, "lib/arm64-v8a/libstable_diffusion_core.so",
                   "lib/arm64-v8a/libkiyori_attention_client.so", "lib/arm64-v8a/libdit_engine.so"}
        if retired.intersection(package.namelist()) or any(
                name.startswith(("assets/local_image/runtime/", "assets/local_image/anima_native/",
                                 "assets/local_image/anima_flexible/")) for name in package.namelist()):
            raise ValueError("APK contains retired image-generation runtime assets")


def verify_native_contents(apk: Path) -> dict[str, object]:
    mode = verify_android_mode(apk)
    exports, imports, alignments = {}, {}, {}
    with zipfile.ZipFile(apk) as package:
        names = package.namelist()
        if any(Path(name).name.startswith("libneuron") and ".so" in Path(name).name for name in names):
            raise ValueError("APK must use the system Neuron runtime, not package vendor SDK libraries")
        libraries = [name for name in names if name.startswith("lib/") and name.endswith(".so")]
        if not libraries or any(len(name.split("/")) != 3 or name.split("/")[1] != "arm64-v8a" for name in libraries):
            raise ValueError("APK must contain only ARM64 native libraries")
        if libraries.count("lib/arm64-v8a/libc++_shared.so") != 1:
            raise ValueError("APK must contain one shared C++ runtime")
        for name in libraries:
            alignments[name], exports[name], imports[name] = inspect_elf(package.read(name))
        image_runtime = None
        if IMAGE_PROCESS_PROGRAMS.intersection(exports):
            if not IMAGE_PROCESS_PROGRAMS <= exports.keys():
                raise ValueError("Image-processing CLI group is incomplete")
            image_runtime = verify_image_process_runtime(apk)
        # 不把隔离程序的导出合并进宿主，也不允许其依靠宿主凑齐私有运行时。
        isolated_programs = IMAGE_PROCESS_PROGRAMS | {"lib/arm64-v8a/libnightmare_diffusion_core.so"}
        host_exports = {name: values for name, values in exports.items() if name not in isolated_programs}
        host_imports = {name: values for name, values in imports.items() if name not in isolated_programs}
        verify_cpp_closure(host_exports, host_imports)
        missing_search_symbols = SEARCH_SYMBOLS - exports.get(SEARCH_LIBRARY, set())
        if missing_search_symbols:
            raise ValueError(f"APK is missing search JNI exports: {', '.join(sorted(missing_search_symbols))}")
        if RUNTIME_LIBRARY not in exports or not RUNTIME_SYMBOLS <= exports[RUNTIME_LIBRARY]:
            raise ValueError("APK is missing the shared Responses runtime JNI export")
        if ANIMA_GENERATION_LIBRARY not in exports or not ANIMA_GENERATION_SYMBOLS <= exports[ANIMA_GENERATION_LIBRARY]:
            raise ValueError("APK is missing Anima generation JNI export")
        verify_anima_tiled_exports(exports[ANIMA_GENERATION_LIBRARY])
        if "lib/arm64-v8a/liboperit_ripgrep.so" in names or any(name.endswith("/libsudo.so") for name in names):
            raise ValueError("APK contains a retired native input")
        dex = [package.read(name) for name in names if re.fullmatch(r"classes\d*\.dex", name)]
        def contains(class_name: str) -> bool:
            descriptor = f"L{class_name};".encode("ascii")
            return any(descriptor in payload for payload in dex)
        for class_name in COMMON_CLASSES:
            if not contains(class_name):
                raise ValueError(f"APK is missing {class_name}")
        if contains("com/ai/assistance/operit/util/ripgrep/NativeRipgrep"):
            raise ValueError("APK contains the retired search class")
        for class_name in RETIRED_FLUTTER_CLASSES:
            if contains(class_name):
                raise ValueError(f"APK contains retired Flutter class {class_name}")
        for class_name in RETIRED_ACCESSIBILITY_CLASSES:
            if contains(class_name):
                raise ValueError(f"APK contains retired accessibility class {class_name}")
    return {"mode": "native", "nativeLibraries": len(libraries),
            "elfLoadAlignments": alignments, "allElf16KB": True, "cppRuntimeUnique": True,
            "cppUndefinedClosure": True, "searchJniVerified": True, "runtimeJniVerified": True, "dexModeVerified": True,
            "systemNeuronRuntimeOnly": True, "haremTiledNativeComponentsVerified": True,
            "imageProcessingRuntime": image_runtime,
            "compressedEntryBytes": mode["compressedEntryBytes"],
            "headerBytes": mode["headerBytes"],
            "gapBytes": mode["gapBytes"],
            "signingBlockBytes": mode["signingBlockBytes"],
            "centralDirBytes": mode["centralDirBytes"]}


def audit_apk(repository: Path, apk: Path, *,
              expected_certificate: str, tools: dict[str, Path]) -> dict[str, object]:
    apk = apk.resolve(strict=True)
    before = sha256(apk)
    identity = verify_identity(apk, tools["aapt"], source_identity(repository))
    manifest_tree = execute([tools["aapt"], "dump", "xmltree", apk, "AndroidManifest.xml"])
    anima_manifest = {**verify_anima_manifest(manifest_tree), **verify_anima_services(manifest_tree)}
    accessibility = verify_builtin_accessibility(
        manifest_tree,
        execute([tools["aapt"], "dump", "xmltree", apk, "res/xml/kiyori_accessibility_service.xml"]),
        execute([tools["aapt"], "dump", "resources", apk]),
    )
    certificate = verify_signing(execute([
        tools["java"], "-jar", tools["apksigner"], "verify", "--verbose", "--print-certs", apk,
    ]), expected_certificate)
    execute([tools["zipalign"], "-c", "-P", "16", "4", apk])
    contents = verify_native_contents(apk)
    verify_retired_image_runtime(apk)
    contents["legacyImageRuntimeRemoved"] = True
    if contents["imageProcessingRuntime"] is None:
        raise ValueError("APK is missing the image-processing private runtime")
    companions = inspect_companions(apk, tools["aapt"])
    with zipfile.ZipFile(apk) as package, tempfile.TemporaryDirectory(prefix="kiyori-companion-audit-") as directory:
        # 审计实际APK资源，防止只验证工作区清单而遗漏旧资源、重复条目或错误打包。
        asset_root = repository / "apps/android/src/main/assets/anima/harem1mp"
        expected_assets = {f"assets/anima/harem1mp/{path.name}": path for path in asset_root.iterdir() if path.is_file()}
        actual_assets = [name for name in package.namelist() if name.startswith("assets/anima/harem1mp/") and not name.endswith("/")]
        if len(expected_assets) != 10 or len(actual_assets) != len(expected_assets) or set(actual_assets) != set(expected_assets):
            raise ValueError("Harem APK asset coverage differs from source")
        for name, path in expected_assets.items():
            if package.read(name) != path.read_bytes():
                raise ValueError(f"Harem packaged asset differs: {name}")
        extra_name = "assets/anima/harem-steps/manifest.json"
        extra_source = repository / "apps/android/src/main/assets/anima/harem-steps/manifest.json"
        if package.namelist().count(extra_name) != 1 or package.read(extra_name) != extra_source.read_bytes():
            raise ValueError("Harem extra steps manifest differs from source")
        for name, companion_identity in companions.items():
            bundled = package.read(f"assets/{name}.apk")
            source = repository / f"apps/android/src/main/assets/{name}.apk"
            if bundled != source.read_bytes():
                raise ValueError(f"Packaged {name} APK differs from the reviewed source asset")
            companion = Path(directory) / f"{name}.apk"
            companion.write_bytes(bundled)
            companion_identity["certificateSha256"] = verify_signing(execute([
                tools["java"], "-jar", tools["apksigner"], "verify", "--verbose", "--print-certs", companion,
            ]), COMPANION_CERTIFICATE_SHA256)
            execute([tools["zipalign"], "-c", "-P", "16", "4", companion])
    if sha256(apk) != before:
        raise ValueError("APK changed during audit")
    return {"schemaVersion": 1, "observedAtUtc": datetime.now(timezone.utc).isoformat(),
            "apk": str(apk), "bytes": apk.stat().st_size, "sha256": before, **identity, **contents, **anima_manifest,
            "certificateSha256": certificate, "signatureV2": True, "zip16KB": True, "companions": companions, **accessibility,
            "haremGenerationJniVerified": True, "haremPackagedAssetsVerified": True, "haremPackagedAssets": len(expected_assets),
            "haremExtraStepsManifestVerified": True,
            "tools": {name: str(path) for name, path in tools.items()}, "deviceVerified": False}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--expected-certificate-sha256", required=True)
    parser.add_argument("--report", type=Path, help="New report path; existing evidence is never overwritten")
    args = parser.parse_args()
    if args.report is not None and args.report.exists():
        raise FileExistsError(f"Audit report already exists: {args.report}")
    repository = Path(__file__).resolve().parents[2]
    report = audit_apk(repository, args.apk,
                       expected_certificate=args.expected_certificate_sha256, tools=resolve_tools(repository))
    output = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    if args.report is not None:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        with args.report.open("x", encoding="utf-8", newline="\n") as target:
            target.write(output)
    print(output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
