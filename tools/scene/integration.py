"""Import/audit the exact Scene reference inputs; never execute upstream code."""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import zipfile
from pathlib import Path
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[2]
DEST = ROOT / "libraries/scene"
COMMIT = "cfd05478b322ba91c315555b56fea95865efec4d"
LICENSE_ASSET = ROOT / "apps/android/src/main/assets/licenses/scene-GPL-3.0.txt"
FILES = [
    "LICENSE",
    "app/src/main/java/com/omarea/library/shell/CpuLoadUtils.java",
    "app/src/main/java/com/omarea/library/shell/CpuFrequencyUtils.java",
    "app/src/main/java/com/omarea/library/shell/GpuUtils.java",
    "app/src/main/java/com/omarea/library/shell/FpsUtils.kt",
]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["import", "audit"])
    parser.add_argument("--apk", type=Path, help="Additionally verify actual DEX definitions and packaged license")
    args = parser.parse_args()
    lock = DEST / "upstream.json"
    if args.command == "import":
        if lock.exists():
            raise SystemExit("Source lock already exists; audit or explicitly review a new revision.")
        entries = []
        for name in FILES:
            url = f"https://raw.githubusercontent.com/helloklf/vtools/{COMMIT}/{name}"
            with urlopen(url, timeout=30) as response:
                data = response.read(262145)
            if len(data) > 262144:
                raise SystemExit(f"Unexpected source size: {name}")
            target = DEST / "upstream" / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            entries.append({"path": name, "sha256": hashlib.sha256(data).hexdigest()})
        lock.write_text(json.dumps({"repository": "https://github.com/helloklf/vtools", "commit": COMMIT,
                                   "version": "5.0.0 Alpha", "license": "GPL-3.0", "files": entries},
                                  ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
        LICENSE_ASSET.parent.mkdir(parents=True, exist_ok=True)
        LICENSE_ASSET.write_bytes((DEST / "upstream/LICENSE").read_bytes())
    manifest = json.loads(lock.read_text(encoding="utf-8"))
    assert manifest["commit"] == COMMIT
    assert {item["path"] for item in manifest["files"]} == set(FILES)
    for item in manifest["files"]:
        assert hashlib.sha256((DEST / "upstream" / item["path"]).read_bytes()).hexdigest() == item["sha256"], item["path"]
    assert LICENSE_ASSET.read_bytes() == (DEST / "upstream/LICENSE").read_bytes(), "Packaged Scene license differs"
    if args.apk:
        # 复用阅读集成已使用的 class_defs 解析器，不把字符串池中的引用当作类已打包。
        sys.path.insert(0, str(ROOT / "tools/legado_md3"))
        from audit_integration import dex_classes
        required = {
            "com/kiyori/feature/toolbox/screens/performance/PerformanceMonitorActivity",
            "com/kiyori/feature/toolbox/screens/performance/PerformanceMonitorService",
            "com/kiyori/feature/toolbox/screens/performance/PerformanceMonitorScreenKt",
            "com/kiyori/integration/performance/PerformanceMonitorLauncher",
            "com/kiyori/runtime/performance/monitor/PerformanceMonitor",
            "com/kiyori/runtime/performance/monitor/PerformanceProbe",
            "com/kiyori/runtime/performance/monitor/PerformanceRecords",
        }
        definitions = set()
        with zipfile.ZipFile(args.apk) as package:
            assert package.read("assets/licenses/scene-GPL-3.0.txt") == LICENSE_ASSET.read_bytes()
            for name in package.namelist():
                if name.startswith("classes") and name.endswith(".dex"):
                    definitions.update(item.removeprefix("L").removesuffix(";") for item in dex_classes(package.read(name)))
        assert required <= definitions, f"Missing Scene runtime definitions: {sorted(required - definitions)}"
        print(f"APK: {len(required)} performance monitor class definitions and GPL license verified")
    print(f"Scene {COMMIT}: {len(FILES)} source inputs verified")


if __name__ == "__main__":
    main()
