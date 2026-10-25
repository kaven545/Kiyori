"""量化单位误差必须能拒绝错误的折叠仿射权重，不能仅比较相对误差。"""

import math
import unittest

from anima_toolchain import ContractError
from harem_vae_contract import compare_quantized


class HaremVaeContractTest(unittest.TestCase):
    def setUp(self):
        self.weights = tuple(i % 63 - 31 for i in range(256))
        self.bias = tuple(i - 8 for i in range(16))
        self.scales = tuple((i + 1) * 0.001 for i in range(16))
        self.original = tuple((value + 0.49) * self.scales[i // 16] for i, value in enumerate(self.weights))
        self.original_bias = tuple((value - 0.49) * 0.125 * self.scales[i] for i, value in enumerate(self.bias))

    def compare(self, **overrides):
        args = dict(weights=self.weights, bias=self.bias, scales=self.scales, input_scale=0.125,
                    original=self.original, original_bias=self.original_bias)
        args.update(overrides)
        return compare_quantized(**args)

    def test_per_channel_half_lsb(self):
        result = self.compare()
        self.assertLess(result["maximum_weight_error_lsb"], 0.5)
        self.assertLess(result["maximum_bias_error_lsb"], 0.5)
        self.assertFalse(result["latent_affine_folded_into_first_convolution"])

    def test_folded_scale_and_shift_rejected(self):
        for changes in ({"original": tuple(v * 2.0 for v in self.original)},
                        {"original_bias": tuple(v + 0.01 for v in self.original_bias)}):
            with self.subTest(changes=changes.keys()), self.assertRaisesRegex(ContractError, "untransformed"):
                self.compare(**changes)

    def test_nonfinite_invalid_scale_and_truncation(self):
        for changes in ({"input_scale": math.nan}, {"scales": (0.0,) * 16}, {"weights": self.weights[:-1]},
                        {"bias": ()}, {"weights": (math.nan,) * 256}, {"weights": (128,) * 256},
                        {"bias": (2 ** 31,) * 16}, {"original": (math.inf,) * 256}, {"original_bias": (math.nan,) * 16}):
            with self.subTest(changes=changes.keys()), self.assertRaisesRegex(ContractError, "boundary"):
                self.compare(**changes)


if __name__ == "__main__":
    unittest.main()
