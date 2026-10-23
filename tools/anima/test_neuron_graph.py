from __future__ import annotations

import json
from pathlib import Path
import struct
import tempfile
import unittest

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError
from block_reference import AnimaBlockReference
from neuron_graph import Graph, lower_block, quantize_linear_layers


def small_block(seed: int, mode: str = "none") -> tuple[AnimaBlockReference, tuple]:
    generator = torch.Generator().manual_seed(seed)
    random = lambda *shape: torch.randn(shape, generator=generator)
    weights = {}
    for name in ("self_attn", "cross_attn"):
        for projection in ("q_proj", "k_proj", "v_proj", "output_proj"):
            columns = 6 if name == "cross_attn" and projection in ("k_proj", "v_proj") else 8
            weights[f"{name}.{projection}.weight"] = random(8, columns) / columns ** 0.5
        for norm in ("q_norm", "k_norm"):
            weights[f"{name}.{norm}.weight"] = random(4) * 0.2 + 1
    weights["mlp.layer1.weight"] = random(32, 8) / 8 ** 0.5
    weights["mlp.layer2.weight"] = random(8, 32) / 32 ** 0.5
    for component in ("self_attn", "cross_attn", "mlp"):
        weights[f"adaln_modulation_{component}.1.weight"] = random(3, 8) / 8 ** 0.5
        weights[f"adaln_modulation_{component}.2.weight"] = random(24, 3) / 3 ** 0.5
    angle = random(1, 5, 1, 2)
    inputs = (random(1, 5, 8), random(1, 1, 8), random(1, 7, 6),
              random(1, 1, 24) * 0.2, angle.cos(), angle.sin())
    return AnimaBlockReference(weights, heads=2, gelu_approximate=mode), inputs


class NeuronGraphTest(unittest.TestCase):
    def test_entire_lowered_block_matches_reference_with_nonzero_gates(self) -> None:
        # 使用非零 gate、不同 self/cross 长度和真实旋转角，避免残差旁路掩盖 lowering 错误。
        for seed in (7, 29):
            for mode in ("none", "tanh"):
                with self.subTest(seed=seed, mode=mode), torch.inference_mode():
                    module, inputs = small_block(seed, mode)
                    graph = lower_block(module, inputs)
                    expected = module(*inputs)
                    self.assertGreater(float((expected - inputs[0]).abs().max()), 0.01)
                    torch.testing.assert_close(graph.evaluate(inputs), expected, atol=2e-5, rtol=2e-5)
                    gelu = next(op for op in graph.operations if op["code"] == 109)
                    self.assertEqual(graph.values[gelu["inputs"][1]], 1 if mode == "tanh" else 2)

    def test_explicit_tanh_has_measured_difference_and_invalid_mode_fails(self) -> None:
        module, inputs = small_block(7)
        with torch.inference_mode():
            original = module(*inputs)
            module.gelu_approximate = "tanh"
            approximate = lower_block(module, inputs).evaluate(inputs)
        error = float((original - approximate).square().sum().sqrt() / original.square().sum().sqrt())
        self.assertGreater(error, 1e-7)
        self.assertLess(error, 1e-3)
        with self.assertRaises(ContractError):
            small_block(7, "automatic")

    def test_decomposed_layernorm_and_rmsnorm_match_independent_torch(self) -> None:
        value = torch.tensor([[[100.0, 101.0, 99.0, 100.0], [0.0, 0.0, 0.0, 0.0]]])
        for affine in (False, True):
            graph = Graph()
            source = graph.input(value, "value")
            weight = torch.tensor([0.3, 0.5, 1.1, 1.2])
            output = graph.normalize(source, "norm", graph.constant(weight, "weight") if affine else None)
            graph.outputs = [output.index]
            expected = F.rms_norm(value, (4,), weight, eps=1e-6) if affine else F.layer_norm(value, (4,), eps=1e-6)
            torch.testing.assert_close(graph.evaluate((value,)), expected, atol=2e-6, rtol=2e-6)

    def test_binary_format_preserves_constants_operations_and_io(self) -> None:
        graph = Graph()
        source = graph.input(torch.zeros(1, 2), "input")
        weight = graph.constant(torch.tensor([[1.25, -2.5]]), "weight")
        output = graph.binary(0, source, weight, "sum")
        graph.outputs = [output.index]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            graph.write(root)
            raw = (root / "graph.bin").read_bytes()
            constants = (root / "constants.bin").read_bytes()
            self.assertEqual(raw[:8], b"ANIMANG2")
            count, operations, inputs, outputs = struct.unpack_from("<4I", raw, 8)
            self.assertEqual((count, operations, inputs, outputs), (4, 1, 1, 1))
            offset, records = 24, []
            for _ in range(count):
                dtype, rank = struct.unpack_from("<iI", raw, offset)
                offset += 8
                shape = struct.unpack_from("<" + "I" * rank, raw, offset)
                offset += rank * 4
                start, length = struct.unpack_from("<QQ", raw, offset)
                offset += 16
                scale, channel, scale_count = struct.unpack_from("<fiI", raw, offset)
                offset += 12 + scale_count * 4
                self.assertEqual((scale, channel, scale_count), (0.0, -1, 0))
                records.append((dtype, shape, start, length))
            self.assertEqual(records[weight.index][1], (1, 2))
            start, length = records[weight.index][2:]
            self.assertEqual(struct.unpack("<2f", constants[start:start + length]), (1.25, -2.5))
            # 独立解码操作和模型 I/O，确保 writer 的可变长字段顺序没有漂移。
            self.assertEqual(struct.unpack_from("<9I", raw, offset), (0, 3, 0, 1, 2, 1, 3, 0, 3))
            self.assertEqual(offset + 36, len(raw))
            mirror = json.loads((root / "graph.json").read_text())
            self.assertEqual(mirror["inputs"], [0])
            self.assertEqual(mirror["outputs"], [3])

    def test_w8a16_boundaries_use_per_channel_weights_and_detect_clipping(self) -> None:
        module, inputs = small_block(29, "tanh")
        graph = lower_block(module, inputs)
        ranges = {}
        with torch.inference_mode():
            expected = graph.evaluate(inputs, ranges)
            layers = quantize_linear_layers(graph, ranges)
            statistics = []
            actual = graph.evaluate(inputs, quantization_stats=statistics)
        self.assertEqual(len(layers), 16)
        self.assertEqual(sum(op["code"] == 72 for op in graph.operations), 16)
        self.assertEqual(sum(op["code"] == 6 for op in graph.operations), 16)
        self.assertEqual(len(statistics), 32)
        self.assertTrue(all(stat["clipped"] == 0 for stat in statistics))
        self.assertLess(float((actual - expected).norm() / expected.norm()), 0.03)
        for operation in graph.operations:
            if operation["code"] != 9:
                continue
            source, weight, bias, _ = operation["inputs"]
            self.assertEqual(graph.values[weight].dtype, torch.int8)
            self.assertEqual(graph.operands[weight]["type"], 11)
            self.assertEqual(graph.operands[bias]["type"], 9014)
            torch.testing.assert_close(torch.tensor(graph.operands[bias]["channel_scales"]),
                                       torch.tensor(graph.operands[weight]["channel_scales"]) * graph.operands[source]["scale"])
        # 保持显式量化参数，放大输入必须报告饱和，不能在宿主重放中悄悄恢复浮点。
        statistics = []
        graph.evaluate(tuple(value * 1000 if index < 4 else value for index, value in enumerate(inputs)),
                       quantization_stats=statistics)
        self.assertGreater(sum(stat["clipped"] for stat in statistics), 0)

    def test_w8a16_requires_explicit_valid_ranges(self) -> None:
        module, inputs = small_block(7)
        with self.assertRaises(ContractError):
            quantize_linear_layers(lower_block(module, inputs), {})
        with self.assertRaises(ContractError):
            quantize_linear_layers(lower_block(module, inputs), {}, headroom=0.5)

    def test_invalid_shape_and_replay_input_fail_before_compilation(self) -> None:
        graph = Graph()
        source = graph.input(torch.ones(1, 4), "source")
        with self.assertRaises(ContractError):
            graph.reshape(source, (1, 3), "bad")
        with self.assertRaises(ContractError):
            graph.transpose(source, (0, 0), "bad")
        with self.assertRaises(ContractError):
            graph.split(source, 3, "bad")
        graph.outputs = [source.index]
        with self.assertRaises(ContractError):
            graph.evaluate((torch.ones(1, 3),))
        with self.assertRaises(ContractError):
            graph.evaluate((torch.ones(1, 4, dtype=torch.float16),))


if __name__ == "__main__":
    unittest.main()
