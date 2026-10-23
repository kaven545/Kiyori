from __future__ import annotations

import unittest

import torch
from torch.nn import functional as F

from block_reference import AnimaBlockReference, attention_math, fixture_inputs, rotate_split_half


class BlockReferenceTest(unittest.TestCase):
    def test_explicit_attention_matches_independent_pytorch_sdpa(self) -> None:
        generator = torch.Generator().manual_seed(42)
        query = torch.randn(2, 4, 7, 8, generator=generator)
        key = torch.randn(2, 4, 11, 8, generator=generator)
        value = torch.randn(2, 4, 11, 8, generator=generator)
        torch.testing.assert_close(attention_math(query, key, value),
                                   F.scaled_dot_product_attention(query, key, value), atol=2e-6, rtol=2e-6)

    def test_rope_uses_split_half_pairs_and_preserves_norm(self) -> None:
        value = torch.tensor([1.0, 2.0, 3.0, 4.0])
        rotated = rotate_split_half(value, torch.zeros(2), torch.ones(2))
        torch.testing.assert_close(rotated, torch.tensor([-3.0, -4.0, 1.0, 2.0]))
        torch.testing.assert_close(rotated.norm(), value.norm())

    def test_zero_modulation_gates_preserve_entire_block_residual(self) -> None:
        # 非零 attention/MLP 权重；只有 AdaLN gate 为零，输出必须严格等于输入。
        generator = torch.Generator().manual_seed(17)
        weights = {}
        dimension, context_dimension = 8, 4
        for name in ("self_attn", "cross_attn"):
            for projection in ("q_proj", "k_proj", "v_proj", "output_proj"):
                columns = context_dimension if name == "cross_attn" and projection in ("k_proj", "v_proj") else dimension
                weights[f"{name}.{projection}.weight"] = torch.randn(dimension, columns, generator=generator)
            for norm in ("q_norm", "k_norm"):
                weights[f"{name}.{norm}.weight"] = torch.ones(4)
        weights["mlp.layer1.weight"] = torch.randn(32, 8, generator=generator)
        weights["mlp.layer2.weight"] = torch.randn(8, 32, generator=generator)
        for component in ("self_attn", "cross_attn", "mlp"):
            weights[f"adaln_modulation_{component}.1.weight"] = torch.zeros(2, dimension)
            weights[f"adaln_modulation_{component}.2.weight"] = torch.zeros(3 * dimension, 2)
        module = AnimaBlockReference(weights, heads=2)
        image = torch.randn(1, 4, 8, generator=generator)
        actual = module(image, torch.randn(1, 1, 8, generator=generator),
                        torch.randn(1, 3, 4, generator=generator), torch.zeros(1, 1, 24),
                        torch.ones(1, 4, 1, 2), torch.zeros(1, 4, 1, 2))
        torch.testing.assert_close(actual, image, atol=0, rtol=0)

    def test_fixture_rope_dimensions_and_deterministic_inputs(self) -> None:
        first, second = fixture_inputs(4, 16, 42), fixture_inputs(4, 16, 42)
        self.assertEqual(first[0].shape, (1, 16, 2048))
        self.assertEqual(first[4].shape, (1, 16, 1, 64))
        torch.testing.assert_close(first[4].square() + first[5].square(), torch.ones_like(first[4]))
        for a, b in zip(first, second):
            torch.testing.assert_close(a, b, atol=0, rtol=0)


if __name__ == "__main__":
    unittest.main()
