"""证明 query 分批没有丢掉远处 key；这些是宿主数学边界，不是 NPU/画质验收。"""
import unittest

import torch
from export_global_block import global_attention


class GlobalAttentionTest(unittest.TestCase):
    def test_half_precision_scales_before_qk_product_overflows(self):
        q = torch.full((1, 1, 3, 128), 30., dtype=torch.float16)
        k = q.clone()
        v = torch.arange(384, dtype=torch.float16).reshape(1, 1, 3, 128) / 384
        self.assertTrue(torch.isinf(q @ k.transpose(-1, -2)).any())
        actual = global_attention(q, k, v, 2)
        expected = torch.nn.functional.scaled_dot_product_attention(q.float(), k.float(), v.float())
        self.assertTrue(torch.isfinite(actual).all())
        torch.testing.assert_close(actual.float(), expected, atol=.001, rtol=.002)

    def test_chunked_queries_match_independent_full_attention_including_tail(self):
        generator = torch.Generator().manual_seed(7)
        q = torch.randn((1, 3, 17, 8), generator=generator)
        k = torch.randn((1, 3, 17, 8), generator=generator)
        v = torch.randn((1, 3, 17, 8), generator=generator)
        expected = torch.nn.functional.scaled_dot_product_attention(q, k, v)
        for chunk in (1, 4, 16, 32):
            torch.testing.assert_close(global_attention(q, k, v, chunk), expected, atol=1e-6, rtol=1e-5)

    def test_far_edge_value_changes_the_first_query(self):
        q = torch.ones((1, 1, 9, 4))
        k = torch.ones_like(q)
        v = torch.zeros_like(q)
        before = global_attention(q, k, v, 2)
        v[:, :, -1] = 9
        after = global_attention(q, k, v, 2)
        torch.testing.assert_close(before, torch.zeros_like(before))
        # 局部窗口实现无法满足：第一块必须看见最后一个 key 对应的 value。
        torch.testing.assert_close(after[:, :, 0], torch.ones_like(after[:, :, 0]))


if __name__ == "__main__":
    unittest.main()
