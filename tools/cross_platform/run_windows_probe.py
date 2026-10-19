"""Run the explicitly built engine probe without touching product data."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import subprocess
import sys


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", required=True, type=Path)
    probes = parser.add_mutually_exclusive_group()
    probes.add_argument("--file-access", action="store_true")
    probes.add_argument("--pty", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    report = args.report.resolve()
    if not report.is_relative_to(root / "work/cross_platform") or report.exists():
        raise ValueError("Use a new report path below ignored work/cross_platform, matching --probe-report at build time")
    bundle = root / "build/windows/x64/runner/Debug"
    startup = subprocess.STARTUPINFO()
    startup.dwFlags |= subprocess.STARTF_USESHOWWINDOW
    startup.wShowWindow = subprocess.SW_HIDE
    process = subprocess.run([str(bundle / "Kiyori.exe")], cwd=bundle, startupinfo=startup, capture_output=True, timeout=60)
    if process.returncode != 0:
        print(f"Engine probe exited with {process.returncode}", file=sys.stderr)
        return 1
    evidence = json.loads(report.read_text(encoding="utf-8"))
    expected = {"passed": True, "firstFrame": True, "product": "Kiyori", "targetOs": "windows", "targetArch": "x86_64", "protocolVersion": 1, "mismatchRejected": True, "sharedSearchPassed": True, "searchCancellationPassed": True, "modelStreamPassed": True, "modelStreamPortPassed": True, "responsesToolGroupPassed": True, "responsesToolProjectionPortPassed": True, "responsesProjectionPassed": True, "responsesProjectionPortPassed": True, "responsesRequestPassed": True, "responsesCompilerPassed": True, "responsesRequestPortPassed": True, "toolCoordinationPassed": True, "memoryPassed": True, "responsesCommitPassed": True}
    if args.file_access:
        expected = {"passed": True, "firstFrame": True, "fileAccessProtocolPassed": True,
                    "bindingLimit": 8, "arbitraryPathsRejected": True,
                    "closedBindingsRejected": True, "pickerExercised": False}
    if args.pty:
        expected = {"passed": True, "firstFrame": True, "ptyProtocolPassed": True,
                    "orderedInputPassed": True, "unicodePassed": True,
                    "naturalExitPassed": True, "bindingCleanupSettled": True}
    if evidence != expected:
        raise ValueError(f"Engine probe failed: {evidence}")
    print(json.dumps(evidence, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
