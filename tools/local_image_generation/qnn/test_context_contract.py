"""真实 context 元数据合同的宿主测试，不替代 QNN 执行。"""
import copy
import unittest

from compile_context import validate_metadata


def fixture(part, width=1920, height=1080):
    latent = [1, 16, height // 8, width // 8]
    hidden = [1, ((height + 15) // 16) * ((width + 15) // 16), 2048]
    def tensors(mapping):
        return [{"info": {"name": name, "dimensions": shape, "dataType": "QNN_DATATYPE_FLOAT_32"}} for name, shape in mapping.items()]
    graphs = []
    for segment in range(7):
        first, last = part == 1 and segment == 0, part == 2 and segment == 6
        inputs = {"sample": latent, "timestamp": [1], "encoder_hidden_states": [1, 512, 1024]} if first else {
            "hidden": hidden, "emb": [1, 1, 2048], "timestamp": [1], "context": [1, 512, 1024]}
        outputs = {"out_sample": latent} if last else {"out_hidden": hidden}
        if first:
            outputs["emb"] = [1, 1, 2048]
        graphs.append({"info": {"graphName": f"unet_part{part}_g{segment:02d}", "graphInputs": tensors(inputs),
            "graphOutputs": tensors(outputs), "graphBlobInfo": {"info": {"spillFillBufferSize": 100 + segment}}}})
    return {"info": {"socModel": 87, "contextMetadata": {"info": {"dspArch": 81}}, "backendId": 6, "graphs": graphs}}


class ContextContractTest(unittest.TestCase):
    def test_named_graph_order_and_real_odd_latent_boundary(self):
        for part in (1, 2):
            metadata = fixture(part)
            metadata["info"]["graphs"].reverse()
            self.assertEqual(106, validate_metadata(metadata, part, 1920, 1080))

    def test_single_block_duplicate_name_and_wrong_device_are_rejected(self):
        for mutation in (lambda m: m["info"].update(graphs=m["info"]["graphs"][:1]),
                         lambda m: m["info"]["graphs"][1]["info"].update(graphName="unet_part1_g00"),
                         lambda m: m["info"].update(socModel=57)):
            metadata = fixture(1); mutation(metadata)
            with self.assertRaises(ValueError):
                validate_metadata(metadata, 1, 1920, 1080)

    def test_false_2k_shape_fp16_io_or_missing_bridge_tensor_are_rejected(self):
        for part in (1, 2):
            original = fixture(part, 2048, 2048)
            for field, mutation in (("dimensions", [1, 4096, 2048]), ("dataType", "QNN_DATATYPE_FLOAT_16"), ("name", "wrong_hidden")):
                metadata = copy.deepcopy(original)
                metadata["info"]["graphs"][3]["info"]["graphInputs"][0]["info"][field] = mutation
                with self.assertRaises(ValueError):
                    validate_metadata(metadata, part, 2048, 2048)


if __name__ == "__main__":
    unittest.main()
