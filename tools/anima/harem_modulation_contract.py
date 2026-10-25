"""固定Harem 4032-token AMOD的INT16字节路由；不推断采样sigma或执行NPU。"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path

from harem_containers import read_amod, read_npug, require
from harem_1mp_contract import SOURCE, validate_chain


def routes(steps: int, step: int, graph: int) -> list[dict]:
    require(type(steps) is int and steps in (8, 12) and type(step) is int and 0 <= step < steps and
            type(graph) is int and 0 <= graph < 4, "HAREM_AMOD_STEP_GRAPH_MISMATCH")
    first_layer, last_layer = graph * 7, graph * 7 + 7
    vectors = [layer * 9 + vector for layer in range(first_layer, last_layer) for vector in range(9)]
    if graph == 3:
        vectors += [252, 253]
    return [{"input": index + 3, "step_vector": vector, "offset": 20 + (step * 254 + vector) * 4096,
             "bytes": 4096} for index, vector in enumerate(vectors)]


def identity(path: Path, row: dict) -> None:
    require(path.stat().st_size == row["size"], "HAREM_AMOD_SOURCE_SIZE_MISMATCH")
    with path.open("rb") as stream:
        require(hashlib.file_digest(stream, "sha256").hexdigest() == row["sha256"], "HAREM_AMOD_SOURCE_SHA_MISMATCH")


def audit(directory: Path) -> dict:
    raw = SOURCE.read_bytes()
    source = json.loads(raw)
    graphs, graph_sources = [], []
    for name in source["graphs"]:
        row = next(item for item in source["files"] if item["path"] == f"aot/stub/{name}.npug")
        path = directory / Path(row["path"]).name
        identity(path, row)
        graphs.append(read_npug(path, stub_only=True))
        graph_sources.append(row)
    validate_chain(graphs)
    files = []
    for steps in (8, 12):
        row = next(item for item in source["files"] if item["path"] == f"models/miaomiao8/modsq16s4_4032_{steps}.bin")
        path = directory / Path(row["path"]).name
        identity(path, row)
        modulation = read_amod(path)
        require((modulation.steps, modulation.dimension, modulation.layers) == (steps, 2048, 28),
                "HAREM_AMOD_STRUCTURE_MISMATCH")
        bindings = []
        for step in range(steps):
            consumed = []
            for graph_index, graph in enumerate(graphs):
                route = routes(steps, step, graph_index)
                require(len(route) == len(graph.inputs) - 5, "HAREM_AMOD_INPUT_COUNT_MISMATCH")
                for binding in route:
                    operand = graph.operands[graph.inputs[binding["input"]]]
                    require(operand.storage == 1 and operand.quantization == 1 and operand.zero_point == 0 and
                            operand.shape == (1, 1, 2048) and operand.bytes == binding["bytes"],
                            "HAREM_AMOD_INPUT_BOUNDARY_MISMATCH")
                    binding["scale"] = operand.scale
                    consumed.append(binding["step_vector"])
                bindings.append({"step": step, "graph": graph_index, "route": route})
            require(consumed == list(range(254)), "HAREM_AMOD_VECTOR_COVERAGE_MISMATCH")
        identity(path, row)
        files.append({"source": row, "steps": steps, "bindings": bindings, "storage": "little_endian_int16",
                      "second_quantization_required": False})
    for row in graph_sources:
        identity(directory / Path(row["path"]).name, row)
    require(SOURCE.read_bytes() == raw, "HAREM_AMOD_MANIFEST_CHANGED")
    return {"schema_version": 1, "status": "harem_amod_byte_routes_verified", "files": files,
            "graph_sources": graph_sources, "source_sha256": hashlib.sha256(raw).hexdigest(),
            "device_executed": False, "execution_compatible": False,
            "limits": ["AMOD contains prequantized INT16 vectors, not FP16 tensors or floating modulation values.",
                       "Byte route and per-input scale verified; timestep/sigma correspondence and denoiser mathematics remain separate.",
                       "No target DLA restore, NPU execution or image quality acceptance."]}
