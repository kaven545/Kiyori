from __future__ import annotations

from pathlib import Path
import struct
import tempfile
import unittest

import torch

from anima_toolchain import ContractError, sha256
from dit_reference import OUTER_NAMES
from export_calibrated_dit import shape_inputs, write_outer_weights


class ExportCalibratedDitTest(unittest.TestCase):
    def test_outer_raw_layout_matches_manifest_offsets_and_values(self) -> None:
        weights = {name: torch.arange(index + 1, dtype=torch.float32).reshape(1, -1)
                   for index, name in enumerate(OUTER_NAMES)}
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "outer.bin"
            result = write_outer_weights(weights, path)
            raw = path.read_bytes()
            self.assertEqual(result["sha256"], sha256(path))
            self.assertEqual(result["size"], len(raw))
            previous = 0
            for row in result["tensors"]:
                self.assertEqual(row["offset"] % 8, 0)
                self.assertGreaterEqual(row["offset"], previous)
                count = weights[row["name"]].numel()
                self.assertEqual(row["bytes"], count * 4)
                actual = struct.unpack_from("<" + "f" * count, raw, row["offset"])
                self.assertEqual(list(actual), weights[row["name"]].flatten().tolist())
                previous = row["offset"] + row["bytes"]
            self.assertEqual(previous, len(raw))
            with self.assertRaises(FileExistsError):
                write_outer_weights(weights, path)

    def test_invalid_outer_input_fails_before_creating_file(self) -> None:
        weights = {name: torch.ones(1) for name in OUTER_NAMES}
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "outer.bin"
            for bad in ({}, dict(weights, extra=torch.ones(1)),
                        dict(weights, **{OUTER_NAMES[0]: torch.tensor([float("nan")])}),
                        dict(weights, **{OUTER_NAMES[0]: torch.ones(1, dtype=torch.float16)})):
                with self.assertRaises(ContractError):
                    write_outer_weights(bad, path)
                self.assertFalse(path.exists())

    def test_static_export_boundaries_support_portrait_and_landscape(self) -> None:
        for height, width in ((64, 64), (32, 64), (64, 32)):
            inputs = shape_inputs([1, 16, height, width])
            self.assertEqual(inputs[0].shape, (1, height * width // 4, 2048))
            self.assertEqual(inputs[2].shape, (1, 512, 1024))
            self.assertEqual(inputs[3].shape, (1, 1, 6144))
            self.assertEqual(inputs[4].shape, (1, height * width // 4, 1, 64))
        for invalid in ([1, 16, 63, 64], [1, 17, 64, 64], [2, 16, 64, 64], [1, 16, 128, 64]):
            with self.assertRaises(ContractError):
                shape_inputs(invalid)


if __name__ == "__main__":
    unittest.main()
