from __future__ import annotations

import copy
import struct
import tempfile
from pathlib import Path
import unittest

import torch

from anima_toolchain import ContractError
from neuron_graph import Graph
from repair_output_layout import encode_graph, reshape_output


class OutputLayoutRepairTest(unittest.TestCase):
    def test_binary_round_trip_and_only_identity_reshape_are_added(self):
        # 用正负零、非平凡分数和较大数检验边界的连续字节顺序，而非只比 shape。
        value = torch.tensor([0., -0., 1.25, -2.5, 1000., -1000., 3.5, 8.], dtype=torch.float32)
        graph = Graph()
        output = graph.input(value, "packed_qkv")
        graph.outputs = [output.index]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            graph.write(root)
            import json
            source = json.loads((root / "graph.json").read_text())
            constants = (root / "constants.bin").read_bytes()
            self.assertEqual(encode_graph(source), (root / "graph.bin").read_bytes())
            original = copy.deepcopy(source)
            repaired, data = reshape_output(source, constants, 2, 4)
            self.assertEqual(source, original)
            self.assertEqual(repaired["operands"][:-2], source["operands"])
            self.assertEqual(repaired["operations"][:-1], source["operations"])
            self.assertEqual(repaired["inputs"], source["inputs"])
            self.assertEqual(data[:len(constants)], constants)
            self.assertEqual(struct.unpack("<3i", data[-12:]), (1, 2, 4))
            self.assertEqual(repaired["operands"][-1]["shape"], [1, 2, 4])
            self.assertEqual(repaired["operations"][-1]["code"], 22)
            self.assertTrue(torch.equal(value.view(torch.int32), value.reshape(1, 2, 4).flatten().view(torch.int32)))

    def test_wrong_dtype_shape_count_and_second_repair_are_rejected(self):
        source = {"inputs": [0], "outputs": [0], "operations": [],
                  "operands": [{"id": 0, "name": "qkv", "type": 3, "shape": [8], "offset": 0, "bytes": 0}]}
        for field, value in (("type", 7), ("shape", [1, 8]), ("bytes", 32)):
            bad = copy.deepcopy(source)
            bad["operands"][0][field] = value
            with self.subTest(field=field), self.assertRaises(ContractError):
                reshape_output(bad, b"", 2, 4)
        for rows, dimension in ((0, 4), (2, 3), (True, 4), (64 * 1024 * 1024, 2)):
            with self.subTest(rows=rows), self.assertRaises(ContractError):
                reshape_output(source, b"", rows, dimension)
        repaired, constants = reshape_output(source, b"", 2, 4)
        with self.assertRaises(ContractError):
            reshape_output(repaired, constants, 2, 4)


if __name__ == "__main__":
    unittest.main()
