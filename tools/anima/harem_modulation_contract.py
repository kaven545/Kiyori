"""固定Harem 4032-token AMOD的INT16字节路由；不推断采样sigma或执行NPU。"""

from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path

from harem_containers import read_amod, read_npug, require
from harem_1mp_contract import SOURCE, validate_chain

EXTRA_SOURCE = Path(__file__).with_name("harem_extra_steps_source.json")
SUPPORTED_STEPS = (6, 8, 10, 12)


def source_rows(directory: Path, extra_directory: Path | None = None) -> dict[int, tuple[Path, dict]]:
    source = json.loads(SOURCE.read_bytes())
    rows = {steps: (directory, next(row for row in source["files"]
            if row["path"] == f"models/miaomiao8/modsq16s4_4032_{steps}.bin")) for steps in (8, 12)}
    if extra_directory is not None:
        extra = json.loads(EXTRA_SOURCE.read_bytes())
        require(extra["schema_version"] == 1 and extra["soc"] == "mt6991" and extra["tokens"] == 4032 and
                extra["base_source_sha256"] == hashlib.sha256(SOURCE.read_bytes()).hexdigest(),
                "HAREM_EXTRA_AMOD_SOURCE_MISMATCH")
        require(len(extra["files"]) == 2, "HAREM_EXTRA_AMOD_FILES_MISMATCH")
        for steps, row in zip((6, 10), extra["files"], strict=True):
            require(row["path"] == f"models/miaomiao8/modsq16s4_4032_{steps}.bin" and
                    row["size"] == 20 + steps * 1040384, "HAREM_EXTRA_AMOD_FILES_MISMATCH")
            rows[steps] = (extra_directory, row)
    return dict(sorted(rows.items()))


def shared_time_payloads(rows: dict[int, tuple[Path, dict]]) -> list[dict]:
    """仅证明均匀采样共有时间点的完整量化向量一致，不推断未共有时间点的数学语义。"""
    payloads = {}
    for steps, (directory, row) in rows.items():
        path = directory / Path(row["path"]).name
        identity(path, row)
        payloads[steps] = path.read_bytes()
    comparisons = []
    for left in rows:
        for right in rows:
            if left >= right:
                continue
            common = math.gcd(left, right)
            for index in range(common):
                li, ri = index * left // common, index * right // common
                lp = payloads[left][20 + li * 1040384:20 + (li + 1) * 1040384]
                rp = payloads[right][20 + ri * 1040384:20 + (ri + 1) * 1040384]
                require(lp == rp, "HAREM_SHARED_TIME_AMOD_PAYLOAD_MISMATCH")
                comparisons.append({"steps": [left, right], "indices": [li, ri], "bytes": len(lp),
                                    "sha256": hashlib.sha256(lp).hexdigest()})
    return comparisons


def routes(steps: int, step: int, graph: int) -> list[dict]:
    require(type(steps) is int and steps in SUPPORTED_STEPS and type(step) is int and 0 <= step < steps and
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


def audit(directory: Path, extra_directory: Path | None = None) -> dict:
    raw = SOURCE.read_bytes()
    extra_raw = EXTRA_SOURCE.read_bytes() if extra_directory is not None else None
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
    rows = source_rows(directory, extra_directory)
    for steps, (source_directory, row) in rows.items():
        path = source_directory / Path(row["path"]).name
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
    shared = shared_time_payloads(rows)
    require(extra_raw is None or EXTRA_SOURCE.read_bytes() == extra_raw, "HAREM_EXTRA_AMOD_MANIFEST_CHANGED")
    return {"schema_version": 1, "status": "harem_amod_byte_routes_verified", "files": files,
            "graph_sources": graph_sources, "source_sha256": hashlib.sha256(raw).hexdigest(),
            "extra_source_sha256": hashlib.sha256(extra_raw).hexdigest() if extra_raw is not None else None,
            "shared_time_payloads": shared,
            "device_executed": False, "execution_compatible": False,
            "limits": ["AMOD contains prequantized INT16 vectors, not FP16 tensors or floating modulation values.",
                       "Byte route and per-input scale verified; timestep/sigma correspondence and denoiser mathematics remain separate.",
                       "No target DLA restore, NPU execution or image quality acceptance."]}
