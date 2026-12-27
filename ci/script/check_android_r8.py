"""Check R8 mapping provenance and the actual optimized Android JNI boundary."""

from __future__ import annotations

import argparse
from collections.abc import Callable, Iterable
import hashlib
import json
from pathlib import Path
import re
from typing import BinaryIO
import zipfile

from check_message_processing_dex import _run_apkanalyzer


STRING = "Ljava/lang/String;"
GENERATION = "com.kiyori.platform.anima.AnimaGenerationBridge"
OBSERVER = GENERATION + "$Observer"
OBSERVER_TYPE = "L" + OBSERVER.replace(".", "/") + ";"
SEARCH_ARGUMENTS = f"{STRING}[{STRING}{STRING}ZZII"
GENERATION_ARGUMENTS = f"J{STRING}[I[I[F[F"

# 这些是二进制签名。只检查 mapping 中是否改名无法发现被删除的方法、非 native 替身或签名变化。
JNI_METHODS = {
    "com.kiyori.platform.ai.KiyoriResponsesCore": {
        "compileRequest": f"({STRING}Z){STRING}",
        "compileModelRequest": f"({STRING}{STRING}){STRING}",
        "applyRequestFeatures": f"({STRING}){STRING}",
        "resolveModelProfile": f"({STRING}){STRING}",
        "projectUsage": f"({STRING}){STRING}",
        "observeUsage": f"({STRING}{STRING}){STRING}",
        "classifyHttpFailure": "(IZ)I",
        "compileToolDiscovery": f"({STRING}Z){STRING}",
        "compilePromptCacheKey": f"({STRING}){STRING}",
        "coordinateToolInvocation": f"({STRING}){STRING}",
        "classifyCancellationReceipt": f"({STRING}){STRING}",
        "openCommittedStream": f"({STRING})J",
        "committedStreamAction": f"(JI{STRING}){STRING}",
        "closeCommittedStream": "(J)V",
    },
    "com.kiyori.platform.memory.KiyoriMemoryCore": {
        "planDocument": f"({STRING}){STRING}",
        "projectGraph": f"({STRING}){STRING}",
    },
    "com.kiyori.platform.search.KiyoriNativeSearch": {
        "searchJson": f"({SEARCH_ARGUMENTS}){STRING}",
        "searchCancellableJson": f"(J{SEARCH_ARGUMENTS}){STRING}",
        "openSearchCancellation": "()J",
        "cancelSearch": "(J)V",
        "closeSearchCancellation": "(J)V",
    },
    "com.kiyori.platform.anima.AnimaTokenizerBridge": {
        "nativeTokenize": f"({STRING * 3}){STRING}",
    },
    GENERATION: {
        "createTask": "()J",
        "runtimeVersion": f"(){STRING}",
        "cancelTask": "(J)V",
        "releaseTask": "(J)V",
        "generate": f"({GENERATION_ARGUMENTS}IIZ{OBSERVER_TYPE})[B",
        "generateHarem": f"({GENERATION_ARGUMENTS}IIII{OBSERVER_TYPE})[B",
    },
}
CALLBACKS = {OBSERVER: {"onProgress": "(III)V", "onPerformance": "(IJJJ)V"}}

# GetObjectClass 允许实现类改名，GetMethodID 仍需在原始 DEX 中找到精确的名字和描述符。
JS = "com.ai.assistance.operit.core.tools.javascript."
HOST = JS + "QuickJsNativeRuntime$HostBridge"
DISPATCHER = JS + "QuickJsNativeHostDispatcher"
LLAMA = "com.ai.assistance.llama."
MNN = "com.ai.assistance.mnn."
LLAMA_TOKEN = LLAMA + "LlamaNative$GenerationCallback"
MNN_TOKEN = MNN + "MNNLlmNative$GenerationCallback"
AUDIO = MNN + "MNNLlmNative$AudioDataCallback"
NODE = "com.webtoapp.core.nodejs.NodeJniOutputBridge"
WEB_CONFIG = "com.webtoapp.data.model.WebViewConfig"
PAIR = "kotlin.Pair"
INTERFACES = {
    HOST: ("onCall", f"({STRING}{STRING}){STRING}"),
    LLAMA_TOKEN: ("onToken", f"({STRING})Z"),
    MNN_TOKEN: ("onToken", f"({STRING})Z"),
    AUDIO: ("onAudioData", "([FZ)Z"),
}
# 同一个接口可能仍有一个实现存活，分别盘点两个 MNN 入口。后缀由 Kotlin 编译器生成。
TOKEN_SITES = {
    LLAMA + "LlamaSession$generateStream$": LLAMA_TOKEN,
    MNN + "MNNLlmSession$generateStream$": MNN_TOKEN,
    MNN + "MNNLlmSession$generateStreamStructured$": MNN_TOKEN,
}


_L8 = b"# L8 Desugaring Mapping\n"
_COMPOSE = b"ComposeStackTrace -> $$compose:\n"
_BOUNDARIES = (b"\n\n" + _L8, b"\n" + _COMPOSE)


def _check_appended_mapping(source: BinaryIO) -> None:
    """Only accept the L8 and Compose sections emitted by the pinned Android toolchain."""
    line = source.readline(65536)
    if line == b"\n":
        if source.readline(65536) != _L8:
            raise ValueError("Invalid L8 header")
        classes = 0
        while (line := source.readline(65536)) and line != _COMPOSE:
            if not line.endswith(b"\n"):
                raise ValueError("Incomplete L8 mapping")
            if line.startswith(b"j$.") and b" -> " in line and line.endswith(b":\n"):
                classes += 1
            elif not classes or not line.startswith((b"    ", b'# {"')):
                raise ValueError("Unexpected L8 mapping entry")
        if not classes:
            raise ValueError("Empty L8 mapping")
        if not line:
            return
    if line != _COMPOSE:
        raise ValueError("Invalid Compose mapping header")
    entries = 0
    while line := source.readline(65536):
        if not line.startswith(b"    ") or not line.endswith(b"\n") or b" -> " not in line:
            raise ValueError("Unexpected Compose mapping entry")
        entries += 1
    if not entries:
        raise ValueError("Empty Compose mapping")


def _mapping_hashes(source: BinaryIO) -> tuple[str, str]:
    # DEX 保留合并前的 R8 ID。AGP 追加 L8 和 Compose 时重算整份正文的 pg_map_hash。
    # 单次流式散列保留分隔行可能跨块的末尾字节，原始正文包含其末尾换行。
    digest = hashlib.sha256()
    overlap = max(map(len, _BOUNDARIES)) - 1
    tail = b""
    for chunk in iter(lambda: source.read(1024 * 1024), b""):
        data = tail + chunk
        offsets = [data.find(marker) for marker in _BOUNDARIES]
        start = min((offset for offset in offsets if offset >= 0), default=-1)
        if start >= 0:
            suffix = source.tell() - len(data) + start + 1
            digest.update(data[:start + 1])
            raw = digest.hexdigest()
            digest.update(data[start + 1:])
            for remaining in iter(lambda: source.read(1024 * 1024), b""):
                digest.update(remaining)
            source.seek(suffix)
            _check_appended_mapping(source)
            return raw, digest.hexdigest()
        digest.update(data[:-overlap])
        tail = data[-overlap:]
    digest.update(tail)
    return digest.hexdigest(), digest.hexdigest()


def mapping_id(mapping: Path, *, reverse_names: dict[str, str] | None = None) -> str:
    """Verify the complete file body and the original R8 mapping bound to the DEX."""
    with mapping.open("rb") as source:
        headers = {}
        for _ in range(64):
            line = source.readline(8192)
            if not line.startswith(b"# ") or not line.endswith(b"\n"):
                raise ValueError("Incomplete R8 mapping header")
            key, _, value = line[2:].decode("utf-8").strip().partition(": ")
            if key in ("compiler", "pg_map_id", "pg_map_hash"):
                if key in headers:
                    raise ValueError(f"Duplicate mapping header: {key}")
                headers[key] = value
            if key == "pg_map_hash":
                break
        if headers.get("compiler") != "R8":
            raise ValueError("Expected an R8 mapping")
        identifier = headers.get("pg_map_id", "")
        if not re.fullmatch("[a-f0-9]{7,64}", identifier):
            raise ValueError("Invalid R8 mapping ID")
        body = source.tell()
        raw, complete = _mapping_hashes(source)
        if (raw == hashlib.sha256(b"").hexdigest()
                or headers.get("pg_map_hash") != "SHA-256 " + complete
                or not raw.startswith(identifier)):
            raise ValueError("R8 mapping hash mismatch or empty mapping")
        if reverse_names is not None:
            # 不在调用外部工具后重新按路径打开 mapping。二次流读只取类头并核实同一正文。
            source.seek(body)
            digest = hashlib.sha256()

            def class_headers() -> Iterable[str]:
                for entry in source:
                    digest.update(entry)
                    if not entry.startswith((b" ", b"#", b"\t")) and entry.rstrip().endswith(b":"):
                        yield entry.decode("utf-8")

            names = _reverse_names(class_headers())
            if digest.hexdigest() != complete:
                raise ValueError("R8 mapping changed during class lookup")
            reverse_names.update(names)
        return identifier


def check_marker(archive: Path, identifier: str) -> None:
    """Cross-check the mapping against the embedded R8 DEX marker, not the APK filename."""
    with zipfile.ZipFile(archive) as package:
        names = package.namelist()
        if len(set(names)) != len(names) or "classes.dex" not in names:
            raise ValueError("Duplicate archive entries or missing primary DEX")
        for name in names:
            if not re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", name):
                continue
            with package.open(name) as dex:
                if not re.fullmatch(rb"dex\n\d{3}\x00", dex.read(8)):
                    raise ValueError(f"Invalid DEX header: {name}")
                tail = b""
                for chunk in iter(lambda: dex.read(1024 * 1024), b""):
                    data = tail + chunk
                    for match in re.finditer(rb"~~R8(\{[^\x00]{1,4096}\})\x00", data):
                        try:
                            marker = json.loads(match[1])
                        except (UnicodeError, json.JSONDecodeError):
                            continue
                        if (marker.get("backend") == "dex" and marker.get("compilation-mode") == "release"
                                and marker.get("pg-map-id") == identifier):
                            return
                    tail = data[-4200:]
    raise ValueError("No R8 DEX marker matches this mapping")


def _class_flags(owner: str, smali: str) -> set[str]:
    descriptor = "L" + owner.replace(".", "/") + ";"
    classes = [line.split() for line in smali.splitlines() if line.startswith(".class ")]
    if len(classes) != 1 or classes[0][-1] != descriptor:
        raise ValueError(f"Missing or ambiguous DEX class: {owner}")
    return set(classes[0][1:-1])


def check_class(owner: str, smali: str) -> None:
    _class_flags(owner, smali)
    methods = JNI_METHODS.get(owner) or CALLBACKS[owner]
    for name, signature in methods.items():
        declarations = [line.split() for line in smali.splitlines()
                        if line.startswith(".method ") and line.split()[-1].startswith(name + "(")]
        if len(declarations) != 1 or declarations[0][-1] != name + signature:
            raise ValueError(f"Missing, overloaded or altered DEX method: {owner}.{name}")
        flags = set(declarations[0][1:-1])
        if owner in JNI_METHODS:
            if not {"static", "native"} <= flags:
                raise ValueError(f"Expected static native: {owner}.{name}")
        elif "public" not in flags or {"static", "native"} & flags:
            raise ValueError(f"Expected public instance callback: {owner}.{name}")


def _reverse_names(lines: Iterable[str]) -> dict[str, str]:
    """Keep only class headers from the verified mapping. Never translate member names."""
    wanted = {*INTERFACES, DISPATCHER, NODE, WEB_CONFIG}
    result = {}
    for line in lines:
        if line.startswith((" ", "#", "\t")):
            continue
        match = re.fullmatch(r"(\S+) -> (\S+):", line.rstrip())
        if match and (match[1] in wanted or match[1].startswith(tuple(TOKEN_SITES))):
            # The Windows apkanalyzer launcher is a batch file. Only forward binary class names.
            if not re.fullmatch(r"[\w$]+(?:\.[\w$]+)*", match[2]):
                raise ValueError("Invalid reverse JNI class mapping")
            if match[1] in result and result[match[1]] != match[2]:
                raise ValueError("Conflicting R8 class mappings for a reverse JNI contract")
            result[match[1]] = match[2]
    return result


def check_instance(owner: str, smali: str, name: str, descriptor: str, *,
                   interface: bool = False, implements: str | None = None) -> None:
    flags = _class_flags(owner, smali)
    if interface != ("interface" in flags) or (not interface and "abstract" in flags):
        raise ValueError(f"Unexpected DEX class kind: {owner}")
    if implements is not None:
        expected = "L" + implements.replace(".", "/") + ";"
        if not any(line.split() == [".implements", expected] for line in smali.splitlines()):
            raise ValueError(f"Missing DEX interface: {owner}")
    # GetMethodID lookup includes the signature. Other descriptors, including synthetic
    # overloads, do not satisfy it. Reject duplicates of the exact signature.
    matches = [line.split() for line in smali.splitlines()
               if line.startswith(".method ") and line.split()[-1] == name + descriptor]
    if len(matches) != 1:
        raise ValueError(f"Missing or ambiguous DEX instance method: {owner}.{name}")
    modifiers = set(matches[0][1:-1])
    if ("public" not in modifiers or {"private", "protected", "native", "static"} & modifiers
            or interface != ("abstract" in modifiers)
            or (name == "<init>") != ("constructor" in modifiers)):
        raise ValueError(f"Invalid DEX instance flags: {owner}.{name}")


def _check_web_config(owner: str, smali: str) -> None:
    # 首批仅核对原版本明确按字段名合并的三个布尔值。旧项目读回仍需独立验证。
    check_instance(owner, smali, "<init>", "()V")
    fields = [line.split("=", 1)[0].split() for line in smali.splitlines() if line.startswith(".field ")]
    for name in ("javaScriptEnabled", "domStorageEnabled", "allowFileAccess"):
        found = [parts for parts in fields if parts[-1] == name + ":Z"]
        if len(found) != 1 or {"static", "transient"} & set(found[0][1:-1]):
            raise ValueError(f"Missing or non-persistent WebViewConfig field: {name}")


def reverse_contract_gaps(names: dict[str, str], read: Callable[[str], str]) -> list[str]:
    """Report source-side identities only, without analyzer output, file paths or mapped names."""
    gaps = []

    def inspect(label: str, owner: str, check: Callable[[str], None]) -> None:
        try:
            check(read(owner))
        except RuntimeError:
            gaps.append(label + ": analyzer unavailable")
        except ValueError:
            gaps.append(label + ": DEX contract mismatch")

    for original, method in INTERFACES.items():
        owner = names.get(original, original)
        inspect(original, owner, lambda code: check_instance(owner, code, *method, interface=True))

    dispatcher = names.get(DISPATCHER, DISPATCHER)
    inspect(DISPATCHER, dispatcher, lambda code: check_instance(
        dispatcher, code, *INTERFACES[HOST], implements=names.get(HOST, HOST)))
    node = names.get(NODE, NODE)
    inspect(NODE, node, lambda code: check_instance(node, code, "onOutput", f"({STRING}Z)V"))
    config = names.get(WEB_CONFIG, WEB_CONFIG)
    inspect(WEB_CONFIG, config, lambda code: _check_web_config(config, code))

    # FindClass("kotlin/Pair") 按原名执行，不能用 mapping 中的替代类名通过检查。
    def check_pair(code: str) -> None:
        for getter in ("getFirst", "getSecond"):
            check_instance(PAIR, code, getter, "()Ljava/lang/Object;")

    inspect(PAIR, PAIR, check_pair)
    for prefix, interface in TOKEN_SITES.items():
        candidates = {mapped for source, mapped in names.items() if source.startswith(prefix)}
        for candidate in sorted(candidates):
            try:
                check_instance(candidate, read(candidate), *INTERFACES[interface],
                               implements=names.get(interface, interface))
            except (RuntimeError, ValueError):
                # 同作用域可能含普通 lambda，只有真正实现该接口的具体类才算命中。
                continue
            break
        else:
            gaps.append(prefix + (": implementation unverified" if candidates else ": missing mapping"))
    return gaps


def audit(apk: Path, mapping: Path, apkanalyzer: Path, *, require_reverse: bool = False) -> dict[str, object]:
    if not apkanalyzer.is_file():
        raise ValueError(f"Missing apkanalyzer: {apkanalyzer}")
    names: dict[str, str] = {}
    identifier = mapping_id(mapping, reverse_names=names)
    check_marker(apk, identifier)
    for owner in (*JNI_METHODS, *CALLBACKS):
        # 不传入反混淆文件。验证安装后真正存在的类名与方法签名。
        check_class(owner, _run_apkanalyzer(apkanalyzer, ["dex", "code", "--class", owner], apk))
    gaps = reverse_contract_gaps(names, lambda owner: _run_apkanalyzer(
        apkanalyzer, ["dex", "code", "--class", owner], apk))
    if gaps and require_reverse:
        raise ValueError("Unverified reverse contracts: " + ", ".join(gaps))
    with apk.open("rb") as source:
        return {"archiveSha256": hashlib.file_digest(source, "sha256").hexdigest(),
                "r8MapId": identifier, "jniMethods": sum(map(len, JNI_METHODS.values())),
                "callbacks": sum(map(len, CALLBACKS.values())), "reverseContractGaps": gaps}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--mapping", required=True, type=Path)
    parser.add_argument("--apkanalyzer", required=True, type=Path)
    parser.add_argument("--require-reverse-contracts", action="store_true",
                        help="Fail on reverse JNI and persisted-field gaps after baseline review")
    args = parser.parse_args()
    print(json.dumps(audit(args.apk, args.mapping, args.apkanalyzer,
                           require_reverse=args.require_reverse_contracts), indent=2))


if __name__ == "__main__":
    main()
