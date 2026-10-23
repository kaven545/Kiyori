"""不依赖 ONNX 安装的固定输出规范化边界检查；数值证据由真实 ORT 运行提供。"""

from copy import deepcopy
from types import SimpleNamespace as N
import unittest

from anima_toolchain import ContractError
from onnx_vae_output import remove_terminal_single_concat


def fixture():
    conv = N(name="decoder/head/Conv", op_type="Conv", domain="", input=["x", "weights"], output=["private"])
    concat = N(name="Concat", op_type="Concat", domain="", input=["private"], output=["raw_decoded"],
               attribute=[N(name="axis", i=2)])
    return N(graph=N(node=[conv, concat], input=[N(name="x")], initializer=[N(name="weights")],
                     output=[N(name="raw_decoded")], value_info=[N(name="private")]))


class OutputNormalizationTests(unittest.TestCase):
    def test_known_terminal_alias_is_removed(self):
        model = fixture()
        proof = remove_terminal_single_concat(model)
        self.assertEqual(len(model.graph.node), 1)
        self.assertEqual(model.graph.node[0].output, ["raw_decoded"])
        self.assertEqual(model.graph.value_info, [])
        self.assertEqual(proof["semantic_rule"], "Concat(single_tensor,axis)=single_tensor")

    def test_unsupported_graphs_fail_before_mutation(self):
        cases = []
        model = fixture(); model.graph.node[-1].input.append("x"); cases.append(model)
        model = fixture(); model.graph.node[-1].attribute[0].i = 1; cases.append(model)
        model = fixture(); model.graph.node[-1].domain = "custom"; cases.append(model)
        model = fixture(); model.graph.node[0].op_type = "Add"; cases.append(model)
        model = fixture(); model.graph.input.append(N(name="private")); cases.append(model)
        model = fixture(); model.graph.node.insert(1, N(name="other", input=["private"], output=["extra"])); cases.append(model)
        model = fixture(); model.graph.output.append(N(name="extra")); cases.append(model)
        for model in cases:
            with self.subTest(model=model):
                before = deepcopy(model)
                with self.assertRaises(ContractError):
                    remove_terminal_single_concat(model)
                self.assertEqual(model, before)


if __name__ == "__main__":
    unittest.main()
