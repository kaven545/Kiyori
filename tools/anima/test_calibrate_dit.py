from __future__ import annotations

import copy
import json
import unittest

import torch

from anima_toolchain import ContractError
from calibrate_dit import (calibration_shape, contract_hashes, error_metrics, graph_signature, merge_ranges,
                           restore_ranges, validate_calibration)
from hybrid_block import HybridBlockPlan
from test_neuron_graph import small_block


class CalibrationTest(unittest.TestCase):
    def test_reference_thread_source_and_shape_mismatch_rejected_before_calibration(self) -> None:
        sources = {"recipe": "locked"}
        origin = {"sources": sources, "threads": 8}
        fixture = {"noise": torch.zeros(1, 16, 2, 2)}
        self.assertEqual(calibration_shape([(origin, fixture)] * 2, sources, 8), [1, 16, 2, 2])
        for trajectories, threads in (([], 8), ([(origin, fixture)], 4),
            ([(origin, fixture), (dict(origin, threads=4), fixture)], 8),
            ([(dict(origin, sources={}), fixture)], 8),
            ([(origin, fixture), (origin, {"noise": torch.zeros(1, 16, 4, 2)})], 8)):
            with self.assertRaises(ContractError):
                calibration_shape(trajectories, sources, threads)
        self.assertEqual(origin, {"sources": sources, "threads": 8})

    def test_ranges_merge_all_samples_without_replacing_previous_maxima(self) -> None:
        ranges = {}
        merge_ranges(ranges, {name: {0: 2., 1: 5.} for name in ("self_attn", "cross_attn", "mlp")})
        merge_ranges(ranges, {name: {0: 3., 1: 1.} for name in ranges})
        self.assertEqual(ranges["mlp"], {0: 3., 1: 5.})
        for invalid in ({}, {name: {0: 1.} for name in ranges},
                        {name: {0: float("nan"), 1: 1.} for name in ranges}):
            with self.assertRaises(ContractError):
                merge_ranges(copy.deepcopy(ranges), invalid)

    def test_frozen_scales_stay_fixed_when_new_inputs_exceed_calibration(self) -> None:
        module, inputs = small_block(29, "tanh")
        plan = HybridBlockPlan(module, inputs)
        with torch.inference_mode():
            ranges = {}
            plan.evaluate(inputs, ranges=ranges)
            record = json.loads(json.dumps({"graph_signature": graph_signature(plan), "ranges": ranges}))
            frozen = copy.deepcopy(record)
            layers = plan.quantize(restore_ranges(record, plan), headroom=1.1)
            scales = copy.deepcopy(layers)
            statistics = {}
            altered = list(inputs)
            altered[2] = altered[2] * 1000
            actual = plan.evaluate(tuple(altered), statistics=statistics)
        self.assertTrue(bool(torch.isfinite(actual).all()))
        self.assertGreater(sum(item["clipped"] for branch in statistics.values() for item in branch), 0)
        self.assertEqual(record, frozen)
        # Q/DQ 尺度必须仍为冻结的量化参数，不能由这次超范围输入更新。
        for component, rows in scales.items():
            graph = plan.graphs[component]
            for row in rows:
                operand = next(op for op in graph.operands if op["name"] == row["name"] + ".input_int16")
                self.assertEqual(operand["scale"], row["input_scale"])

    def test_range_contract_rejects_signature_invalid_scale_and_shape_changes(self) -> None:
        module, inputs = small_block(7, "tanh")
        plan = HybridBlockPlan(module, inputs)
        ranges = {}
        plan.evaluate(inputs, ranges=ranges)
        record = json.loads(json.dumps({"graph_signature": graph_signature(plan), "ranges": ranges}))
        restore_ranges(record, plan)
        for key, value in (("graph_signature", "wrong"), ("ranges", {})):
            invalid = dict(record, **{key: value})
            with self.assertRaises(ContractError):
                restore_ranges(invalid, plan)
        for bad_key, bad_value in (("01", 1.), ("-1", 1.), ("99999", 1.), ("0", -1.), ("0", True), ("0", float("inf"))):
            invalid = copy.deepcopy(record)
            invalid["ranges"]["mlp"][bad_key] = bad_value
            with self.assertRaises(ContractError):
                restore_ranges(invalid, plan)
        changed_inputs = list(inputs)
        changed_inputs[0] = changed_inputs[0][:, :2]
        changed_inputs[4] = changed_inputs[4][:, :2]
        changed_inputs[5] = changed_inputs[5][:, :2]
        with self.assertRaises(ContractError):
            restore_ranges(record, HybridBlockPlan(module, tuple(changed_inputs)))

    def test_model_source_algorithm_completion_and_headroom_are_bound(self) -> None:
        sources = {"base": "locked", "turbo_lora": "locked"}
        report = {"status": "host_calibration_frozen", "sources": sources, "contract_sha256": contract_hashes(),
            "latent_shape": [1, 16, 64, 64], "gelu": "tanh", "precision": "w8a16_host_simulation",
            "headroom": 1.1, "blocks": {str(index): {} for index in range(28)}, "baseline_replay_passed": True}
        validate_calibration(report, sources, [1, 16, 64, 64])
        for key, value in (("sources", {}), ("contract_sha256", {}), ("latent_shape", [1, 16, 32, 32]),
                           ("gelu", "erf"), ("headroom", float("nan")), ("headroom", .9),
                           ("blocks", {}), ("baseline_replay_passed", False)):
            with self.assertRaises(ContractError):
                validate_calibration(dict(report, **{key: value}), sources, [1, 16, 64, 64])

    def test_error_metrics_use_double_and_reject_shape_or_nonfinite(self) -> None:
        actual = torch.tensor([1e30, -1e30])
        self.assertEqual(error_metrics(actual, actual)["relative_rmse"], 0.)
        for other in (torch.zeros(3), torch.tensor([float("inf"), 0.])):
            with self.assertRaises(ContractError):
                error_metrics(actual, other)


if __name__ == "__main__":
    unittest.main()
