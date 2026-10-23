from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest

import torch
from torch.nn import functional as F

from adapter_reference import AdapterReference, load_verified_context, weighted_context
from anima_toolchain import ContractError, HERE, sha256


def small_adapter() -> AdapterReference:
    generator = torch.Generator().manual_seed(82)
    random = lambda *shape: torch.randn(shape, generator=generator) * .15
    weights = {"embed.weight": random(23, 8), "norm.weight": torch.ones(8),
               "out_proj.weight": random(8, 8), "out_proj.bias": random(8)}
    for index in range(2):
        prefix = f"blocks.{index}"
        for name in ("self_attn", "cross_attn"):
            for projection in ("q_proj", "k_proj", "v_proj", "o_proj"):
                weights[f"{prefix}.{name}.{projection}.weight"] = random(8, 8)
            for norm in ("q_norm", "k_norm"):
                weights[f"{prefix}.{name}.{norm}.weight"] = torch.ones(4)
        for norm in ("norm_self_attn", "norm_cross_attn", "norm_mlp"):
            weights[f"{prefix}.{norm}.weight"] = torch.ones(8)
        weights[f"{prefix}.mlp.0.weight"] = random(32, 8)
        weights[f"{prefix}.mlp.0.bias"] = random(32)
        weights[f"{prefix}.mlp.2.weight"] = random(8, 32)
        weights[f"{prefix}.mlp.2.bias"] = random(8)
    return AdapterReference(weights, layers=2, heads=2)


class AdapterReferenceTest(unittest.TestCase):
    def test_cross_attention_matches_independent_sdpa_with_distinct_lengths(self) -> None:
        module = small_adapter()
        generator = torch.Generator().manual_seed(17)
        query_input, context = torch.randn(1, 3, 8, generator=generator), torch.randn(1, 5, 8, generator=generator)
        prefix = "blocks.0.cross_attn"
        def project(value, projection):
            return F.linear(value, module.weight(prefix + "." + projection + ".weight")).reshape(1, -1, 2, 4).transpose(1, 2)
        query, key, value = project(query_input, "q_proj"), project(context, "k_proj"), project(context, "v_proj")
        def normalize_rotate(values, name):
            values = F.rms_norm(values, (4,), module.weight(prefix + "." + name + ".weight"), eps=1e-6)
            angles = torch.arange(values.shape[2])[:, None] * torch.tensor([1., .01])
            angles = torch.cat((angles, angles), dim=-1)[None, None]
            first, second = values.chunk(2, dim=-1)
            return values * angles.cos() + torch.cat((-second, first), dim=-1) * angles.sin()
        expected = F.scaled_dot_product_attention(normalize_rotate(query, "q_norm"), normalize_rotate(key, "k_norm"), value)
        expected = F.linear(expected.transpose(1, 2).reshape(1, 3, 8), module.weight(prefix + ".o_proj.weight"))
        torch.testing.assert_close(module.attention(query_input, context, prefix), expected, atol=2e-7, rtol=2e-6)

    def test_bias_and_all_blocks_contribute_with_single_token_inputs(self) -> None:
        module = small_adapter()
        source, ids = torch.ones(1, 1, 8), torch.tensor([[2]])
        actual = module(source, ids)
        self.assertEqual(actual.shape, (1, 1, 8))
        self.assertTrue(bool(torch.isfinite(actual).all()))
        module.blocks__1__mlp__2__bias.add_(torch.arange(8) * .2)
        self.assertGreater(float((module(source, ids) - actual).abs().max()), .01)

    def test_weights_apply_before_exact_zero_padding_and_invalid_lengths_fail(self) -> None:
        output = torch.arange(24, dtype=torch.float32).reshape(1, 3, 8)
        weights = torch.tensor([[[1.], [1.2], [-.5]]])
        actual = weighted_context(output, weights)
        torch.testing.assert_close(actual[:, :3], output * weights, atol=0, rtol=0)
        self.assertEqual(int(torch.count_nonzero(actual[:, 3:])), 0)
        for invalid in (torch.ones(1, 2, 1), torch.full((1, 3, 1), float("nan"))):
            with self.assertRaises(ContractError):
                weighted_context(output, invalid)
        with self.assertRaises(ContractError):
            weighted_context(torch.ones(1, 513, 8), torch.ones(1, 513, 1))

    def test_invalid_source_and_ids_are_rejected_without_truncation(self) -> None:
        module = small_adapter()
        for source, ids in ((torch.ones(1, 513, 8), torch.tensor([[1]])),
                            (torch.full((1, 1, 8), float("nan")), torch.tensor([[1]])),
                            (torch.ones(1, 1, 8), torch.tensor([[-1]])),
                            (torch.ones(1, 1, 8), torch.tensor([[23]])),
                            (torch.ones(1, 1, 8), torch.tensor([[1.]]))):
            with self.assertRaises(ContractError):
                module(source, ids)

    def test_context_consumer_checks_identity_verification_and_artifact_hash(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = {"source_verified": True}
            fixture = root / "condition-00.pt"
            torch.save({"context": torch.zeros(1, 512, 1024)}, fixture)
            report = {"status": "adapter_verified", "sources": source, "comparisons": [
                {"file": fixture.name, "passed": True, "relative_rmse": 1e-6}],
                "artifacts": {fixture.name: {"sha256": sha256(fixture)}},
                "condition_report_sha256": "origin", "text_encoder":
                    json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))["models"]["text_encoder"]}
            def write():
                (root / "report.json").write_text(json.dumps(report), encoding="utf-8")
            write()
            context, provenance = load_verified_context(root, 0, source)
            self.assertEqual(context.shape, (1, 512, 1024))
            self.assertEqual(provenance["type"], "verified_adapter_real_prompt")
            with self.assertRaises(ContractError):
                load_verified_context(root, 0, {"source_verified": False})
            report["comparisons"][0]["passed"] = False
            write()
            with self.assertRaises(ContractError):
                load_verified_context(root, 0, source)
            report["comparisons"][0]["passed"] = True
            write()
            fixture.write_bytes(b"corrupt")
            with self.assertRaises(ContractError):
                load_verified_context(root, 0, source)


if __name__ == "__main__":
    unittest.main()
