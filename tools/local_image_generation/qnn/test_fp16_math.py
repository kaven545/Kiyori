"""独立FP32公式核对缩放单位、全零与大幅值FP16输入，不宣称HTP执行。"""
import unittest
import torch
from torch.nn import functional as F
from fp16_math import RESIDUAL_SCALE, stable_layer_norm, stable_rms_norm


class StableNormTest(unittest.TestCase):
    def test_rms_large_half_values_and_zero_rows_match_float_reference(self):
        value = torch.tensor([[0., 0., 0., 0.], [400., -300., 250., -200.]], dtype=torch.float16)
        weight = torch.tensor([.3, 1., 2., .1], dtype=torch.float16)
        self.assertTrue(torch.isinf(value.square()).any())
        actual = stable_rms_norm(value, weight)
        expected = F.rms_norm(value.float(), (4,), weight.float(), eps=1e-6)
        self.assertTrue(torch.isfinite(actual).all())
        torch.testing.assert_close(actual.float(), expected, atol=.002, rtol=.003)

    def test_scaled_residual_norm_preserves_epsilon_and_large_stream(self):
        value = torch.tensor([[90000., -180000., 70000., 250000.],
                              [150000., 150000., 150000., 150000.],
                              [0., 0., 0., 0.], [.0001, -.0001, .0002, -.0002]])
        self.assertTrue(torch.isinf(value.half()).any())
        expected = F.layer_norm(value, (4,), eps=1e-6)
        torch.testing.assert_close(stable_layer_norm(value / RESIDUAL_SCALE), expected, atol=1e-6, rtol=1e-5)
        actual = stable_layer_norm((value / RESIDUAL_SCALE).half()).float()
        self.assertTrue(torch.isfinite(actual).all())
        torch.testing.assert_close(actual, expected, atol=.006, rtol=.006)

    def test_rms_fp32_equivalence_including_small_values(self):
        generator = torch.Generator().manual_seed(82)
        for scale in (.00001, 1., 10000.):
            value = torch.randn((2, 7, 128), generator=generator) * scale
            weight = torch.randn((128,), generator=generator)
            torch.testing.assert_close(stable_rms_norm(value, weight),
                F.rms_norm(value, (128,), weight, eps=1e-6), atol=2e-6, rtol=1e-5)


if __name__ == "__main__":
    unittest.main()
