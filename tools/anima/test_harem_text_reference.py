"""固定 CPU 参考环境中的真实边界测试；不需要完整权重。"""

from pathlib import Path
import tempfile
import unittest

import torch

from anima_toolchain import ContractError
from harem_text_reference import HaremWeights, context_256, validate_ids
from qwen_reference import qwen_auxiliary


class HaremTextReferenceTest(unittest.TestCase):
    def test_context_weighting_and_zero_padding(self):
        output = torch.arange(3 * 1024, dtype=torch.float32).reshape(1, 3, 1024)
        ids = torch.tensor([[10, 20, 1]])
        weights = torch.tensor([[[1.5], [-0.5], [1.0]]])
        context = context_256(output, ids, weights)
        self.assertEqual(tuple(context.shape), (1, 256, 1024))
        torch.testing.assert_close(context[:, :3], output * weights, rtol=0, atol=0)
        self.assertEqual(int(context[:, 3:].count_nonzero()), 0)
        full_ids = torch.full((1, 256), 10, dtype=torch.int64)
        full_ids[0, -1] = 1
        full = torch.ones(1, 256, 1024)
        torch.testing.assert_close(context_256(full, full_ids, torch.ones(1, 256, 1)), full)

    def test_context_rejects_bad_shapes_eos_nonfinite_and_overflow(self):
        valid = (torch.ones(1, 2, 1024), torch.tensor([[10, 1]]), torch.ones(1, 2, 1))
        for output, ids, weights in (
            (torch.ones(1, 257, 1024), torch.ones(1, 257, dtype=torch.int64), torch.ones(1, 257, 1)),
            (valid[0], torch.tensor([[10, 20]]), valid[2]),
            (valid[0], valid[1], torch.zeros(1, 2, 1)),
            (valid[0].half(), valid[1], valid[2]),
            (valid[0], valid[1], torch.ones(1, 1, 1)),
            (valid[0] * float("inf"), valid[1], valid[2]),
            (valid[0], valid[1], torch.tensor([[[float("nan")], [1.0]]])),
            (valid[0] * 3e38, valid[1], torch.tensor([[[2.0], [1.0]]])),
        ):
            with self.subTest(shape=tuple(output.shape)), self.assertRaises(ContractError):
                context_256(output, ids, weights)

    def test_token_contract_and_qwen_padding(self):
        for ids in (torch.tensor([1]), torch.empty(1, 0, dtype=torch.int64), torch.tensor([[32128]]),
                    torch.tensor([[-1]]), torch.ones(2, 1, dtype=torch.int64), torch.ones(1, 257, dtype=torch.int64),
                    torch.tensor([[1.0]])):
            with self.subTest(shape=tuple(ids.shape)), self.assertRaises(ContractError):
                validate_ids(ids, 32128, 256)
        with self.assertRaises(ContractError):
            qwen_auxiliary(torch.tensor([[151643]]))

    def test_wrong_file_size_rejected_before_tensor_read(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "text.bin"
            path.write_bytes(b"ATXW" + bytes(64))
            with self.assertRaisesRegex(ContractError, "size"):
                HaremWeights(path)


if __name__ == "__main__":
    unittest.main()
