"""覆盖容量规划及无效key、尾query、横竖坐标等实际失败边界。"""
import math
import unittest

import torch
from flexible_canvas import Canvas, plan
from flexible_attention import AttentionPartialTile, AttentionTile, streamed_attention, tiled_attention, validate_inputs
from flexible_block import patchify_canvas, unpatchify_canvas


class CanvasTest(unittest.TestCase):
    def test_all_aligned_dimensions_fit(self):
        for width in range(8, 2049, 8):
            for height in range(8, 2049, 8):
                canvas = Canvas(width, height)
                self.assertLessEqual(canvas.tokens, canvas.key_capacity)
                self.assertLessEqual(canvas.key_capacity, 16384)

    def test_invalid_dimensions(self):
        for value in (0, 7, 9, 2056, 1024., True):
            with self.assertRaises(ValueError):
                Canvas(value, 1024)

    def test_vae_and_dit_have_different_global_attention_sizes(self):
        result = plan(Canvas(2048, 2048))
        self.assertEqual(result['tokens'], 16384)
        self.assertEqual(result['tensor_payload_bytes']['full_dit_scores_fp16'], 8 * 1024**3)
        self.assertEqual(result['tensor_payload_bytes']['full_vae_scores_fp16'], 8 * 1024**3)
        self.assertEqual(result['tensor_payload_bytes']['one_score_tile_fp16'], 64 * 1024**2)

    def test_rpc_is_not_omitted_from_candidate_schedule(self):
        result = plan(Canvas(2048, 2048), rpc_microseconds=1000)
        self.assertEqual(result['candidate_dit_graph_calls'], 43008)
        self.assertEqual(result['rpc_only_seconds'], 43.008)
        self.assertIsNone(plan(Canvas(512, 2048))['rpc_only_seconds'])
        with self.assertRaises(ValueError):
            plan(Canvas(1024, 1024), rpc_microseconds=math.nan)


class AttentionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        torch.set_num_threads(2)

    def test_actual_queries_tail_and_padding_match_independent_reference(self):
        generator = torch.Generator().manual_seed(735)
        for n in (1, 7, 31, 32, 33):
            q, k, v = [torch.randn(1, 2, n, 16, generator=generator, dtype=torch.float64) for _ in range(3)]
            expected = torch.nn.functional.scaled_dot_product_attention(q, k, v)
            actual = tiled_attention(q, k, v, query_tile=8, key_capacity=64)
            torch.testing.assert_close(actual, expected, atol=1e-12, rtol=1e-12)

    def test_adversarial_padding_is_excluded(self):
        query = torch.ones(1, 1, 2, 4)
        key = torch.tensor([[[[0., 0., 0., 0.], [1000., 1000., 1000., 1000.]]]])
        value = torch.tensor([[[[2., 3., 4., 5.], [1000., 1000., 1000., 1000.]]]])
        mask = torch.tensor([True, False]).reshape(1, 1, 1, 2)
        actual = AttentionTile()(query, key, value, mask)
        torch.testing.assert_close(actual, value[:, :, :1].expand_as(actual), atol=0, rtol=0)

    def test_streaming_key_tail_and_shifted_logit_maxima(self):
        generator = torch.Generator().manual_seed(736)
        q, k, v = [torch.randn(1, 2, 37, 16, generator=generator, dtype=torch.float64) for _ in range(3)]
        # 让最后key块的logit范围明显改变，覆盖在线最大值更新和尾块。
        k[:, :, -3:] *= 20
        expected = torch.nn.functional.scaled_dot_product_attention(q, k, v)
        actual = streamed_attention(q, k, v, query_tile=11, key_tile=7)
        torch.testing.assert_close(actual, expected, atol=1e-12, rtol=1e-12)

    def test_partial_normalizer_matches_independent_global_merge_statistics(self):
        generator = torch.Generator().manual_seed(743)
        q = torch.randn(1, 2, 7, 16, generator=generator, dtype=torch.float64)
        k, v = [torch.randn(1, 2, 31, 16, generator=generator, dtype=torch.float64) for _ in range(2)]
        for count in (1, 30, 31):
            mask = (torch.arange(31) < count).reshape(1, 1, 1, 31)
            maximum, total, mean = AttentionPartialTile()(q, k, v, mask)
            scores = (q @ k[:, :, :count].transpose(-1, -2)) / 4
            reference_max = scores.amax(-1, keepdim=True)
            reference_total = (scores - reference_max).exp().sum(-1, keepdim=True)
            reference_mean = torch.nn.functional.scaled_dot_product_attention(q, k[:, :, :count], v[:, :, :count])
            torch.testing.assert_close(maximum, reference_max, atol=1e-12, rtol=1e-12)
            torch.testing.assert_close(total, reference_total, atol=1e-12, rtol=1e-12)
            torch.testing.assert_close(mean, reference_mean, atol=1e-12, rtol=1e-12)

    def test_empty_mask_and_nonfinite_inputs_rejected_before_graph(self):
        q = torch.ones(1, 1, 2, 4)
        with self.assertRaises(ValueError):
            validate_inputs(q, q, q, torch.zeros(1, 1, 1, 2, dtype=torch.bool))
        bad = q.clone(); bad[0, 0, 0, 0] = float('nan')
        with self.assertRaises(ValueError):
            validate_inputs(bad, q, q, torch.ones(1, 1, 1, 2, dtype=torch.bool))

    def test_one_pixel_latent_axes_and_circular_patch_padding(self):
        for width, height in ((8, 8), (8, 512), (512, 8), (136, 128), (128, 136)):
            canvas = Canvas(width, height)
            latent = torch.arange(16 * (height // 8) * (width // 8), dtype=torch.float32).reshape(
                1, 16, height // 8, width // 8)
            patches = patchify_canvas(latent, canvas)
            self.assertEqual(patches.shape, (1, canvas.tokens, 68))
            # 输入patch是channel-major，输出patch是2x2-major；独立转换来验证索引。
            output_tokens = patches.reshape(1, canvas.tokens, 17, 2, 2)[:, :, :16].permute(
                0, 1, 3, 4, 2).reshape(1, canvas.tokens, 64)
            torch.testing.assert_close(unpatchify_canvas(output_tokens, canvas), latent, atol=0, rtol=0)


if __name__ == '__main__':
    unittest.main()
