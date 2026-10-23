from __future__ import annotations

import math
import unittest

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError
from dit_reference import OUTER_NAMES, finite_stats, forward_dit, image_rope, patchify, time_embedding, unpatchify


class DitReferenceTest(unittest.TestCase):
    def test_input_patch_channel_order_and_zero_mask(self) -> None:
        latent = torch.arange(16 * 4 * 6, dtype=torch.float32).reshape(1, 16, 4, 6)
        actual = patchify(latent)
        expected = torch.zeros(1, 6, 68)
        for y in range(2):
            for x in range(3):
                for channel in range(16):
                    for dy in range(2):
                        for dx in range(2):
                            expected[0, y * 3 + x, channel * 4 + dy * 2 + dx] = latent[0, channel, y * 2 + dy, x * 2 + dx]
        torch.testing.assert_close(actual, expected, atol=0, rtol=0)

    def test_output_patch_order_is_patch_major(self) -> None:
        tokens = torch.arange(6 * 64, dtype=torch.float32).reshape(1, 6, 64)
        expected = torch.empty(1, 16, 4, 6)
        for y in range(4):
            for x in range(6):
                for channel in range(16):
                    expected[0, channel, y, x] = tokens[0, (y // 2) * 3 + x // 2, ((y % 2) * 2 + x % 2) * 16 + channel]
        torch.testing.assert_close(unpatchify(tokens, 2, 3), expected, atol=0, rtol=0)

    def test_timestep_and_ntk_rope_match_scalar_formulas(self) -> None:
        actual = time_embedding(0.75, 8).flatten()
        angles = [0.75 * math.exp(-math.log(10000) * i / 4) for i in range(4)]
        expected = torch.tensor([math.cos(x) for x in angles] + [math.sin(x) for x in angles])
        torch.testing.assert_close(actual, expected, atol=1e-7, rtol=1e-7)
        cosine, sine = image_rope(2, 3)
        for y in range(2):
            for x in range(3):
                angles = [0.] * 22 + [y / ((10000 * 4 ** (42 / 40)) ** (2 * i / 42)) for i in range(21)]
                angles += [x / ((10000 * 4 ** (42 / 40)) ** (2 * i / 42)) for i in range(21)]
                torch.testing.assert_close(cosine[0, y * 3 + x, 0], torch.tensor([math.cos(v) for v in angles]))
                torch.testing.assert_close(sine[0, y * 3 + x, 0], torch.tensor([math.sin(v) for v in angles]))

    def test_all_28_blocks_and_original_time_sample_reach_final_layer(self) -> None:
        generator = torch.Generator().manual_seed(5)
        shapes = ((8, 68), (8, 8), (24, 8), (8,), (2, 8), (16, 2), (64, 8))
        weights = {name: torch.randn(shape, generator=generator) * .1 for name, shape in zip(OUTER_NAMES, shapes)}
        latent = torch.randn(1, 16, 4, 6, generator=generator)
        context = torch.randn(1, 3, 1024, generator=generator)
        sample = time_embedding(.5, 8)
        embedding = F.rms_norm(sample, (8,), weights[OUTER_NAMES[3]], eps=1e-6)
        shared = F.linear(F.silu(F.linear(sample, weights[OUTER_NAMES[1]])), weights[OUTER_NAMES[2]])
        calls, observations = [], []
        def load(index):
            calls.append(index)
            def run(image, emb, ctx, adaln, cosine, sine):
                torch.testing.assert_close(emb, embedding)
                torch.testing.assert_close(adaln, shared)
                self.assertIs(ctx, context)
                self.assertEqual(cosine.shape, (1, 6, 1, 64))
                return image + (index + 1) / 100
            return run
        actual = forward_dit(weights, load, latent, .5, context, lambda name, value: observations.append(name))
        image = F.linear(patchify(latent), weights[OUTER_NAMES[0]])
        for index in range(28):
            image = image + (index + 1) / 100
        mod = F.linear(F.linear(F.silu(embedding), weights[OUTER_NAMES[4]]), weights[OUTER_NAMES[5]]) + shared[:, :, :16]
        shift, scale = mod.chunk(2, dim=-1)
        image = F.layer_norm(image, (8,), eps=1e-6) * (1 + scale) + shift
        expected = unpatchify(F.linear(image, weights[OUTER_NAMES[6]]), 2, 3)
        torch.testing.assert_close(actual, expected, atol=0, rtol=0)
        self.assertEqual(calls, list(range(28)))
        self.assertEqual(len(observations), 32)

    def test_invalid_inputs_fail_and_large_finite_statistics_do_not_overflow(self) -> None:
        self.assertTrue(math.isfinite(finite_stats(torch.tensor([1e30]))["rms"]))
        for latent in (torch.zeros(1, 16, 3, 4), torch.zeros(1, 17, 4, 4), torch.full((1, 16, 4, 4), float("nan"))):
            with self.assertRaises(ContractError):
                patchify(latent)
        for timestep in (-.1, 1.1, float("inf"), float("nan")):
            with self.assertRaises(ContractError):
                time_embedding(timestep)
        with self.assertRaises(ContractError):
            unpatchify(torch.zeros(1, 6, 64), 3, 3)
        with self.assertRaises(ContractError):
            image_rope(0, 2)


if __name__ == "__main__":
    unittest.main()
