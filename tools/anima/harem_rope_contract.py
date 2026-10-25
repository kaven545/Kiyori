"""验证公开 Harem 1MP 的量化 RoPE 物理布局，不代表 NPU 执行通过。"""
from __future__ import annotations

from array import array
import hashlib
import math
from pathlib import Path
import sys

from harem_containers import require


def validate_rope(raw: bytes, height: int, width: int, cosine_scale: float, sine_scale: float) -> dict:
    require(type(height) is int and type(width) is int and 1 <= height <= 128 and 1 <= width <= 128
            and height * width <= 4032, "HAREM_ROPE_GRID_INVALID")
    scales = (cosine_scale, sine_scale)
    require(all(isinstance(value, (int, float)) and not isinstance(value, bool)
                and math.isfinite(value) and 1 / 32767 <= value <= 1 for value in scales),
            "HAREM_ROPE_SCALE_INVALID")
    tokens = height * width
    require(len(raw) == tokens * 128 * 2 * 2, "HAREM_ROPE_SIZE_MISMATCH")
    values = array("h")
    values.frombytes(raw)
    if sys.byteorder != "little":
        values.byteswap()
    require(values.itemsize == 2, "HAREM_ROPE_HOST_STORAGE_INVALID")
    # Cosmos 的 T/H/W 频率数为 22/21/21。每个 token 的 64 频率复制为两个半区；
    # 文件先放整个 cos 平面，再放整个 sin 平面，并非交错 cos/sin 或相邻元素复制。
    base = 10000 * 4 ** (42 / 40)
    frequencies = [1 / base ** (index / 21) for index in range(21)]
    maximum_error = [0, 0]
    for plane, (function, scale) in enumerate(zip((math.cos, math.sin), scales)):
        for row in range(height):
            for column in range(width):
                start = (plane * tokens + row * width + column) * 128
                first = values[start:start + 64]
                require(first == values[start + 64:start + 128], "HAREM_ROPE_HALF_MISMATCH")
                angles = [0.0] * 22 + [row * item for item in frequencies] + [column * item for item in frequencies]
                for actual, angle in zip(first, angles):
                    expected = round(function(angle) / scale)
                    error = abs(actual - expected)
                    # 公开表由 FP32 生成；本合同使用独立的双精度三角函数，允许量化阈值处相差 1 LSB。
                    # 真实文件仍必须额外通过冻结 SHA-256；此容差不是接受任意外部表的身份校验。
                    require(error <= 1, "HAREM_ROPE_NUMERIC_MISMATCH")
                    maximum_error[plane] = max(maximum_error[plane], error)
    return {"grid": [height, width], "storage": "little_endian_int16", "planes": ["cosine", "sine"],
            "frequency_counts": [22, 21, 21], "duplicate_halves": True,
            "maximum_integer_error": maximum_error, "device_executed": False}


def audit_rope(directory: Path, source: dict, graphs: list) -> dict:
    require(len(graphs) == 4, "HAREM_ROPE_FOUR_GRAPHS_REQUIRED")
    scales = tuple(graphs[0].operands[index].scale for index in graphs[0].inputs[-2:])
    require(all(tuple(graph.operands[index].scale for index in graph.inputs[-2:]) == scales
                for graph in graphs), "HAREM_ROPE_GRAPH_SCALE_MISMATCH")
    files = {Path(item["path"]).name: item for item in source["files"]}
    reports = []
    for canvas in source["canvases"]:
        name = canvas["rope"]
        require(name in files, "HAREM_ROPE_SOURCE_MISSING")
        identity = files[name]
        path = directory / name
        require(path.stat().st_size == identity["size"] and identity["size"] == 2064384,
                "HAREM_ROPE_IDENTITY_MISMATCH")
        with path.open("rb") as stream:
            raw = stream.read(identity["size"] + 1)
        require(len(raw) == identity["size"] and hashlib.sha256(raw).hexdigest() == identity["sha256"],
                "HAREM_ROPE_IDENTITY_MISMATCH")
        report = validate_rope(raw, canvas["latent_height"] // 2, canvas["latent_width"] // 2, *scales)
        reports.append(dict(report, file=name, sha256=identity["sha256"]))
    require(len(reports) == 5, "HAREM_ROPE_FIVE_CANVASES_REQUIRED")
    return {"verified_tables": reports, "scales": scales}
