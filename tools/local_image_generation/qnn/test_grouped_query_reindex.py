"""以独立全局SDPA检查空间query/head重排、有效cache前缀和最后key。"""
import unittest

import numpy as np
from onnx.reference import ReferenceEvaluator
import torch

from export_grouped_query_probe import GroupQueryAttention, inputs_for, model


class GroupedQueryReindexTest(unittest.TestCase):
    def test_every_spatial_query_sees_global_keys_with_independent_head_groups(self):
        torch.set_num_threads(2)
        generator = np.random.default_rng(756)
        evaluator = ReferenceEvaluator(model(17, 7, heads=3, dimension=8), new_ops=[GroupQueryAttention])
        query = generator.normal(size=(1, 3, 7, 8)).astype('f4')
        for count in (1, 2, 16, 17):
            key, value = [generator.normal(size=(1, 3, 17, 8)).astype('f4') for _ in range(2)]
            key[:, :, count:] = 1000.; value[:, :, count:] = -1000.
            # 最后有效key的独特值可发现漏算、重复或把current放错到缓存容量末尾。
            value[:, :, count - 1] += 10.
            actual = evaluator.run(None, inputs_for(query, key, value, count))[0].reshape(query.shape)
            expected = torch.nn.functional.scaled_dot_product_attention(torch.from_numpy(query),
                torch.from_numpy(key[:, :, :count]), torch.from_numpy(value[:, :, :count])).numpy()
            np.testing.assert_allclose(actual, expected, rtol=2e-5, atol=2e-5)

    def test_invalid_cache_prefix_is_rejected_before_export_or_device_execution(self):
        query, key = np.zeros((1, 2, 3, 8)), np.zeros((1, 2, 8, 8))
        for count in (0, 9):
            with self.assertRaises(ValueError):
                inputs_for(query, key, key, count)


if __name__ == '__main__':
    unittest.main()
