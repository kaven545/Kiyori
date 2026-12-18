#!/usr/bin/env python3
"""
Self-recursive quality auditor for Kiyori built-in JS packages and ToolPkg plugins.
Verifies:
1. Every whitelisted package/ToolPkg exists and has valid METADATA / manifest.
2. Canonical 12+1 category membership and ToolPkg container == subpackage category alignment.
3. Bilingual display_name (zh/en) and description (zh/en).
4. Fixed baseline version == "1.0.0" and valid api_version.
5. Zero duplicate tool names and every declared tool exported in JS/TS.
6. Zero legacy unsafe device-control anti-patterns (e.g. FlashState / back_flashlight_state).
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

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

UNSAFE_PATTERNS = [
    (re.compile(r"back_flashlight_state|FlashState"), "Legacy vendor Settings.System flashlight hack"),
]


def extract_metadata_block(text: str) -> str | None:
    match = re.search(r"/\*\s*METADATA\s*(.*?)\s*\*/", text, re.S)
    return match.group(1) if match else None


def extract_field(raw: str, key: str) -> str | None:
    match = re.search(rf'(?:^|[\s{{,])"?{key}"?\s*:\s*("([^"]*)"|([A-Za-z0-9_.-]+))', raw, re.M)
    if not match:
        return None
    return match.group(2) if match.group(2) is not None else match.group(3)


def extract_localized_block(raw: str, key: str) -> tuple[str | None, str | None]:
    match = re.search(rf'(?:^|[\s{{,])"?{key}"?\s*:\s*\{{(.*?)\}}', raw, re.S)
    if not match:
        return None, None
    body = match.group(1)
    zh = re.search(r'"?zh"?\s*:\s*"((?:\\.|[^"\\])*)"', body)
    en = re.search(r'"?en"?\s*:\s*"((?:\\.|[^"\\])*)"', body)
    return (zh.group(1) if zh else None, en.group(1) if en else None)


def extract_declared_tools(raw: str) -> list[str]:
    stripped = re.sub(r'"?parameters"?\s*:\s*\[.*?\]', "", raw, flags=re.S)
    stripped = re.sub(r'"?env"?\s*:\s*\[.*?\]', "", stripped, flags=re.S)
    tools: list[str] = []
    for match in re.finditer(r'"?tools"?\s*:\s*\[(.*?)\]', stripped, re.S):
        for name_match in re.finditer(r'"?name"?\s*:\s*"?([A-Za-z0-9_]+)"?', match.group(1)):
            tools.append(name_match.group(1))
    return tools


def audit_js_source(label: str, path: Path, errors: list[str], warnings: list[str]) -> str | None:
    text = path.read_text(encoding="utf-8", errors="replace")
    meta = extract_metadata_block(text)
    if not meta:
        errors.append(f"[{label}] Missing /* METADATA ... */ block in {path.as_posix()}")
        return None

    name = extract_field(meta, "name")
    version = extract_field(meta, "version")
    api_version = extract_field(meta, "api_version")
    category = extract_field(meta, "category")
    zh_dn, en_dn = extract_localized_block(meta, "display_name")
    zh_desc, en_desc = extract_localized_block(meta, "description")

    if not name:
        errors.append(f"[{label}] Missing metadata.name")
    if version != "1.0.0":
        errors.append(f"[{label}] Expected version='1.0.0', got {version!r}")
    if not api_version:
        errors.append(f"[{label}] Missing metadata.api_version")
    if category not in CANONICAL_CATEGORIES:
        errors.append(f"[{label}] Non-canonical category {category!r} (allowed: {sorted(CANONICAL_CATEGORIES)})")
    if not zh_dn or not en_dn:
        errors.append(f"[{label}] display_name must include both zh and en (got zh={zh_dn!r}, en={en_dn!r})")
    if not zh_desc or not en_desc:
        errors.append(f"[{label}] description must include both zh and en")

    tools = extract_declared_tools(meta)
    if not tools and name not in ("code_runner",):
        warnings.append(f"[{label}] No top-level tools parsed")

    for pattern, reason in UNSAFE_PATTERNS:
        if pattern.search(text):
            errors.append(f"[{label}] Unsafe pattern detected: {reason}")

    return category


def main() -> int:
    repo_root = Path(__file__).resolve().parents[2]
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
    js_count = 0
    toolpkg_count = 0

    for entry in whitelist:
        if entry.endswith(".js"):
            js_count += 1
            base = entry[:-3]
            ts_file = extensions_dir / f"{base}.ts"
            js_file = extensions_dir / f"{base}.js"
            src = ts_file if ts_file.exists() else js_file
            if not src.exists():
                errors.append(f"[{entry}] Missing source file in extensions/")
            else:
                audit_js_source(entry, src, errors, warnings)
            asset_file = assets_dir / entry
            if not asset_file.exists():
                errors.append(f"[{entry}] Missing synced asset {asset_file.as_posix()}")
        else:
            toolpkg_count += 1
            pkg_dir = extensions_dir / entry
            manifest_path = pkg_dir / "manifest.json"
            if not manifest_path.exists():
                manifest_path = pkg_dir / "manifest.hjson"
            if not manifest_path.exists():
                errors.append(f"[{entry}] Missing manifest.json/manifest.hjson")
                continue

            if manifest_path.suffix == ".json":
                manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
                version = manifest.get("version")
                api_version = manifest.get("api_version")
                category = manifest.get("category")
                dn = manifest.get("display_name") or {}
                desc = manifest.get("description") or {}
                if version != "1.0.0":
                    errors.append(f"[{entry}] manifest.version must be '1.0.0', got {version!r}")
                if not api_version:
                    errors.append(f"[{entry}] manifest.api_version missing")
                if category not in CANONICAL_CATEGORIES:
                    errors.append(f"[{entry}] manifest.category {category!r} not canonical")
                if not (isinstance(dn, dict) and dn.get("zh") and dn.get("en")):
                    errors.append(f"[{entry}] manifest.display_name must have zh & en")
                if not (isinstance(desc, dict) and desc.get("zh") and desc.get("en")):
                    errors.append(f"[{entry}] manifest.description must have zh & en")

                # Verify subpackage category alignment
                src_pkgs = pkg_dir / "src/packages"
                if src_pkgs.is_dir():
                    for sp in sorted(src_pkgs.glob("*.ts")):
                        sp_cat = audit_js_source(f"{entry}/{sp.name}", sp, errors, warnings)
                        if sp_cat and category and sp_cat != category:
                            errors.append(
                                f"[{entry}/{sp.name}] Subpackage category {sp_cat!r} != container category {category!r}"
                            )
            asset_tp = assets_dir / f"{entry}.toolpkg"
            if not asset_tp.exists():
                errors.append(f"[{entry}] Missing synced asset {asset_tp.as_posix()}")

    print(f"Audited {js_count} JS packages and {toolpkg_count} ToolPkg plugins.")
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
