from __future__ import annotations

import types
import unittest

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError
from hybrid_block import HybridBlockPlan
from quantization_ablation import configure_ablation
from split_attention import SplitAttentionBlockPlan
from test_neuron_graph import small_block


def qdq(value: torch.Tensor, scale: float) -> torch.Tensor:
    normalized = value / scale
    return (normalized.sign() * (normalized.abs() + .5).floor()).clamp(-32767, 32767) * scale


class QuantizationAblationTest(unittest.TestCase):
    plan_class = HybridBlockPlan

    def test_tanh_fp32_and_default_w8a16_keep_original_semantics(self) -> None:
        module, inputs = small_block(29, "tanh")
        original = self.plan_class(module, inputs)
        ranges = {}
        expected_float = original.evaluate(inputs, ranges=ranges)
        configure_ablation(original, ranges, 1.1, "tanh-fp32")
        torch.testing.assert_close(original.evaluate(inputs), expected_float, atol=0, rtol=0)
        direct = self.plan_class(module, inputs)
        direct.quantize(ranges, 1.1)
        configure_ablation(original, ranges, 1.1, "w8a16")
        torch.testing.assert_close(original.evaluate(inputs), direct.evaluate(inputs), atol=0, rtol=0)

    def test_weight_only_matches_block_with_only_ten_heavy_matrices_rounded(self) -> None:
        module, inputs = small_block(7, "tanh")
        independent, _ = small_block(7, "tanh")
        host_before = module.weight("adaln_modulation_mlp.2.weight").clone()
        plan, ranges = self.plan_class(module, inputs), {}
        plan.evaluate(inputs, ranges=ranges)
        configure_ablation(plan, ranges, 1.1, "w8-only")
        count = 0
        for name, value in list(independent.named_buffers()):
            if value.ndim != 2 or name.startswith("adaln_"):
                continue
            scales = value.abs().amax(dim=1, keepdim=True) / 127
            scales = torch.where(scales > 0, scales, torch.ones_like(scales))
            normalized = value / scales
            replacement = (normalized.sign() * (normalized.abs() + .5).floor()).clamp(-127, 127) * scales
            setattr(independent, name, replacement)
            count += 1
        statistics = {}
        torch.testing.assert_close(plan.evaluate(inputs, statistics=statistics), independent(*inputs), atol=2e-5, rtol=2e-5)
        self.assertEqual(count, 10)
        self.assertEqual(sum(len(v) for v in statistics.values()), 0)
        torch.testing.assert_close(module.weight("adaln_modulation_mlp.2.weight"), host_before, atol=0, rtol=0)

    def test_activation_only_matches_independent_block_linear_boundaries(self) -> None:
        module, inputs = small_block(29, "tanh")
        independent, _ = small_block(29, "tanh")
        plan, ranges = self.plan_class(module, inputs), {}
        plan.evaluate(inputs, ranges=ranges)
        scales_plan = self.plan_class(module, inputs)
        scales = {row["name"]: row for rows in scales_plan.quantize(ranges, 1.1).values() for row in rows}
        ordinary_linear = independent.linear
        def linear(self, value, name):
            if name not in scales:
                return ordinary_linear(value, name)
            row = scales[name]
            return qdq(F.linear(qdq(value, row["input_scale"]), self.weight(name + ".weight")), row["output_scale"])
        independent.linear = types.MethodType(linear, independent)
        configure_ablation(plan, ranges, 1.1, "a16-only")
        statistics = {}
        torch.testing.assert_close(plan.evaluate(inputs, statistics=statistics), independent(*inputs), atol=2e-5, rtol=2e-5)
        self.assertEqual(sum(len(v) for v in statistics.values()), 20)
        for graph in plan.graphs.values():
            for op in graph.operations:
                if op["code"] == 9:
                    self.assertEqual(graph.operands[op["inputs"][0]]["type"], 3)
                    for index in op["inputs"][1:3]:
                        self.assertEqual(graph.operands[index]["type"], 3)
                        self.assertEqual(graph.values[index].dtype, torch.float32)

    def test_unknown_experiment_fails_before_graph_mutation(self) -> None:
        module, inputs = small_block(7, "tanh")
        plan = self.plan_class(module, inputs)
        count = len(plan.graphs["mlp"].operations)
        with self.assertRaises(ContractError):
            configure_ablation(plan, {}, 1.1, "adaptive")
        self.assertEqual(len(plan.graphs["mlp"].operations), count)


class SplitQuantizationAblationTest(QuantizationAblationTest):
    """部署候选的五分区也必须满足同一份独立 W8/A16 控制数学。"""
    plan_class = SplitAttentionBlockPlan


if __name__ == "__main__":
    unittest.main()
