from __future__ import annotations

import copy
from pathlib import Path
import tempfile
import struct
import unittest

from anima_toolchain import ContractError, sha256
from verify_calibrated_dit import check_artifact, check_branch_quantization, check_native, check_raw_layout, read_json


class VerifyCalibratedDitTest(unittest.TestCase):
    def test_artifact_requires_exact_name_size_and_hash(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / "asset.bin"
            path.write_bytes(b"reference")
            row = {"file": path.name, "size": path.stat().st_size, "sha256": sha256(path)}
            self.assertEqual(check_artifact(root, root, row, "asset.bin", 100), path)
            for key, value in (("file", "../asset.bin"), ("size", 0), ("size", True), ("sha256", "a" * 64)):
                with self.assertRaises(ContractError):
                    check_artifact(root, root, dict(row, **{key: value}), "asset.bin", 100)
            path.write_bytes(b"Reference")
            with self.assertRaises(ContractError):
                check_artifact(root, root, row, "asset.bin", 100)

    def test_raw_weight_layout_checks_alignment_coverage_and_extents(self) -> None:
        expected = {"a": [3], "b": [2]}
        row = {"size": 24, "tensors": [
            {"name": "a", "dtype": "FP32", "shape": [3], "offset": 0, "bytes": 12},
            {"name": "b", "dtype": "FP32", "shape": [2], "offset": 16, "bytes": 8}]}
        check_raw_layout(row, expected)
        for key, value in (("offset", 12), ("bytes", 9), ("dtype", "FP16"), ("name", "a"), ("shape", [3])):
            bad = copy.deepcopy(row)
            bad["tensors"][1][key] = value
            with self.assertRaises(ContractError):
                check_raw_layout(bad, expected)
        for bad in (dict(row, size=25), dict(row, tensors=row["tensors"][:1])):
            with self.assertRaises(ContractError):
                check_raw_layout(bad, expected)

    def test_native_report_cannot_claim_wrong_version_count_precision_or_success(self) -> None:
        native = {"status": "compiled", "all_operations_supported": True, "operation_count": 11,
                  "fp16_relaxation": True, "neuron_version": "8.2.30", "dla_bytes": 123}
        check_native(native, 11, True, 123)
        for key, value in (("status", "queried"), ("all_operations_supported", False),
                           ("operation_count", 10), ("fp16_relaxation", False),
                           ("neuron_version", "9.2.30"), ("dla_bytes", 124)):
            with self.assertRaises(ContractError):
                check_native(dict(native, **{key: value}), 11, True, 123)

    def test_json_reader_rejects_nonobjects_and_oversized_files(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "record.json"
            path.write_text('{"valid":true}', encoding="utf-8")
            self.assertEqual(read_json(path), {"valid": True})
            with self.assertRaises(ContractError):
                read_json(path, maximum=2)
            path.write_text("[]", encoding="utf-8")
            with self.assertRaises(ContractError):
                read_json(path)

    def test_fc_scales_bind_to_frozen_ranges_and_weight_bias_scales(self) -> None:
        f32 = lambda value: struct.unpack("<f", struct.pack("<f", value))[0]
        input_scale, output_scale = f32(2 * 1.1 / 32767), f32(3 * 1.1 / 32767)
        weight_scales = [f32(.1), f32(.2)]
        graph = {"operands": [
            {"type": 3, "shape": [4, 3]}, {"type": 3, "shape": [4, 2]},
            {"type": 11, "shape": [2, 3], "channel_dimension": 0, "channel_scales": weight_scales},
            {"type": 9014, "shape": [2], "channel_dimension": 0,
             "channel_scales": [f32(s * input_scale) for s in weight_scales]},
            {"type": 1, "shape": []}, {"type": 7, "shape": [4, 3], "scale": input_scale},
            {"type": 7, "shape": [4, 2], "scale": output_scale}], "operations": [
                {"name": "fc.quantize", "code": 72, "inputs": [0], "outputs": [5]},
                {"name": "fc", "code": 9, "inputs": [5, 2, 3, 4], "outputs": [6]},
                {"name": "fc.dequantize", "code": 6, "inputs": [6], "outputs": [1]}]}
        rows = [{"name": "fc", "input_scale": input_scale, "output_scale": output_scale}]
        check_branch_quantization(graph, {"0": 2., "1": 3.}, rows, 1.1)
        for operand, field, value in ((5, "scale", input_scale * 2), (2, "type", 3),
                                       (3, "channel_scales", [1., 1.])):
            bad = copy.deepcopy(graph)
            bad["operands"][operand][field] = value
            with self.assertRaises(ContractError):
                check_branch_quantization(bad, {"0": 2., "1": 3.}, rows, 1.1)
        for ranges in ({"0": 2.}, {"0": 4., "1": 3.}):
            with self.assertRaises(ContractError):
                check_branch_quantization(graph, ranges, rows, 1.1)


if __name__ == "__main__":
    unittest.main()
