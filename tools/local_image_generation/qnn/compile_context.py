"""将七个经过装载验证的双层全局图编译为一个 Anima 半段 context。"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import time

from compile_windows import digest
from prepare_sdk import ARCHIVE_SHA256


def validate_metadata(metadata, part, width, height):
    """检查真实 context IO，拒绝把单 block 或固定 1024 图装成高分辨率模型。"""
    info = metadata["info"]
    if info["socModel"] != 87 or info["contextMetadata"]["info"]["dspArch"] != 81 or info["backendId"] != 6:
        raise ValueError("Context is not SM8850 HTP v81")
    graphs = {g["info"]["graphName"]: g["info"] for g in info["graphs"]}
    expected = {f"unet_part{part}_g{i:02d}" for i in range(7)}
    if len(info["graphs"]) != 7 or set(graphs) != expected:
        raise ValueError("Context must contain exactly seven named two-layer graphs")
    hidden = [1, ((height + 15) // 16) * ((width + 15) // 16), 2048]
    latent, embedding, text = [1, 16, height // 8, width // 8], [1, 1, 2048], [1, 512, 1024]
    for segment in range(7):
        graph = graphs[f"unet_part{part}_g{segment:02d}"]
        first, last = part == 1 and segment == 0, part == 2 and segment == 6
        inputs = {"sample": latent, "timestamp": [1], "encoder_hidden_states": text} if first else {
            "hidden": hidden, "emb": embedding, "timestamp": [1], "context": text}
        outputs = {"out_sample": latent} if last else {"out_hidden": hidden}
        if first:
            outputs["emb"] = embedding
        for field, required in (("graphInputs", inputs), ("graphOutputs", outputs)):
            tensors = [t["info"] for t in graph[field]]
            if len(tensors) != len(required) or {t["name"]: t["dimensions"] for t in tensors} != required or any(
                    t["dataType"] != "QNN_DATATYPE_FLOAT_32" for t in tensors):
                raise ValueError(f"Compiled tensor contract mismatch: part {part}, segment {segment}, {field}")
    return max(g["graphBlobInfo"]["info"]["spillFillBufferSize"] for g in graphs.values())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--graphs", type=Path, nargs=7, required=True, help="Host build directories in segment order")
    parser.add_argument("--part", type=int, choices=(1, 2), required=True)
    parser.add_argument("--width", type=int, required=True)
    parser.add_argument("--height", type=int, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or not all(1024 <= v <= 2048 and v % 8 == 0 for v in (args.width, args.height)):
        raise ValueError("Requires supported native dimensions and a new output")
    sdk, output = args.sdk.resolve(), args.output.resolve()
    source = json.loads((sdk / "source-audit.json").read_text(encoding="utf-8"))
    if source["archive_sha256"] != ARCHIVE_SHA256:
        raise ValueError("SDK archive mismatch")
    files = {row["path"]: row["sha256"] for row in source["files"]}
    for name in ("bin/x86_64-windows-msvc/qnn-context-binary-generator.exe", "bin/x86_64-windows-msvc/qnn-context-binary-utility.exe",
                 "lib/x86_64-windows-msvc/QnnHtp.dll", "lib/x86_64-windows-msvc/QnnHtpNetRunExtensions.dll"):
        if digest(sdk / name) != files[name]:
            raise ValueError("SDK tool changed: " + name)
    models, records, names = [], [], []
    for segment, directory in enumerate(args.graphs):
        report = json.loads((directory / "report.json").read_text(encoding="utf-8"))
        library = (directory / "build/model.dll").resolve()
        name = f"unet_part{args.part}_g{segment:02d}"
        if (report["sdk_archive_sha256"] != ARCHIVE_SHA256 or report["graph_name"] != name or
                not report["host_load_verified"] or digest(library) != report["host_dll_sha256"]):
            raise ValueError("Host graph identity mismatch")
        models.append(str(library)); names.append(name)
        records.append({"graph": name, "report_sha256": digest(directory / "report.json"), "dll_sha256": digest(library)})
    output.mkdir(parents=True)
    config = output / "htp-v81.json"
    config.write_text(json.dumps({"graphs": [{"graph_names": names, "vtcm_mb": 8, "O": 3}],
        "devices": [{"soc_id": 87, "dsp_arch": "v81"}]}), encoding="utf-8")
    extension = output / "extension.json"
    extension.write_text(json.dumps({"backend_extensions": {"shared_library_path": str(sdk / "lib/x86_64-windows-msvc/QnnHtpNetRunExtensions.dll"),
        "config_file_path": str(config)}}), encoding="utf-8")
    environment = dict(os.environ)
    environment["PATH"] = str(sdk / "lib/x86_64-windows-msvc") + os.pathsep + environment["PATH"]
    started = time.perf_counter()
    with (output / "htp.log").open("xb") as log:
        subprocess.run([str(sdk / "bin/x86_64-windows-msvc/qnn-context-binary-generator.exe"), "--model", ",".join(models),
            "--backend", str(sdk / "lib/x86_64-windows-msvc/QnnHtp.dll"), "--binary_file", f"unet_part{args.part}",
            "--output_dir", str(output), "--config_file", str(extension), "--log_level", "warn"],
            cwd=output, env=environment, stdout=log, stderr=subprocess.STDOUT, check=True)
    binary = output / f"unet_part{args.part}.bin"
    with (output / "metadata.log").open("xb") as log:
        subprocess.run([str(sdk / "bin/x86_64-windows-msvc/qnn-context-binary-utility.exe"), "--context_binary", str(binary),
            "--json_file", str(output / "metadata.json")], cwd=output, env=environment, stdout=log, stderr=subprocess.STDOUT, check=True)
    metadata = json.loads((output / "metadata.json").read_text(encoding="utf-8"))
    spill = validate_metadata(metadata, args.part, args.width, args.height)
    report = {"schema": 1, "part": args.part, "width": args.width, "height": args.height,
        "sdk_archive_sha256": ARCHIVE_SHA256, "graphs": records, "spill_fill_bytes": spill, "seconds": time.perf_counter() - started,
        "metadata_sha256": digest(output / "metadata.json"), "htp_log_sha256": digest(output / "htp.log"),
        "artifact": {"file": binary.name, "bytes": binary.stat().st_size, "sha256": digest(binary)},
        "source_sha256": digest(Path(__file__)), "device_executed": False}
    (output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report), flush=True)


if __name__ == "__main__":
    main()
