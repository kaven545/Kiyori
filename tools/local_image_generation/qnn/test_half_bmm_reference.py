"""显式宿主累加必须保留half舍入，不能用FP32输出掩盖溢出。"""
import unittest
import torch
from export_global_block import global_attention
from half_bmm_reference import HalfBmmWithFp32Accumulator


class HalfBmmReferenceTest(unittest.TestCase):
    def test_half_output_overflow_and_qk_prescaling_remain_observable(self):
        for inference in (False, True):
            with self.subTest(inference_mode=inference), torch.inference_mode(inference):
                query = torch.full((1, 1, 3, 128), 30., dtype=torch.float16)
                key = torch.full((1, 1, 5, 128), 30., dtype=torch.float16)
                value = torch.arange(10, dtype=torch.float16).reshape(1, 1, 5, 2)
                with HalfBmmWithFp32Accumulator() as mode:
                    unscaled = query @ key.transpose(-1, -2)
                    self.assertEqual(unscaled.dtype, torch.float16)
                    self.assertTrue(torch.isinf(unscaled).all())
                    actual = global_attention(query, key, value, 2)
                self.assertGreater(mode.calls, 1)
                self.assertEqual(actual.dtype, torch.float16)
                self.assertTrue(torch.isfinite(actual).all())
                torch.testing.assert_close(actual.float(), value.float().mean(2, keepdim=True).expand(1, 1, 3, 2))


if __name__ == "__main__":
    unittest.main()
