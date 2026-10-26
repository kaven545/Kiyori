"""四图路由覆盖与边界测试，不依赖模型、Torch或厂商运行时。"""

import unittest

from harem_containers import ContainerError
from harem_modulation_contract import routes


class HaremModulationContractTest(unittest.TestCase):
    def test_each_step_covers_entire_payload_in_graph_input_order(self):
        for steps in (6, 8, 10, 12):
            for step in range(steps):
                combined = [entry for graph in range(4) for entry in routes(steps, step, graph)]
                self.assertEqual([entry["offset"] for entry in combined], list(range(
                    20 + step * 1040384, 20 + (step + 1) * 1040384, 4096)))
                self.assertEqual([entry["step_vector"] for entry in combined], list(range(254)))
                self.assertTrue(all(entry["bytes"] == 4096 for entry in combined))

    def test_final_projection_only_in_last_graph(self):
        for graph in range(4):
            bound = routes(8, 0, graph)
            self.assertEqual([entry["input"] for entry in bound], list(range(3, 68 if graph == 3 else 66)))
            self.assertEqual(len(bound), 65 if graph == 3 else 63)
            self.assertEqual(bound[-1]["step_vector"], 253 if graph == 3 else (graph + 1) * 63 - 1)

    def test_invalid_configuration_or_indices(self):
        for args in ((9, 0, 0), (0, 0, 0), (6, 6, 0), (10, 10, 0), (8, 8, 0), (12, 12, 0), (8, -1, 0), (8, 0, 4),
                     (8, 0, -1), (8, 0, 2 ** 64), (8, True, 0), (8, 0, 0.0)):
            with self.subTest(args=args), self.assertRaises(ContainerError):
                routes(*args)


if __name__ == "__main__":
    unittest.main()
