from dataclasses import replace
import unittest

from harem_containers import ContainerError, Npug, Operand
from harem_1mp_contract import validate_chain, validate_vae


def tensor(shape, scale=0.5, kind=0):
    return Operand(kind, 1, 1, shape, scale, 0, None, (), 0, 0)


def chain_graph(index):
    operands = [tensor((1, 4032, 68 if index == 0 else 2048)), tensor((1, 256, 1024)), tensor((1, 1, 256))]
    operands += [tensor((1, 1, 2048))] * (65 if index == 3 else 63)
    operands += [tensor((4032, 128)), tensor((4032, 128))]
    count = len(operands)
    operands += [tensor((4032, 64) if index == 3 else (1, 56, 72, 2048), kind=3)]
    return Npug(tuple(operands), (), tuple(range(count)), (count,), 0, 0, False)


class Harem1mpContractTest(unittest.TestCase):
    def test_chain_has_exact_quantized_bridges_and_no_runtime_claim(self):
        report = validate_chain([chain_graph(i) for i in range(4)])
        self.assertEqual(report["calls_per_8_steps"], 32)
        self.assertEqual([item["bytes"] for item in report["bridges"]], [16515072] * 3)
        self.assertFalse(report["execution_compatible"])
        self.assertTrue(report["unresolved_bindings"])

    def test_wrong_scale_dtype_shape_or_graph_count_rejected(self):
        graphs = [chain_graph(i) for i in range(4)]
        with self.assertRaises(ContainerError): validate_chain(graphs[:3])
        for bad in [replace(graphs[1].operands[0], scale=0.25),
                    replace(graphs[1].operands[0], storage=2),
                    replace(graphs[1].operands[0], shape=(1, 4096, 2048))]:
            modified = replace(graphs[1], operands=(bad,) + graphs[1].operands[1:])
            with self.assertRaises(ContainerError): validate_chain([graphs[0], modified] + graphs[2:])

    def test_native_canvas_requires_4032_tokens_and_matching_vae_output(self):
        canvas = dict(latent_height=112, latent_width=144, height=896, width=1152)
        graph = Npug((tensor((1, 112, 144, 16)), tensor((1, 896, 1152, 3), kind=3)), (), (0,), (1,), 0, 0, False)
        validate_vae(graph, canvas)
        for bad in [dict(canvas, width=1024), dict(latent_height=128, latent_width=128, height=1024, width=1024)]:
            with self.assertRaises(ContainerError): validate_vae(graph, bad)


if __name__ == "__main__": unittest.main()
