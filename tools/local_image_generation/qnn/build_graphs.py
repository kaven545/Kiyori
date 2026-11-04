"""逐图导出、显式 FP16 转换并构建宿主库；HTP context 的组合编译另行执行。"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys

from compile_windows import digest
from sdk_onnx_converter import sdk_onnx_command
from prepare_sdk import ARCHIVE_SHA256


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", type=Path, required=True)
    parser.add_argument("--lora", type=Path, required=True)
    parser.add_argument("--template", type=Path, required=True)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--sdk-python", type=Path, required=True)
    parser.add_argument("--visual-studio", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--start-index", type=int, default=0)
    parser.add_argument("--stop-index", type=int, default=14)
    args = parser.parse_args()
    if not 0 <= args.start_index < args.stop_index <= 14:
        raise ValueError("Graph interval must be a nonempty subset of 0..14")
    source = json.loads((args.sdk / "source-audit.json").read_text(encoding="utf-8"))
    if source["archive_sha256"] != ARCHIVE_SHA256:
        raise ValueError("SDK source mismatch")
    root = Path(__file__).resolve().parents[3]
    here, output = Path(__file__).resolve().parent, args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    environment = dict(os.environ)
    sdk = args.sdk.resolve()
    environment.update({"QNN_SDK_ROOT": str(sdk), "QAIRT_SDK_ROOT": str(sdk), "PYTHONPATH": str(sdk / "lib/python")})
    environment["PATH"] = str(sdk / "lib/x86_64-windows-msvc") + os.pathsep + environment["PATH"]
    records = []
    for index in range(args.start_index, args.stop_index):
        part, segment = index // 7 + 1, index % 7
        directory = output / f"part{part}-g{segment:02d}"
        directory.mkdir()
        name = f"unet_part{part}_g{segment:02d}"
        print("export " + name, flush=True)
        commands = [
            ("export", [sys.executable, "-B", str(here / "export_global_dit.py"), "--base", str(args.base.resolve()), "--lora", str(args.lora.resolve()),
                "--template", str(args.template.resolve()), "--part", str(part), "--segment", str(segment), "--output", str(directory / "onnx")], None),
            ("convert", [*sdk_onnx_command(args.sdk_python, sdk / "bin/x86_64-windows-msvc/qnn-onnx-converter"),
                "--input_network", str(directory / "onnx" / (name + ".onnx")), "--output_path", str(directory / "qnn" / (name + ".cpp")),
                "--float_bitwidth", "16", "--preserve_io"], environment),
            ("host", [sys.executable, "-B", str(here / "compile_windows.py"), "--sdk", str(sdk), "--model", str(directory / "qnn" / (name + ".cpp")),
                "--visual-studio", str(args.visual_studio.resolve()), "--output", str(directory / "host"), "--host-only"], None),
        ]
        for stage, command, env in commands:
            with (directory / (stage + ".log")).open("xb") as log:
                subprocess.run(command, cwd=root, env=env, stdout=log, stderr=subprocess.STDOUT, check=True)
            print(stage + " completed: " + name, flush=True)
            if stage == "convert":
                conversion = {"sdk_archive_sha256": ARCHIVE_SHA256, "float_bitwidth": 16, "preserve_io": True,
                    "input": {p.name: digest(p) for p in (directory / "onnx").iterdir() if p.suffix in (".onnx", ".data")},
                    "output": {p.name: digest(p) for p in (directory / "qnn").iterdir() if p.is_file()},
                    "log_sha256": digest(directory / "convert.log"), "device_executed": False}
                (directory / "conversion.json").write_text(json.dumps(conversion, indent=2) + "\n", encoding="utf-8", newline="\n")
        records.append({"graph": name, "export_sha256": digest(directory / "onnx/report.json"),
            "conversion_sha256": digest(directory / "conversion.json"), "host_sha256": digest(directory / "host/report.json")})
    report = output / f"batch-{args.start_index:02d}-{args.stop_index:02d}.json"
    with report.open("x", encoding="utf-8", newline="\n") as stream:
        json.dump({"schema": 1, "graphs": records, "source_sha256": digest(Path(__file__)), "device_executed": False}, stream, indent=2)
        stream.write("\n")


if __name__ == "__main__":
    main()
