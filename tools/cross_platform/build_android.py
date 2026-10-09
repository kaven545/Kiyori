"""Build the complete Android host; foundation mode explicitly includes Flutter."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import subprocess
import sys

from check_environment import inspect_environment
from check_android_mode import verify_android_mode
from export_android import export_apk, git_state


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--foundation", action="store_true")
    args = parser.parse_args()
    repository = Path(__file__).resolve().parents[2]
    if os.name != "nt":
        raise RuntimeError("Use the native Gradle entry on Linux/macOS; this entry selects managed Windows tools")
    if not inspect_environment(repository, Path("D:/01_Environment"), "android")["ready"]:
        raise RuntimeError("Pinned Android tools are not ready")
    command = ["cmd.exe", "/d", "/c", str(repository / "gradlew.bat"), ":app:assembleDebug"]
    if args.foundation:
        # Pinned Flutter Add-to-app needs legacy DSL access for these two modules.
        # AGP 9.4 permits this without changing built-in Kotlin or the other modules.
        command += ["-Pkiyori.flutter.foundation=true", "-Ptarget-platform=android-arm64", "-Pandroid.newDsl.optOut=:app,:flutter"]
    command += ["--no-daemon", "--console=plain"]
    build = {"startedAtUtc": datetime.now(timezone.utc).isoformat(),
             "gitAtStart": git_state(repository), "command": command[3:]}
    result = subprocess.run(command, cwd=repository).returncode
    if result == 0:
        apk = repository / "apps/android/build/outputs/apk/debug/app-debug.apk"
        print(verify_android_mode(apk, foundation=args.foundation))
        build["finishedAtUtc"] = datetime.now(timezone.utc).isoformat()
        contract = json.loads((repository / "toolchains.json").read_text(encoding="utf-8"))
        aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools" / contract["android"]["buildTools"] / "aapt.exe"
        print(json.dumps(export_apk(repository, foundation=args.foundation, aapt=aapt, build=build), ensure_ascii=False, indent=2))
    return result


if __name__ == "__main__":
    sys.exit(main())
