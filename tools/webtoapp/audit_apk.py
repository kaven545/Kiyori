"""Inspect the final host APK and the actual embedded standalone shell template."""
from __future__ import annotations
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]
# Reuse the existing DEX definition and aapt component parsers, not string references.
sys.path.insert(0, str(ROOT / "tools/nightmare_mobile"))
from audit_apk import components, dex_definitions


def inspect(apk: Path, aapt: Path, template: Path) -> dict:
    with zipfile.ZipFile(apk) as host:
        if "assets/subpack/android.apk" in host.namelist():
            raise ValueError("Retired Android template is still bundled")
        embedded = host.read("assets/template/webview_shell.apk")
        if embedded != template.read_bytes():
            raise ValueError("Embedded template differs from the source-built shell")
        classes = set().union(*(dex_definitions(host.read(name)) for name in host.namelist() if re.fullmatch(r"classes\d*\.dex", name)))
        required = {"Lcom/webtoapp/ui/MainActivity;", "Lcom/webtoapp/embedded/WebToAppBuildService;",
                    "Lcom/kiyori/app/KiyoriApplication;", "Lcom/kiyori/integration/webtoapp/WindowsWebExportActivity;"}
        if not required <= classes:
            raise ValueError(f"Host is missing embedded entry classes: {required - classes}")
        retired = {name for name in classes if name.startswith((
            "Lcom/kiyori/runtime/subpack/ApkEditor", "Lcom/kiyori/runtime/subpack/ApkReverseEngineer",
            "Lcom/ai/assistance/operit/core/subpack/KeyStoreHelper"))}
        if retired:
            raise ValueError(f"Retired Android packager classes are still bundled: {sorted(retired)}")
    with zipfile.ZipFile(io.BytesIO(embedded)) as shell:
        shell_classes = set().union(*(dex_definitions(shell.read(name)) for name in shell.namelist() if re.fullmatch(r"classes\d*\.dex", name)))
        forbidden = {name for name in shell_classes if name.startswith(("Lcom/kiyori/", "Lcom/ai/assistance/", "Lio/legado/", "Lcom/abrah/nightmare/", "Lcom/webtoapp/embedded/"))}
        if forbidden:
            raise ValueError(f"Host classes leaked into standalone shell: {sorted(forbidden)[:12]}")
        if "Lcom/webtoapp/ui/shell/ShellActivity;" not in shell_classes:
            raise ValueError("Standalone shell activity is missing")
        if any(name.startswith("assets/template/") for name in shell.namelist()):
            raise ValueError("Recursive shell template")
    tree = subprocess.check_output([str(aapt), "dump", "xmltree", str(apk), "AndroidManifest.xml"], text=True, encoding="utf-8")
    rows = components(tree)
    own = [row for row in rows if row.get("kind") in {"activity", "service", "receiver", "provider"}
           and row.get("name", "").startswith("com.webtoapp.")]
    for row in own:
        if not row.get("process", "").startswith(":webtoapp"):
            raise ValueError(f"Component escaped module process: {row}")
        expected_exported = "(type 0x12)0xffffffff" if row.get("name") == "com.webtoapp.ui.splash.SplashLauncherActivity" else "(type 0x12)0x0"
        if row.get("kind") == "activity" and row.get("exported") != expected_exported:
            raise ValueError(f"Embedded activity is exported: {row}")
    for name in ("com.webtoapp.ui.MainActivity", "com.webtoapp.embedded.WebToAppBuildService"):
        if not any(row.get("name") == name for row in own):
            raise ValueError(f"Manifest entry missing: {name}")
    badging = subprocess.check_output([str(aapt), "dump", "badging", str(apk)], text=True, encoding="utf-8")
    if len(re.findall(r"^launchable-activity:", badging, re.M)) != 1:
        raise ValueError("Host must have one launcher")
    if "package: name='com.kiyori'" not in badging:
        raise ValueError("Host installation identity changed")
    with tempfile.TemporaryDirectory() as temp:
        file = Path(temp) / "shell.apk"
        file.write_bytes(embedded)
        shell_badging = subprocess.check_output([str(aapt), "dump", "badging", str(file)], text=True, encoding="utf-8")
        if "package: name='com.webtoapp'" not in shell_badging:
            raise ValueError("Template is not the independent upstream shell")
    with apk.open("rb") as stream:
        apk_sha256 = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"apk": str(apk.resolve()), "sha256": apk_sha256,
            "bytes": apk.stat().st_size, "templateSha256": hashlib.sha256(embedded).hexdigest(),
            "templateBytes": len(embedded), "templateClassDefinitions": len(shell_classes),
            "isolatedComponents": len(own), "hostClassesAbsentFromTemplate": True,
            "deviceVerified": False, "generatedAppVerified": False}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--aapt", type=Path)
    parser.add_argument("--template", type=Path, default=ROOT / "build/android/webtoapp/shell/outputs/apk/release/shell-release.apk")
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    if args.aapt is None:
        sdk = os.environ.get("ANDROID_HOME")
        if not sdk:
            parser.error("Set ANDROID_HOME or pass --aapt")
        chain = json.loads((ROOT / "toolchains.json").read_text(encoding="utf-8"))
        args.aapt = Path(sdk) / "build-tools" / chain["android"]["buildTools"] / ("aapt.exe" if os.name == "nt" else "aapt")
    result = inspect(args.apk, args.aapt, args.template)
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))
