"""检查真实边界、时间核降维与极小输入，避免局部分块制造图外偏置。"""
import unittest

import torch
from torch.nn import functional as F

from export_vae_local_probe import VaeLocal, channel_norm, independent, tiled


class VaeLocalBoundaryTest(unittest.TestCase):
    def test_original_norm_epsilon_zero_and_representable_half(self):
        gamma = torch.tensor([.5, 1., 2.])
        for amplitude in (0., 1e-30, 1e-15, 1e-5, 1., 1000.):
            value = torch.tensor([1., -2., 3.]).reshape(1, 3, 1, 1) * amplitude
            expected = F.normalize(value, dim=1, eps=1e-12) * (3 ** .5) * gamma.reshape(1, 3, 1, 1)
            torch.testing.assert_close(channel_norm(value, gamma), expected, rtol=2e-6, atol=1e-30)
        zero = channel_norm(torch.zeros(1, 3, 1, 1).half(), gamma.half())
        self.assertTrue(bool(torch.isfinite(zero).all()))
        self.assertEqual(float(zero.abs().max()), 0.)

    def test_bias_from_image_exterior_does_not_reach_a_second_convolution(self):
        prefix = 'decoder.middle.0'
        weights = {prefix + '.residual.0.gamma': torch.ones(3, 1, 1, 1),
                   prefix + '.residual.3.gamma': torch.ones(3, 1, 1, 1)}
        for number in (2, 6):
            weights[f'{prefix}.residual.{number}.weight'] = torch.full((3, 3, 3, 3, 3), .1)
            weights[f'{prefix}.residual.{number}.bias'] = torch.full((3,), .5)
        value = torch.zeros(1, 3, 1, 1)
        module = VaeLocal(weights, 'residual', prefix)
        expected = independent(weights, value.unsqueeze(2), 'residual', prefix)[:, :, 0]
        actual = tiled(module, value, core=4, halo=2, scale=1, invalid_value=777.)
        torch.testing.assert_close(actual, expected)
        # 简单把图外输入补零会让第一层bias进入第二层，得到另一个结果。
        padded = torch.zeros(1, 3, 5, 5)
        incorrect = independent(weights, padded.unsqueeze(2), 'residual', prefix)[:, :, 0, 2:3, 2:3]
        self.assertGreater(float((incorrect - expected).abs().max()), .1)

    def test_only_last_temporal_plane_contributes_to_first_frame(self):
        weights = {'conv2.weight': torch.ones(2, 2, 1, 1, 1), 'conv2.bias': torch.ones(2),
                   'decoder.conv1.weight': torch.full((3, 2, 3, 3, 3), 10000.),
                   'decoder.conv1.bias': torch.arange(3).float()}
        weights['decoder.conv1.weight'][:, :, -1] = .01
        value = torch.arange(14).reshape(1, 2, 1, 7).float()
        expected = independent(weights, value.unsqueeze(2), 'stem', '')[:, :, 0]
        actual = tiled(VaeLocal(weights, 'stem', ''), value, core=4, halo=1, scale=1)
        torch.testing.assert_close(actual, expected)


if __name__ == '__main__':
    unittest.main()
