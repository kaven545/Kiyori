"""原始设备夹具的布局、精度与拒绝边界；不编译或运行 NPU。"""
from pathlib import Path
import struct
import tempfile
import unittest

import torch

from anima_toolchain import ContractError, sha256
from export_graph_fixtures import write_fp32


class ExportGraphFixturesTest(unittest.TestCase):
    def test_noncontiguous_storage_is_written_as_exact_row_major_fp32(self):
        value = torch.tensor([[1., 2.], [3., 4.]]).T
        self.assertFalse(value.is_contiguous())
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'input.bin'
            row = write_fp32(path, value, [2, 2])
            self.assertEqual(path.read_bytes(), struct.pack('<4f', 1, 3, 2, 4))
            self.assertEqual(row, {'file': 'input.bin', 'size': 16, 'sha256': sha256(path),
                                   'shape': [2, 2], 'dtype': 'FP32', 'byte_order': 'little'})

    def test_wrong_dtype_shape_empty_or_nonfinite_is_rejected_before_writing(self):
        with tempfile.TemporaryDirectory() as directory:
            for value, shape in ((torch.zeros(2, dtype=torch.float64), [2]), (torch.zeros(2), [1, 2]),
                                 (torch.zeros(0), [0]), (torch.tensor([float('nan')]), [1]),
                                 (torch.tensor([float('inf')]), [1])):
                path = Path(directory) / 'invalid.bin'
                with self.subTest(shape=shape, dtype=value.dtype), self.assertRaises(ContractError):
                    write_fp32(path, value, shape)
                self.assertFalse(path.exists())

    def test_existing_fixture_is_not_overwritten(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'input.bin'
            path.write_bytes(b'existing')
            with self.assertRaises(FileExistsError):
                write_fp32(path, torch.zeros(2), [2])
            self.assertEqual(path.read_bytes(), b'existing')


if __name__ == '__main__':
    unittest.main()
