from __future__ import annotations

import tempfile
import json
from pathlib import Path
import unittest

import torch

from anima_toolchain import ContractError
from split_attention import BRANCHES, SplitAttentionBlockPlan
from test_neuron_graph import small_block


class SplitAttentionTest(unittest.TestCase):
    def test_unquantized_matches_independent_block(self) -> None:
        for seed in (7, 29):
            for method in ("none", "tanh"):
                module, inputs = small_block(seed, method)
                with torch.inference_mode():
                    plan = SplitAttentionBlockPlan(module, inputs)
                    torch.testing.assert_close(plan.evaluate(inputs), module(*inputs), atol=2e-5, rtol=2e-5)

    def test_five_boundaries_exclude_normalization_and_rope(self) -> None:
        module, inputs = small_block(7)
        plan = SplitAttentionBlockPlan(module, inputs)
        self.assertEqual(tuple(plan.graphs), BRANCHES)
        self.assertEqual([len(graph.inputs) for graph in plan.graphs.values()], [1, 3, 2, 3, 1])
        self.assertEqual([row["linear_count"] for row in plan.boundary_report()["branches"].values()], [3, 1, 3, 1, 2])
        self.assertEqual(plan.boundary_report()["npu_calls_per_block"], 5)
        for graph in plan.graphs.values():
            self.assertFalse(any(any(fragment in row["name"] for fragment in
                ("q_norm", "k_norm", "q_rope", "k_rope", "adaln_modulation", "layer_norm")) for row in graph.operations))
        for name in ("self_attn.pre", "cross_attn.pre"):
            graph = plan.graphs[name]
            shape = graph.operands[graph.outputs[0]]["shape"]
            self.assertEqual(len(shape), 3)
            self.assertEqual(shape[0], 1)
            self.assertEqual(shape[2], module.dimension)
            self.assertEqual(graph.operations[-1]["code"], 22)

    def test_quantization_preserves_host_qk_weights_and_captures_five_ranges(self) -> None:
        module, inputs = small_block(29, "tanh")
        plan = SplitAttentionBlockPlan(module, inputs)
        original = module.weight("self_attn.q_norm.weight").clone()
        ranges, statistics = {}, {}
        with torch.inference_mode():
            expected = plan.evaluate(inputs, ranges=ranges)
            self.assertEqual(sum(len(rows) for rows in plan.quantize(ranges).values()), 10)
            actual = plan.evaluate(inputs, statistics=statistics)
        self.assertEqual(set(ranges), set(BRANCHES))
        self.assertEqual(sum(len(rows) for rows in statistics.values()), 20)
        torch.testing.assert_close(module.weight("self_attn.q_norm.weight"), original, atol=0, rtol=0)
        self.assertLess(float((actual - expected).square().sum().sqrt() / expected.square().sum().sqrt()), .05)
        with self.assertRaises(ContractError):
            plan.quantize({})

    def test_ten_host_weights_are_exported_without_npu_qk_constants(self) -> None:
        module, inputs = small_block(7)
        plan = SplitAttentionBlockPlan(module, inputs)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "host.bin"
            records = plan.write_host_weights(path)
            self.assertEqual(len(records), 10)
            raw = path.read_bytes()
            for row in records:
                tensor = torch.frombuffer(bytearray(raw[row["offset"]:row["offset"] + row["bytes"]]), dtype=torch.float32)
                torch.testing.assert_close(tensor.reshape(row["shape"]), module.weight(row["name"]), atol=0, rtol=0)
        for graph in plan.graphs.values():
            self.assertFalse(any("_norm.weight" in row["name"] for row in graph.operands))

    def test_calibration_rejects_cross_profile_identity_and_ranges(self) -> None:
        from calibrate_dit import (LEGACY_PROFILE, contract_hashes, graph_signature,
                                   merge_ranges, plan_class, restore_ranges, validate_calibration)
        from split_attention import PROFILE
        module, inputs = small_block(7)
        plan = SplitAttentionBlockPlan(module, inputs)
        ranges = {}
        plan.evaluate(inputs, ranges=ranges)
        merged = {}
        merge_ranges(merged, ranges, BRANCHES)
        record = json.loads(json.dumps({"graph_signature": graph_signature(plan), "ranges": merged}))
        self.assertEqual(restore_ranges(record, plan), merged)
        with self.assertRaises(ContractError):
            restore_ranges(record, plan_class(LEGACY_PROFILE)(module, inputs))
        report = {"status": "host_calibration_frozen", "sources": {}, "partition_profile": PROFILE,
            "contract_sha256": contract_hashes(PROFILE), "latent_shape": [1, 16, 64, 64],
            "gelu": "tanh", "precision": "w8a16_host_simulation", "headroom": 1.1,
            "blocks": {str(index): {} for index in range(28)}, "baseline_replay_passed": True}
        validate_calibration(report, {}, [1, 16, 64, 64], PROFILE)
        for changed in (dict(report, partition_profile=LEGACY_PROFILE),
                        dict(report, contract_sha256=contract_hashes())):
            with self.assertRaises(ContractError):
                validate_calibration(changed, {}, [1, 16, 64, 64], PROFILE)
        with self.assertRaises(ContractError):
            plan_class("unknown")

    def test_range_audit_reports_actual_overflow_without_claiming_device_safety(self) -> None:
        from export_calibrated_dit import fp16_range_audit
        module, inputs = small_block(7)
        plan = SplitAttentionBlockPlan(module, inputs)
        ranges = {}
        plan.evaluate(inputs, ranges=ranges)
        report = fp16_range_audit(plan, ranges)
        self.assertEqual(report["observed_over_fp16"], [])
        self.assertFalse(report["device_or_heldout_safety_proven"])
        first = next(iter(ranges[BRANCHES[0]]))
        ranges[BRANCHES[0]][first] = 70000.
        report = fp16_range_audit(plan, ranges)
        self.assertEqual(report["observed_over_fp16"][0]["observed_absmax"], 70000.)
        with self.assertRaises(ContractError):
            fp16_range_audit(plan, {})


if __name__ == "__main__":
    unittest.main()
