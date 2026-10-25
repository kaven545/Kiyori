"""冻结1MP四图与五个原生canvas的只读合同审计；不提供Android安装或执行授权。"""
from __future__ import annotations

import argparse
from dataclasses import asdict
import hashlib
import json
from pathlib import Path

from harem_containers import Npug, Operand, read_npug, require

SOURCE = Path(__file__).with_name("harem_1mp_source.json")


def quantized(operand: Operand) -> None:
    require(operand.storage == 1 and operand.quantization == 1 and operand.scale > 0
            and operand.zero_point == 0, "HAREM_1MP_REQUIRES_SYMMETRIC_INT16")


def validate_chain(graphs: list[Npug]) -> dict:
    require(len(graphs) == 4, "HAREM_1MP_FOUR_GRAPHS_REQUIRED")
    bridges = []
    for index, graph in enumerate(graphs):
        require(len(graph.inputs) == (70 if index == 3 else 68) and len(graph.outputs) == 1,
                "HAREM_1MP_IO_COUNT_MISMATCH")
        inputs = [graph.operands[i] for i in graph.inputs]
        output = graph.operands[graph.outputs[0]]
        for operand in inputs + [output]:
            quantized(operand)
        require(inputs[0].shape == (1, 4032, 68 if index == 0 else 2048)
                and inputs[1].shape == (1, 256, 1024) and inputs[2].shape == (1, 1, 256),
                "HAREM_1MP_PRIMARY_SHAPE_MISMATCH")
        require(all(value.shape == (1, 1, 2048) for value in inputs[3:-2])
                and inputs[-2].shape == inputs[-1].shape == (4032, 128),
                "HAREM_1MP_AUXILIARY_SHAPE_MISMATCH")
        require(output.shape == ((4032, 64) if index == 3 else (1, 56, 72, 2048)),
                "HAREM_1MP_OUTPUT_SHAPE_MISMATCH")
        if index:
            previous = graphs[index - 1].operands[graphs[index - 1].outputs[0]]
            require(previous.bytes == inputs[0].bytes and previous.scale == inputs[0].scale,
                    "HAREM_1MP_BRIDGE_QUANTIZATION_MISMATCH")
            bridges.append({"from_graph": index - 1, "to_graph": index, "bytes": previous.bytes,
                            "scale": previous.scale, "requantization_required": False})
    return {"tokens": 4032, "layers_per_graph": [7, 7, 7, 7], "bridges": bridges,
            "calls_per_8_steps": 32, "context_tokens": 256,
            "unresolved_bindings": ["256-element auxiliary input", "AMOD vector order and per-input scale",
                                    "RoPE table packing", "Euler noise/sigma convention", "VAE latent transform"],
            "execution_compatible": False, "device_executed": False}


def validate_vae(graph: Npug, canvas: dict) -> None:
    require(len(graph.inputs) == len(graph.outputs) == 1, "HAREM_1MP_VAE_IO_MISMATCH")
    input_value, output = graph.operands[graph.inputs[0]], graph.operands[graph.outputs[0]]
    quantized(input_value)
    quantized(output)
    h, w = canvas["latent_height"], canvas["latent_width"]
    require(h * w // 4 == 4032 and h % 2 == w % 2 == 0 and canvas["height"] == h * 8 and canvas["width"] == w * 8,
            "HAREM_1MP_CANVAS_MISMATCH")
    require(input_value.shape == (1, h, w, 16) and output.shape == (1, h * 8, w * 8, 3),
            "HAREM_1MP_VAE_SHAPE_MISMATCH")


def audit(directory: Path, bindings: Path | None = None) -> dict:
    source_raw = SOURCE.read_bytes()
    source = json.loads(source_raw)
    require(source["soc"] == "mt6991" and source["runtime_major"] == 8 and source["status"] == "source_audit_only",
            "HAREM_1MP_SOURCE_CONTRACT_MISMATCH")
    metadata = {Path(item["path"]).name: item for item in source["files"] if item["path"].startswith("aot/stub/")}
    graphs = {}
    for name, item in metadata.items():
        path = directory / name
        require(path.stat().st_size == item["size"], "HAREM_1MP_STUB_IDENTITY_MISMATCH")
        with path.open("rb") as stream:
            raw = stream.read(item["size"] + 1)
        require(len(raw) == item["size"] and hashlib.sha256(raw).hexdigest() == item["sha256"],
                "HAREM_1MP_STUB_IDENTITY_MISMATCH")
        graphs[path.stem] = read_npug(path, stub_only=True)
        with path.open("rb") as stream:
            require(hashlib.file_digest(stream, "sha256").hexdigest() == item["sha256"], "HAREM_1MP_STUB_CHANGED")
    result = validate_chain([graphs[name] for name in source["graphs"]])
    if bindings is not None:
        from harem_rope_contract import audit_rope
        result["rope"] = audit_rope(bindings, source, [graphs[name] for name in source["graphs"]])
        result["unresolved_bindings"].remove("RoPE table packing")
    for canvas in source["canvases"]:
        validate_vae(graphs[canvas["vae"]], canvas)
    result.update(status="harem_1mp_metadata_verified", source_sha256=hashlib.sha256(source_raw).hexdigest(),
                  verified_stub_files=len(metadata), canvases=source["canvases"],
                  compiled_files_verified=False, license_review_complete=False,
                  io={name: {"input_bytes": [value.operands[i].bytes for i in value.inputs],
                              "outputs": [asdict(value.operands[i]) for i in value.outputs]}
                      for name, value in graphs.items()})
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stubs", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--bindings", type=Path, help="完整冻结 RoPE 文件目录；另外核对五种画布的数学与物理布局")
    args = parser.parse_args()
    require(not args.report.exists(), "HAREM_REPORT_ALREADY_EXISTS")
    report = audit(args.stubs, args.bindings)
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({k: report[k] for k in ("status", "verified_stub_files", "calls_per_8_steps", "execution_compatible")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
