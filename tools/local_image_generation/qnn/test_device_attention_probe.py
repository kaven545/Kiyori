"""结果文件只证明输出合同；这些夹具不执行手机，不产生现场验收报告。"""
from pathlib import Path
import tempfile
import unittest

import numpy as np

from device_attention_probe import verify_tensors


class OutputContractTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.folder = self.root / 'dit-tail' / 'Result_0'; self.folder.mkdir(parents=True)
        self.path = self.folder / 'out_attention.raw'
        self.cases = [{'case': 'dit-tail', 'expected': {
            'out_attention': {'shape': [1, 1, 2, 4], 'value': .125, 'atol': .005}}}]

    def test_exact_output_and_numerical_rejections(self):
        for value, passes in ((.125, True), (1., False), (float('nan'), False), (float('inf'), False)):
            with self.subTest(value=value):
                np.full(8, value, dtype='<f4').tofile(self.path)
                if passes:
                    self.assertEqual(verify_tensors(self.root, self.cases)[0]['max_abs_error'], 0.)
                else:
                    with self.assertRaises(ValueError):
                        verify_tensors(self.root, self.cases)

    def test_missing_truncated_and_duplicate_outputs_rejected(self):
        with self.assertRaises(ValueError):
            verify_tensors(self.root, self.cases)
        np.full(7, .125, dtype='<f4').tofile(self.path)
        with self.assertRaises(ValueError):
            verify_tensors(self.root, self.cases)
        np.full(8, .125, dtype='<f4').tofile(self.path)
        np.full(8, .125, dtype='<f4').tofile(self.path.parent.parent / self.path.name)
        with self.assertRaises(ValueError):
            verify_tensors(self.root, self.cases)


if __name__ == '__main__':
    unittest.main()
