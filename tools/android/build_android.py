"""Build the complete native Android application with pinned managed tools."""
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
    parser.parse_args()
    repository = Path(__file__).resolve().parents[2]
    if os.name != "nt":
        raise RuntimeError("Use the native Gradle entry on Linux/macOS; this entry selects managed Windows tools")
    if not inspect_environment(repository, Path(os.environ.get("KIYORI_ENVIRONMENT_ROOT", "D:/01_Environment")))["ready"]:
        raise RuntimeError("Pinned Android tools are not ready")
    command = ["cmd.exe", "/d", "/c", str(repository / "gradlew.bat"), ":app:assembleDebug"]
    command += ["--no-daemon", "--console=plain"]
    build = {"startedAtUtc": datetime.now(timezone.utc).isoformat(),
             "gitAtStart": git_state(repository), "command": command[3:]}
    result = subprocess.run(command, cwd=repository).returncode
    if result == 0:
        apk = repository / "build/android/app/outputs/apk/debug/app-debug.apk"
        print(verify_android_mode(apk))
        build["finishedAtUtc"] = datetime.now(timezone.utc).isoformat()
        contract = json.loads((repository / "toolchains.json").read_text(encoding="utf-8"))
        aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools" / contract["android"]["buildTools"] / "aapt.exe"
        print(json.dumps(export_apk(repository, aapt=aapt, build=build), ensure_ascii=False, indent=2))
    return result


if __name__ == "__main__":
    sys.exit(main())
