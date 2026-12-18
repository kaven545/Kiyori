#!/usr/bin/env python3
"""
Structural quality auditor for Kiyori built-in JS packages, ToolPkg plugins, synced assets,
and optional built APK archives.

Verifies:
1. Every whitelisted package/ToolPkg exists and has parseable METADATA / manifest (real HJSON/JSON parser).
2. Canonical 12+1 category membership and ToolPkg container == subpackage category alignment.
3. Bilingual display_name (zh/en) and description (zh/en) on packages, tools, and parameters.
4. Fixed baseline version == "1.0.0" and valid api_version in SUPPORTED_API_VERSIONS.
5. Zero duplicate tool names per package/state and zero duplicate parameter names per tool.
6. Every non-advice declared tool is actually exported in the compiled/synced JS bundle.
7. Source-to-asset byte-for-byte parity for JS packages and archive/banner parity for ToolPkgs.
8. Zero retired packages (e.g. google_search.js) left in assets or APK.
9. Zero legacy unsafe device-control anti-patterns (e.g. FlashState / back_flashlight_state).
10. Optional `--apk <path>` mode audits the actual built APK's `assets/packages/` entries.
"""
from __future__ import annotations

import argparse
import io
import json
import re
import sys
import zipfile
from pathlib import Path
from typing import Any

CANONICAL_CATEGORIES = {
    "Search",
    "Life",
    "File",
    "Media",
    "Draw",
    "Academic",
    "Development",
    "Automation",
    "Chat",
    "Memory",
    "Network",
    "System",
    "Other",
}

SUPPORTED_API_VERSIONS = {"1.0.0", "1.0.1", "1.1.0", "1.2.0", "2.0.0", "2.0.1"}

RETIRED_ASSET_NAMES = {"google_search.js"}

UNSAFE_PATTERNS = [
    (re.compile(r"back_flashlight_state|FlashState"), "Legacy vendor Settings.System flashlight hack"),
]


class HjsonParseError(ValueError):
    pass


def parse_hjson_or_json(text: str) -> Any:
    """
    Deterministic parser supporting JSON + HJSON subset used across Operit/Kiyori metadata
    and manifests (comments, unquoted keys, trailing commas, single/double/triple-quoted strings,
    newline-delimited entries, quoteless string values).
    """
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        pass

    s = text.lstrip("\ufeff")
    n = len(s)
    pos = 0

    def skip_ws_and_comments(stop_at_newline: bool = False) -> None:
        nonlocal pos
        while pos < n:
            ch = s[pos]
            if ch in (" ", "\t", "\r") or (not stop_at_newline and ch == "\n"):
                pos += 1
                continue
            if ch == "#":
                while pos < n and s[pos] != "\n":
                    pos += 1
                continue
            if ch == "/" and pos + 1 < n:
                nxt = s[pos + 1]
                if nxt == "/":
                    pos += 2
                    while pos < n and s[pos] != "\n":
                        pos += 1
                    continue
                if nxt == "*":
                    end = s.find("*/", pos + 2)
                    if end < 0:
                        raise HjsonParseError("Unterminated block comment")
                    pos = end + 2
                    continue
            break

    def parse_quoted_string(quote: str) -> str:
        nonlocal pos
        # Triple-quoted multiline string
        if s[pos : pos + 3] == quote * 3:
            pos += 3
            if pos < n and s[pos] == "\r":
                pos += 1
            if pos < n and s[pos] == "\n":
                pos += 1
            end = s.find(quote * 3, pos)
            if end < 0:
                raise HjsonParseError("Unterminated triple-quoted string")
            val = s[pos:end]
            pos = end + 3
            return val

        pos += 1
        out: list[str] = []
        escapes = {'"': '"', "'": "'", "\\": "\\", "/": "/", "b": "\b", "f": "\f", "n": "\n", "r": "\r", "t": "\t"}
        while pos < n:
            ch = s[pos]
            if ch == quote:
                pos += 1
                return "".join(out)
            if ch == "\\":
                pos += 1
                if pos >= n:
                    raise HjsonParseError("Unterminated escape sequence")
                esc = s[pos]
                if esc == "u":
                    hex_str = s[pos + 1 : pos + 5]
                    if len(hex_str) != 4:
                        raise HjsonParseError("Invalid unicode escape")
                    out.append(chr(int(hex_str, 16)))
                    pos += 5
                else:
                    out.append(escapes.get(esc, esc))
                    pos += 1
            else:
                out.append(ch)
                pos += 1
        raise HjsonParseError("Unterminated string literal")

    def parse_key() -> str:
        nonlocal pos
        skip_ws_and_comments()
        if pos >= n:
            raise HjsonParseError("Unexpected EOF while parsing key")
        if s[pos] in ('"', "'"):
            return parse_quoted_string(s[pos])
        start = pos
        while pos < n and s[pos] not in (":", "{", "}", "[", "]", ",", "\n", "\r"):
            pos += 1
        key = s[start:pos].strip()
        if not key:
            raise HjsonParseError(f"Empty key at offset {start}")
        return key

    def parse_primitive_or_quoteless() -> Any:
        nonlocal pos
        start = pos
        while pos < n and s[pos] not in ("\n", "\r", ",", "}", "]"):
            if s[pos] == "/" and pos + 1 < n and s[pos + 1] in ("/", "*"):
                break
            if s[pos] == "#":
                break
            pos += 1
        raw = s[start:pos].strip()
        if raw == "true":
            return True
        if raw == "false":
            return False
        if raw == "null":
            return None
        if re.fullmatch(r"-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?", raw):
            return int(raw) if "." not in raw and "e" not in raw.lower() else float(raw)
        return raw

    def parse_value() -> Any:
        nonlocal pos
        skip_ws_and_comments()
        if pos >= n:
            raise HjsonParseError("Unexpected EOF while parsing value")
        ch = s[pos]
        if ch == "{":
            return parse_object()
        if ch == "[":
            return parse_array()
        if ch in ('"', "'"):
            return parse_quoted_string(ch)
        return parse_primitive_or_quoteless()

    def parse_object() -> dict[str, Any]:
        nonlocal pos
        assert s[pos] == "{"
        pos += 1
        obj: dict[str, Any] = {}
        while True:
            skip_ws_and_comments()
            if pos >= n:
                raise HjsonParseError("Unterminated object")
            if s[pos] == "}":
                pos += 1
                return obj
            key = parse_key()
            skip_ws_and_comments()
            if pos >= n or s[pos] != ":":
                raise HjsonParseError(f"Expected ':' after key {key!r} at offset {pos}")
            pos += 1
            val = parse_value()
            obj[key] = val
            skip_ws_and_comments()
            if pos < n and s[pos] == ",":
                pos += 1

    def parse_array() -> list[Any]:
        nonlocal pos
        assert s[pos] == "["
        pos += 1
        arr: list[Any] = []
        while True:
            skip_ws_and_comments()
            if pos >= n:
                raise HjsonParseError("Unterminated array")
            if s[pos] == "]":
                pos += 1
                return arr
            arr.append(parse_value())
            skip_ws_and_comments()
            if pos < n and s[pos] == ",":
                pos += 1

    skip_ws_and_comments()
    result = parse_value()
    return result


def extract_metadata_block(text: str) -> str | None:
    match = re.search(r"/\*\s*METADATA\s*(.*?)\s*\*/", text, re.S)
    return match.group(1) if match else None


def has_bilingual_text(value: Any) -> bool:
    return (
        isinstance(value, dict)
        and isinstance(value.get("zh"), str)
        and bool(value["zh"].strip())
        and isinstance(value.get("en"), str)
        and bool(value["en"].strip())
    )


def extract_js_export_names(js_text: str) -> set[str]:
    """
    Extract exported symbol names from compiled/bundled CommonJS or esbuild JS files.
    Covers `exports.foo =`, `exports["foo"] =`, `Object.defineProperty(exports, "foo", ...)`,
    `module.exports = { foo, bar: ... }`, and esbuild `__export(x, { foo: () => ... })`.
    """
    names: set[str] = set()
    for m in re.finditer(r"(?:\bmodule\.)?\bexports\.([A-Za-z_$][A-Za-z0-9_$]*)\s*=", js_text):
        names.add(m.group(1))
    for m in re.finditer(r"""(?:\bmodule\.)?\bexports\[["']([A-Za-z_$][A-Za-z0-9_$]*)["']\]\s*=""", js_text):
        names.add(m.group(1))
    for m in re.finditer(r"""Object\.defineProperty\s*\(\s*exports\s*,\s*["']([A-Za-z_$][A-Za-z0-9_$]*)["']""", js_text):
        names.add(m.group(1))
    # esbuild CJS helper pattern: `...({ tool_a: () => ..., tool_b: () => ... })`
    for m in re.finditer(r"([A-Za-z_$][A-Za-z0-9_$]*)\s*:\s*\(\s*\)\s*=>", js_text):
        names.add(m.group(1))
    # module.exports = { foo, bar: ... }
    for m in re.finditer(r"module\.exports\s*=\s*\{([^}]{1,8000})\}", js_text, re.S):
        body = m.group(1)
        for key_match in re.finditer(r"""(?:["']?([A-Za-z_$][A-Za-z0-9_$]*)["']?)\s*(?::|,|\}|$)""", body):
            names.add(key_match.group(1))
    return names


def audit_tools_list(
    label: str,
    tools: Any,
    exported_names: set[str] | None,
    errors: list[str],
    stats: dict[str, int],
) -> set[str]:
    declared_names: set[str] = set()
    if not isinstance(tools, list):
        return declared_names

    seen_tools: set[str] = set()
    for idx, tool in enumerate(tools):
        if not isinstance(tool, dict):
            errors.append(f"[{label}] tools[{idx}] must be an object")
            continue
        tname = tool.get("name")
        if not isinstance(tname, str) or not tname.strip():
            errors.append(f"[{label}] tools[{idx}] missing valid name")
            continue
        tname = tname.strip()
        stats["tools"] += 1
        if tname in seen_tools:
            errors.append(f"[{label}] Duplicate tool name '{tname}'")
        seen_tools.add(tname)
        declared_names.add(tname)

        if not has_bilingual_text(tool.get("description")):
            errors.append(f"[{label}:{tname}] Tool description must include non-empty zh and en")

        is_advice = tool.get("advice") is True
        if is_advice:
            stats["advice_tools"] += 1
        elif exported_names is not None and tname not in exported_names:
            errors.append(f"[{label}:{tname}] Declared tool is not exported in compiled JS")

        params = tool.get("parameters", [])
        if params is not None and not isinstance(params, list):
            errors.append(f"[{label}:{tname}] parameters must be a list")
            continue
        seen_params: set[str] = set()
        for pidx, param in enumerate(params or []):
            if not isinstance(param, dict):
                errors.append(f"[{label}:{tname}] parameters[{pidx}] must be an object")
                continue
            pname = param.get("name")
            if not isinstance(pname, str) or not pname.strip():
                errors.append(f"[{label}:{tname}] parameters[{pidx}] missing name")
                continue
            pname = pname.strip()
            stats["params"] += 1
            if pname in seen_params:
                errors.append(f"[{label}:{tname}] Duplicate parameter name '{pname}'")
            seen_params.add(pname)
            if not has_bilingual_text(param.get("description")):
                errors.append(f"[{label}:{tname}.{pname}] Parameter description must include non-empty zh and en")
    return declared_names


def audit_metadata_document(
    label: str,
    text: str,
    exported_js_text: str | None,
    errors: list[str],
    warnings: list[str],
    stats: dict[str, int],
) -> dict[str, Any] | None:
    meta_raw = extract_metadata_block(text)
    if not meta_raw:
        errors.append(f"[{label}] Missing /* METADATA ... */ block")
        return None
    try:
        meta = parse_hjson_or_json(meta_raw)
    except Exception as exc:
        errors.append(f"[{label}] Failed to parse METADATA block: {exc}")
        return None
    if not isinstance(meta, dict):
        errors.append(f"[{label}] METADATA root must be an object")
        return None

    name = meta.get("name")
    version = meta.get("version")
    api_version = meta.get("api_version")
    category = meta.get("category")

    if not isinstance(name, str) or not name.strip():
        errors.append(f"[{label}] Missing metadata.name")
    if version != "1.0.0":
        errors.append(f"[{label}] Expected version='1.0.0', got {version!r}")
    if not isinstance(api_version, str) or api_version.strip() not in SUPPORTED_API_VERSIONS:
        errors.append(f"[{label}] Unsupported or missing metadata.api_version: {api_version!r}")
    if category not in CANONICAL_CATEGORIES:
        errors.append(f"[{label}] Non-canonical category {category!r} (allowed: {sorted(CANONICAL_CATEGORIES)})")
    if not has_bilingual_text(meta.get("display_name")):
        errors.append(f"[{label}] display_name must include non-empty zh and en")
    if not has_bilingual_text(meta.get("description")):
        errors.append(f"[{label}] description must include non-empty zh and en")

    exported = extract_js_export_names(exported_js_text) if exported_js_text is not None else None
    all_declared: set[str] = set()
    all_declared |= audit_tools_list(label, meta.get("tools", []), exported, errors, stats)

    states = meta.get("states")
    if isinstance(states, list):
        for state in states:
            if isinstance(state, dict):
                sid = state.get("id", "state")
                all_declared |= audit_tools_list(f"{label}[{sid}]", state.get("tools", []), exported, errors, stats)

    if not all_declared:
        warnings.append(f"[{label}] No tools declared in metadata")

    for pattern, reason in UNSAFE_PATTERNS:
        if pattern.search(text):
            errors.append(f"[{label}] Unsafe pattern detected in source: {reason}")
        if exported_js_text and pattern.search(exported_js_text):
            errors.append(f"[{label}] Unsafe pattern detected in compiled JS: {reason}")

    return meta


def audit_toolpkg_zip(
    label: str,
    zip_bytes: bytes,
    expected_manifest: dict[str, Any],
    expected_subpackage_metas: dict[str, dict[str, Any]],
    errors: list[str],
) -> None:
    try:
        with zipfile.ZipFile(io.BytesIO(zip_bytes), "r") as zf:
            names = set(zf.namelist())
            manifest_entry = "manifest.json" if "manifest.json" in names else ("manifest.hjson" if "manifest.hjson" in names else None)
            if manifest_entry is None:
                errors.append(f"[{label}] Archive missing manifest.json / manifest.hjson")
                return
            packed_manifest = parse_hjson_or_json(zf.read(manifest_entry).decode("utf-8"))
            for key in ("toolpkg_id", "version", "api_version", "category"):
                if packed_manifest.get(key) != expected_manifest.get(key):
                    errors.append(
                        f"[{label}] Archive manifest.{key}={packed_manifest.get(key)!r} != source {expected_manifest.get(key)!r}"
                    )
            main_rel = expected_manifest.get("main")
            if isinstance(main_rel, str) and main_rel and main_rel not in names:
                errors.append(f"[{label}] Archive missing declared main '{main_rel}'")

            for sp in expected_manifest.get("subpackages") or []:
                if not isinstance(sp, dict):
                    continue
                entry_rel = sp.get("entry")
                sp_id = sp.get("id")
                if not isinstance(entry_rel, str) or entry_rel not in names:
                    errors.append(f"[{label}] Archive missing subpackage entry '{entry_rel}'")
                    continue
                packed_js = zf.read(entry_rel).decode("utf-8", errors="replace")
                packed_meta_raw = extract_metadata_block(packed_js)
                if not packed_meta_raw:
                    errors.append(f"[{label}/{entry_rel}] Packed subpackage missing METADATA banner")
                    continue
                packed_meta = parse_hjson_or_json(packed_meta_raw)
                expected_sp = expected_subpackage_metas.get(str(sp_id))
                if expected_sp:
                    for key in ("name", "version", "api_version", "category"):
                        if packed_meta.get(key) != expected_sp.get(key):
                            errors.append(
                                f"[{label}/{entry_rel}] Packed banner {key}={packed_meta.get(key)!r} != source {expected_sp.get(key)!r} (stale dist!)"
                            )
    except zipfile.BadZipFile:
        errors.append(f"[{label}] Corrupted .toolpkg ZIP archive")


def run_audit(repo_root: Path, apk_path: Path | None = None) -> tuple[list[str], list[str], dict[str, int]]:
    whitelist_path = repo_root / "tools/example_packages/packages_whitelist.txt"
    extensions_dir = repo_root / "extensions"
    assets_dir = repo_root / "apps/android/src/main/assets/packages"

    whitelist = [
        line.strip()
        for line in whitelist_path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#")
    ]

    errors: list[str] = []
    warnings: list[str] = []
    stats = {"js_packages": 0, "toolpkgs": 0, "subpackages": 0, "tools": 0, "advice_tools": 0, "params": 0}

    # Check no retired assets remain in assets/packages/
    if assets_dir.is_dir():
        for retired in RETIRED_ASSET_NAMES:
            if (assets_dir / retired).exists():
                errors.append(f"[assets] Retired package still present: {retired}")

    expected_apk_assets: dict[str, bytes] = {}
    expected_toolpkg_specs: dict[str, tuple[dict[str, Any], dict[str, dict[str, Any]]]] = {}

    for entry in whitelist:
        if entry.endswith(".js"):
            stats["js_packages"] += 1
            base = entry[:-3]
            ts_file = extensions_dir / f"{base}.ts"
            js_file = extensions_dir / f"{base}.js"
            src = ts_file if ts_file.exists() else js_file
            asset_file = assets_dir / entry
            asset_text: str | None = None
            if not asset_file.exists():
                errors.append(f"[{entry}] Missing synced asset {asset_file.as_posix()}")
            else:
                asset_bytes = asset_file.read_bytes()
                expected_apk_assets[entry] = asset_bytes
                asset_text = asset_bytes.decode("utf-8", errors="replace")
                if js_file.exists() and js_file.read_bytes() != asset_bytes:
                    errors.append(f"[{entry}] Compiled extensions/{entry} != synced assets/packages/{entry}")

            if not src.exists():
                errors.append(f"[{entry}] Missing source file in extensions/")
            else:
                audit_metadata_document(entry, src.read_text(encoding="utf-8", errors="replace"), asset_text, errors, warnings, stats)
        else:
            stats["toolpkgs"] += 1
            pkg_dir = extensions_dir / entry
            manifest_path = pkg_dir / "manifest.json"
            if not manifest_path.exists():
                manifest_path = pkg_dir / "manifest.hjson"
            if not manifest_path.exists():
                errors.append(f"[{entry}] Missing manifest.json/manifest.hjson")
                continue

            try:
                manifest = parse_hjson_or_json(manifest_path.read_text(encoding="utf-8"))
            except Exception as exc:
                errors.append(f"[{entry}] Failed to parse {manifest_path.name}: {exc}")
                continue
            if not isinstance(manifest, dict):
                errors.append(f"[{entry}] Manifest root must be an object")
                continue

            version = manifest.get("version")
            api_version = manifest.get("api_version")
            category = manifest.get("category")
            if version != "1.0.0":
                errors.append(f"[{entry}] manifest.version must be '1.0.0', got {version!r}")
            if not isinstance(api_version, str) or api_version.strip() not in SUPPORTED_API_VERSIONS:
                errors.append(f"[{entry}] manifest.api_version invalid or unsupported: {api_version!r}")
            if category not in CANONICAL_CATEGORIES:
                errors.append(f"[{entry}] manifest.category {category!r} not canonical")
            if not has_bilingual_text(manifest.get("display_name")):
                errors.append(f"[{entry}] manifest.display_name must have non-empty zh & en")
            if not has_bilingual_text(manifest.get("description")):
                errors.append(f"[{entry}] manifest.description must have non-empty zh & en")

            expected_sub_metas: dict[str, dict[str, Any]] = {}
            subpkgs = manifest.get("subpackages") or []
            if isinstance(subpkgs, list):
                for sp in subpkgs:
                    if not isinstance(sp, dict):
                        continue
                    stats["subpackages"] += 1
                    sp_id = str(sp.get("id", ""))
                    entry_rel = str(sp.get("entry", ""))
                    dist_js = pkg_dir / entry_rel
                    dist_text = dist_js.read_text(encoding="utf-8", errors="replace") if dist_js.is_file() else None
                    if dist_text is None:
                        errors.append(f"[{entry}/{sp_id}] Missing compiled subpackage file {entry_rel}")

                    # Locate matching TS source under src/packages/
                    ts_candidate = pkg_dir / "src/packages" / f"{Path(entry_rel).stem}.ts"
                    src_text = ts_candidate.read_text(encoding="utf-8", errors="replace") if ts_candidate.is_file() else dist_text
                    if src_text is not None:
                        sp_meta = audit_metadata_document(
                            f"{entry}/{sp_id}", src_text, dist_text, errors, warnings, stats
                        )
                        if sp_meta:
                            expected_sub_metas[sp_id] = sp_meta
                            if sp_meta.get("category") and category and sp_meta["category"] != category:
                                errors.append(
                                    f"[{entry}/{sp_id}] Subpackage category {sp_meta['category']!r} != container category {category!r}"
                                )
                            # Also check dist JS banner matches source TS banner!
                            if ts_candidate.is_file() and dist_text is not None:
                                dist_meta_raw = extract_metadata_block(dist_text)
                                if not dist_meta_raw:
                                    errors.append(f"[{entry}/{sp_id}] Compiled {entry_rel} missing METADATA banner")
                                else:
                                    dist_meta = parse_hjson_or_json(dist_meta_raw)
                                    for key in ("name", "version", "api_version", "category"):
                                        if dist_meta.get(key) != sp_meta.get(key):
                                            errors.append(
                                                f"[{entry}/{sp_id}] Compiled {entry_rel} {key}={dist_meta.get(key)!r} != source {sp_meta.get(key)!r} (stale dist!)"
                                            )

            expected_toolpkg_specs[f"{entry}.toolpkg"] = (manifest, expected_sub_metas)
            asset_tp = assets_dir / f"{entry}.toolpkg"
            if not asset_tp.exists():
                errors.append(f"[{entry}] Missing synced asset {asset_tp.as_posix()}")
            else:
                audit_toolpkg_zip(f"asset:{entry}.toolpkg", asset_tp.read_bytes(), manifest, expected_sub_metas, errors)

    if apk_path is not None:
        if not apk_path.is_file():
            errors.append(f"[apk] APK file not found: {apk_path}")
        else:
            with zipfile.ZipFile(apk_path, "r") as apk:
                pkg_entries = {
                    name[len("assets/packages/") :]: name
                    for name in apk.namelist()
                    if name.startswith("assets/packages/") and "/" not in name[len("assets/packages/") :]
                }
                for retired in RETIRED_ASSET_NAMES:
                    if retired in pkg_entries:
                        errors.append(f"[apk] Retired package found inside APK: assets/packages/{retired}")
                for js_name, expected_bytes in expected_apk_assets.items():
                    if js_name not in pkg_entries:
                        errors.append(f"[apk] Missing JS package in APK: assets/packages/{js_name}")
                    elif apk.read(pkg_entries[js_name]) != expected_bytes:
                        errors.append(f"[apk] Byte mismatch for assets/packages/{js_name} vs local asset")
                for tp_name, (manifest, sub_metas) in expected_toolpkg_specs.items():
                    if tp_name not in pkg_entries:
                        errors.append(f"[apk] Missing ToolPkg in APK: assets/packages/{tp_name}")
                    else:
                        audit_toolpkg_zip(f"apk:{tp_name}", apk.read(pkg_entries[tp_name]), manifest, sub_metas, errors)

    return errors, warnings, stats


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Audit Kiyori built-in JS packages, ToolPkgs, and optional APK.")
    parser.add_argument("--apk", type=Path, default=None, help="Optional path to built APK to verify packed assets.")
    args = parser.parse_args(argv)

    repo_root = Path(__file__).resolve().parents[2]
    errors, warnings, stats = run_audit(repo_root, apk_path=args.apk)

    print(
        f"Audited {stats['js_packages']} JS packages, {stats['toolpkgs']} ToolPkg plugins "
        f"({stats['subpackages']} subpackages), {stats['tools']} tool declarations "
        f"({stats['advice_tools']} advice), {stats['params']} parameters."
    )
    if args.apk:
        print(f"Verified APK archive: {args.apk}")
    if warnings:
        print(f"Warnings ({len(warnings)}):")
        for w in warnings:
            print(f"  WARN: {w}")
    if errors:
        print(f"Errors ({len(errors)}):")
        for e in errors:
            print(f"  ERR:  {e}")
        return 1

    print("ALL BUILT-IN PACKAGES & TOOLPKGS PASSED AUDIT.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
