"""独立核对Harem VAE首层未折叠latent仿射变换；只读，不执行NPU。"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import struct

from anima_toolchain import ContractError, HERE, read_safetensors, sha256, verify_file
from harem_containers import read_npug


VAE_SOURCE = {"repository": "ledi123456789/anima-npu-dimensity9400",
              "revision": "aa47d9c9913625a5f7707243a51d2071e0d3ba9a",
              "path": "models/miaomiao8/vaedec_112x144.npug", "size": 25503636,
              "sha256": "e2c43304ed37bd9e65080bf6f001357cd4e4d2b7ca15345a65103b1f03006a3c"}


def compare_quantized(weights: tuple[int, ...], bias: tuple[int, ...], scales: tuple[float, ...],
                      input_scale: float, original: tuple[float, ...], original_bias: tuple[float, ...]) -> dict:
    if (len(weights) != 256 or len(bias) != 16 or len(scales) != 16 or len(original) != 256 or
            len(original_bias) != 16 or not math.isfinite(input_scale) or input_scale <= 0 or
            any(type(value) is not int or not -128 <= value <= 127 for value in weights) or
            any(type(value) is not int or not -(2 ** 31) <= value < 2 ** 31 for value in bias) or
            any(not math.isfinite(value) or value <= 0 for value in scales) or
            any(not math.isfinite(value) for value in (*original, *original_bias))):
        raise ContractError("Harem VAE first convolution boundary mismatch")
    weight_error = max(abs(weights[i] - original[i] / scales[i // 16]) for i in range(256))
    bias_error = max(abs(bias[i] - original_bias[i] / (input_scale * scales[i])) for i in range(16))
    # 原始BF16展开值与INT8/INT32反量化比较，容差以各自量化步长表示，不能用百分比吞掉仿射变换。
    if weight_error > 0.5001 or bias_error > 0.5001:
        raise ContractError("Harem VAE first convolution differs from untransformed canonical weights")
    return {"maximum_weight_error_lsb": weight_error, "maximum_bias_error_lsb": bias_error,
            "canonical_first_convolution_verified": True, "latent_affine_folded_into_first_convolution": False}


def audit(path: Path, canonical: Path) -> dict:
    sources = ("harem_vae_contract.py", "harem_containers.py", "anima_toolchain.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in sources}
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    verify_file(canonical, lock["models"]["vae"])
    if path.stat().st_size != VAE_SOURCE["size"] or sha256(path) != VAE_SOURCE["sha256"]:
        raise ContractError("Harem raw VAE full identity mismatch")
    graph, header = read_npug(path), read_safetensors(canonical)
    op = graph.operations[0]
    if (len(graph.inputs) != 1 or op.code != 3 or op.inputs != tuple(range(7)) or op.inputs[0] != graph.inputs[0] or
            op.outputs != (7,) or graph.operands[0].shape != (1, 112, 144, 16) or
            graph.operands[1].shape != (16, 1, 1, 16) or graph.operands[1].storage != 0 or
            graph.operands[1].quantization != 2 or graph.operands[1].channel_axis != 0 or
            graph.operands[2].shape != (16,) or graph.operands[2].storage != 2):
        raise ContractError("Harem VAE first operation is not canonical direct-input convolution")

    def raw(index, fmt):
        operand = graph.operands[index]
        if operand.kind != 1:
            raise ContractError("Harem VAE constant expected")
        with path.open("rb") as stream:
            stream.seek(graph.payload_offset + operand.offset)
            data = stream.read(operand.size)
        if len(data) != operand.size or operand.size % struct.calcsize(fmt):
            raise ContractError("Harem VAE constant truncated")
        return struct.unpack("<" + fmt * (len(data) // struct.calcsize(fmt)), data)

    if any(graph.operands[i].storage != 2 or graph.operands[i].shape != () for i in range(3, 7)) or tuple(
            raw(i, "i")[0] for i in range(3, 7)) != (1, 1, 1, 0):
        raise ContractError("Harem VAE convolution padding/stride/activation mismatch")

    def bf16(name, shape):
        row = header["tensors"][name]
        if row["dtype"] != "BF16" or row["shape"] != shape:
            raise ContractError("canonical VAE first convolution storage mismatch")
        count = math.prod(shape)
        with canonical.open("rb") as stream:
            stream.seek(row["file_offset"])
            data = stream.read(count * 2)
        if len(data) != count * 2:
            raise ContractError("canonical VAE weights truncated")
        return tuple(struct.unpack("<f", struct.pack("<I", value << 16))[0]
                     for value in struct.unpack("<" + "H" * count, data))

    result = compare_quantized(raw(1, "b"), raw(2, "i"), graph.operands[1].channel_scales,
                               graph.operands[0].scale, bf16("conv2.weight", [16, 16, 1, 1, 1]), bf16("conv2.bias", [16]))
    if (sha256(path) != VAE_SOURCE["sha256"] or sha256(canonical) != lock["models"]["vae"]["sha256"] or
            hashes != {name: sha256(HERE / name) for name in sources}):
        raise ContractError("Harem VAE contract input/source changed")
    return {"schema_version": 1, "status": "harem_vae_first_convolution_verified", "raw_source": VAE_SOURCE,
            "canonical_source": lock["models"]["vae"], "source_sha256": hashes, **result, "device_executed": False,
            "limits": ["Only the first convolution and absence of preceding operations are verified.",
                       "Caller must supply canonical VAE-domain latent; do not apply latent normalization twice.",
                       "Not full decoder numerical agreement, Android binding or NPU execution acceptance."]}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--raw-vae", type=Path, required=True)
    parser.add_argument("--canonical-vae", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    if args.report.exists():
        raise ContractError("requires new report path")
    result = audit(args.raw_vae, args.canonical_vae)
    args.report.write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({key: result[key] for key in ("status", "maximum_weight_error_lsb", "maximum_bias_error_lsb")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
