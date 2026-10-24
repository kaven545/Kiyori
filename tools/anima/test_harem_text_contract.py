"""不依赖模型下载的 Harem 文本表契约异常测试。"""

from dataclasses import replace
import math
import unittest

from harem_containers import Atxw, ContainerError, TextTensor
from harem_text_contract import TEXT_SOURCE, tensor_contract, validate_index


class HaremTextContractTest(unittest.TestCase):
    def setUp(self):
        entries, offset = [], 0
        for name, (_, shape) in tensor_contract().items():
            size = math.prod(shape) * 2
            entries.append(TextTensor(name, shape, offset, size))
            offset += size
        self.index = Atxw(tuple(entries), 10880, offset + 10880, True)

    def test_fixed_inventory_and_boundary(self):
        validate_index(self.index)
        names = tensor_contract()
        self.assertEqual(len(names), 428)
        self.assertEqual(sum(name.startswith("q.") for name in names), 310)
        self.assertEqual(len({canonical for canonical, _ in names.values()}), 428)
        self.assertEqual(self.index.total_bytes, 1461438080)
        self.assertEqual(names["q.27.q"], ("model.layers.27.self_attn.q_proj.weight", (2048, 1024)))
        self.assertEqual(names["a.5.ca_kn"], ("blocks.5.cross_attn.k_norm.weight", (64,)))
        self.assertEqual(names["a.5.fc2"], ("blocks.5.mlp.2.weight", (1024, 4096)))
        self.assertEqual(TEXT_SOURCE["storage"], "little_endian_fp16")

    def test_missing_extra_duplicate_or_wrong_shape(self):
        original = self.index.tensors
        for tensors in (original[:-1], original + (TextTensor("q.28.q", (2048, 1024), 0, 4194304),),
                        original[:-1] + (original[0],),
                        (replace(original[0], shape=(1024, 151936)),) + original[1:]):
            with self.subTest(tensors=len(tensors)), self.assertRaises(ContainerError):
                validate_index(replace(self.index, tensors=tensors))

    def test_prefix_wrong_size_and_alignment(self):
        for change in ({"complete_file": False}, {"total_bytes": self.index.total_bytes - 2}, {"payload_offset": 10848}):
            with self.subTest(change=change), self.assertRaises(ContainerError):
                validate_index(replace(self.index, **change))


if __name__ == "__main__":
    unittest.main()
