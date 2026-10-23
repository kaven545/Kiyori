from __future__ import annotations

import unittest
from pathlib import Path
import struct
import tempfile

import torch

from anima_toolchain import ContractError
from hybrid_block import COMPONENTS, HybridBlockPlan
from neuron_graph import Graph
from test_neuron_graph import small_block


class HybridBlockTest(unittest.TestCase):
    def test_partitioned_block_matches_independent_reference(self) -> None:
        for seed in (7, 29):
            for mode in ("none", "tanh"):
                with self.subTest(seed=seed, mode=mode), torch.inference_mode():
                    module, inputs = small_block(seed, mode)
                    plan = HybridBlockPlan(module, inputs)
                    torch.testing.assert_close(plan.evaluate(inputs), module(*inputs), atol=2e-5, rtol=2e-5)

    def test_large_residual_stays_finite_fp32_outside_branches(self) -> None:
        module, inputs = small_block(29, "tanh")
        image = inputs[0] * 100 + 90000
        self.assertFalse(bool(torch.isfinite(image.half()).all()))
        values = (image,) + inputs[1:]
        fixtures = {}
        with torch.inference_mode():
            plan = HybridBlockPlan(module, values)
            actual = plan.evaluate(values, boundary_fixtures=fixtures)
            expected = module(*values)
        self.assertEqual(actual.dtype, torch.float32)
        self.assertTrue(bool(torch.isfinite(actual).all()))
        torch.testing.assert_close(actual, expected, atol=0.02, rtol=1e-6)
        for fixture in fixtures.values():
            self.assertLess(float(fixture["inputs"][0].abs().max()), 100)
            self.assertGreater(float(fixture["residual"].abs().min()), 80000)

    def test_only_heavy_branches_enter_graphs_and_io_estimate_is_explicit(self) -> None:
        module, inputs = small_block(7)
        plan = HybridBlockPlan(module, inputs)
        report = plan.boundary_report()
        self.assertEqual(report["npu_calls_per_block"], 3)
        self.assertEqual([report["branches"][name]["linear_count"] for name in COMPONENTS], [4, 4, 2])
        self.assertEqual([len(plan.graphs[name].inputs) for name in COMPONENTS], [3, 2, 1])
        for name, graph in plan.graphs.items():
            self.assertGreater(report["branches"][name]["fp32_io_bytes_without_buffer_reuse"], 0)
            names = [operation["name"] for operation in graph.operations]
            self.assertFalse(any(".layer_norm" in n or ".modulation" in n or ".residual" in n or ".gated" in n for n in names))
            self.assertFalse(any("adaln_modulation" in record["name"] for record in graph.operands))

    def test_quantized_branches_keep_host_weights_and_residual_fp32(self) -> None:
        module, inputs = small_block(29, "tanh")
        original_host_weight = module.weight("adaln_modulation_mlp.2.weight").clone()
        plan = HybridBlockPlan(module, inputs)
        ranges, statistics = {}, {}
        with torch.inference_mode():
            expected = plan.evaluate(inputs, ranges=ranges)
            layers = plan.quantize(ranges)
            actual = plan.evaluate(inputs, statistics=statistics)
        self.assertEqual(sum(len(value) for value in layers.values()), 10)
        self.assertEqual(sum(len(value) for value in statistics.values()), 20)
        self.assertEqual(sum(stat["clipped"] for branch in statistics.values() for stat in branch), 0)
        self.assertLess(float((actual - expected).norm() / expected.norm()), 0.03)
        self.assertEqual(actual.dtype, torch.float32)
        torch.testing.assert_close(module.weight("adaln_modulation_mlp.2.weight"), original_host_weight, atol=0, rtol=0)
        with self.assertRaises(ContractError):
            plan.quantize({})

    def test_subgraph_remaps_constants_and_rejects_missing_or_unused_boundaries(self) -> None:
        graph = Graph()
        value = graph.input(torch.ones(1, 4), "value")
        other = graph.input(torch.zeros(1, 4), "other")
        intermediate = graph.binary(0, value, graph.float_constant(2.0), "offset")
        output = graph.binary(18, intermediate, graph.float_constant(3.0), "scale")
        graph.outputs = [output.index]
        sliced = graph.subgraph([intermediate.index], output.index)
        self.assertEqual(len(sliced.operations), 1)
        torch.testing.assert_close(sliced.evaluate((torch.full((1, 4), 5.0),)), torch.full((1, 4), 15.0))
        for boundaries in ([other.index], [intermediate.index, other.index], [intermediate.index, intermediate.index], [9999]):
            with self.subTest(boundaries=boundaries), self.assertRaises(ContractError):
                graph.subgraph(boundaries, output.index)
        with self.assertRaises(ContractError):
            graph.subgraph([graph.float_constant(3.0).index], output.index)

    def test_invalid_host_inputs_are_not_reinterpreted(self) -> None:
        module, inputs = small_block(7)
        plan = HybridBlockPlan(module, inputs)
        with self.assertRaises(ContractError):
            plan.evaluate(tuple(value.half() for value in inputs))
        with self.assertRaises(ContractError):
            plan.evaluate((torch.full_like(inputs[0], float("nan")),) + inputs[1:])

    def test_exported_host_weights_preserve_six_fp32_matrices(self) -> None:
        module, inputs = small_block(7)
        plan = HybridBlockPlan(module, inputs)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "host.bin"
            records = plan.write_host_weights(path)
            self.assertEqual(len(records), 6)
            raw = path.read_bytes()
            previous_end = 0
            for record in records:
                self.assertGreaterEqual(record["offset"], previous_end)
                self.assertEqual(record["offset"] % 8, 0)
                count = record["bytes"] // 4
                actual = struct.unpack_from("<" + "f" * count, raw, record["offset"])
                expected = module.weight(record["name"]).flatten().tolist()
                self.assertEqual(list(actual), expected)
                previous_end = record["offset"] + record["bytes"]
            self.assertEqual(previous_end, len(raw))
            with self.assertRaises(FileExistsError):
                plan.write_host_weights(path)


if __name__ == "__main__":
    unittest.main()
