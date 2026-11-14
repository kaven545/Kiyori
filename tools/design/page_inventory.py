"""Inventory Android UI declaration candidates, never mark them visually accepted.

Downloaded plugins, WebView content and runtime reachability require separate review.
"""
from __future__ import annotations

import argparse
import csv
import io
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
REPORT = Path("docs/TODO/ui_style_unification/page_inventory.csv")
ENTRIES = Path("docs/TODO/ui_style_unification/entry_inventory.csv")
DECLARATION = re.compile(
    r"\bfun\s+(?:\w+\.)?(\w*(?:Screen|Page|Dialog|Drawer|Sheet|Panel|Popup|Overlay))\s*\("
)


def inventory(root: Path = ROOT) -> list[list[str]]:
    paths = subprocess.check_output(
        ["git", "-C", str(root), "ls-files", "-z", "--cached", "--others", "--exclude-standard"]
    ).decode("utf-8").split("\0")
    rows = []
    for relative in sorted(set(paths) - {""}):
        path = root / relative
        if path.is_symlink() or not path.is_file() or path.suffix != ".kt":
            continue
        if not relative.startswith(("apps/android/", "libraries/reader/app/")) or "/src/main/" not in relative:
            continue
        text = path.read_text(encoding="utf-8")
        if "@Composable" not in text:
            continue
        package = re.search(r"^package\s+([\w.]+)", text, re.M)
        for match in DECLARATION.finditer(text):
            # Deliberately broader than registered destinations: private dialogs and
            # panels need review too. Helpers require manual exclusion, never approval.
            rows.append([
                package[1] if package else "", match[1], relative,
                str(text.count("\n", 0, match.start()) + 1), "review_pending",
            ])
    return rows


def render(rows: list[list[str]]) -> str:
    output = io.StringIO(newline="")
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(["package", "symbol", "source", "line", "acceptance"])
    writer.writerows(rows)
    return output.getvalue()


def entry_inventory(root: Path = ROOT) -> str:
    """Keep non-Compose entry surfaces visible; declarations do not prove reachability."""
    java = root / "apps/android/src/main/java"
    screens = java / "com/kiyori/app/ai/screens/AiScreens.kt"
    registry = screens.with_name("ScreenRouteRegistry.kt")
    source = screens.read_text(encoding="utf-8")
    entries = registry.read_text(encoding="utf-8")
    declarations = list(re.finditer(r"^    data (?:object|class)\s+(\w+)", source, re.M))
    rows = []
    for index, declaration in enumerate(declarations):
        name = declaration[1]
        body = source[declaration.start():declarations[index + 1].start() if index + 1 < len(declarations) else len(source)]
        route = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1_\2", name)
        route = "native." + re.sub(r"([a-z\d])([A-Z])", r"\1_\2", route).lower()
        hosts = []
        for block in entries.split("hostEntryDefinition(")[1:]:
            if re.search(rf"screen\s*=\s*Screen\.{re.escape(name)}\b", block):
                entry = re.search(r'entryId\s*=\s*"([^"]+)"', block)
                if entry:
                    hosts.append(entry[1])
        calls = sorted(set(re.findall(r"\b([A-Z]\w*(?:Screen|Page|Route))\s*\(", body)) - {"Screen"})
        rows.append(["native_route", route, screens.relative_to(root).as_posix(),
                     ";".join(hosts), ";".join(calls), "review_pending"])
    settings = java / "com/kiyori/capability/settings/navigation/KiyoriSettingsRoute.kt"
    for name in re.findall(r"^    ([A-Z][A-Z_]+),?\s*$", settings.read_text(encoding="utf-8"), re.M):
        rows.append(["settings_route", name, settings.relative_to(root).as_posix(),
                     "KiyoriSettingsNavigationState", "KiyoriAppShell", "review_pending"])
    # Shell surfaces deliberately are not reflected Screen routes. Keep their existing owner.
    for entry, relative, symbol in (
        ("home", "app/shell/KiyoriSoftwareHome.kt", "KiyoriSoftwareHomePage"),
        ("minus_one", "app/ai/shell/KiyoriMinusOnePage.kt", "KiyoriMinusOnePage"),
        ("primary", "app/shell/KiyoriPrimaryNavigation.kt", "KiyoriPrimaryRootPage"),
        ("ai_drawer", "app/shell/KiyoriAiDrawer.kt", "KiyoriModalAiDrawer"),
        ("browser", "feature/browser/WebSessionBrowserScreen.kt", "WebSessionBrowserScreen"),
        ("file_home", "app/ai/shell/KiyoriFileHomePage.kt", "KiyoriFileManagementPage"),
        ("toolbox", "feature/toolbox/ToolboxPage.kt", "ToolboxPage"),
        ("documents", "feature/documents/DocumentWorkbenchHost.kt", "DocumentWorkbenchHost"),
        ("music", "feature/toolbox/music/MusicPlayerPage.kt", "MusicPlayerPage"),
    ):
        path = java / "com/kiyori" / relative
        if not re.search(rf"\bfun\s+{symbol}\s*\(", path.read_text(encoding="utf-8")):
            raise ValueError(f"Shell inventory needs review: {symbol}")
        rows.append(["shell_surface", entry, path.relative_to(root).as_posix(),
                     "KiyoriShellState", symbol, "review_pending"])
    android = "{http://schemas.android.com/apk/res/android}"
    for relative in ("apps/android/src/main/AndroidManifest.xml", "libraries/reader/app/src/main/AndroidManifest.xml"):
        manifest = root / relative
        for node in ET.parse(manifest).getroot().findall("./application/*"):
            if node.tag in {"activity", "activity-alias"}:
                rows.append([node.tag, node.get(android + "name", ""), relative,
                             "exported=" + node.get(android + "exported", "implicit"),
                             node.get(android + "targetActivity", ""), "review_pending"])
    reader_routes = root / "libraries/reader/app/src/main/java/io/legado/app/ui/main/MainNavKey.kt"
    for name in re.findall(r"^data (?:object|class)\s+(MainRoute\w+)", reader_routes.read_text(encoding="utf-8"), re.M):
        rows.append(["reader_route", name, reader_routes.relative_to(root).as_posix(),
                     "MainNavRouteTracker", "MainNavGraph", "review_pending"])
    whitelist = (root / "tools/example_packages/packages_whitelist.txt").read_text(encoding="utf-8")
    bundled = {line.strip().removesuffix(".js") for line in whitelist.splitlines() if line.strip() and not line.startswith("#")}
    for path in sorted((root / "extensions").rglob("*.ui.ts")):
        relative = path.relative_to(root).as_posix()
        package = path.relative_to(root / "extensions").parts[0]
        rows.append(["extension_ui", package, relative, "bundled" if package in bundled else "optional_source",
                     "ToolPkgComposeDslScreen", "review_pending"])
    output = io.StringIO(newline="")
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(["kind", "entry", "source", "registration", "target", "acceptance"])
    writer.writerows(rows)
    return output.getvalue()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args()
    rows = inventory()
    for relative, expected in ((REPORT, render(rows)), (ENTRIES, entry_inventory())):
        report = ROOT / relative
        if args.write:
            report.write_text(expected, encoding="utf-8", newline="\n")
        elif not report.exists() or report.read_text(encoding="utf-8") != expected:
            print(f"UI inventory is stale ({relative}): run .venv/Scripts/python.exe tools/design/page_inventory.py --write")
            return 1
    print(f"Android UI candidates: {len(rows)} symbols / {len({row[2] for row in rows})} files; acceptance remains review_pending")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
