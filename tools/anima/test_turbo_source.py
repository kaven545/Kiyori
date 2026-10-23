from __future__ import annotations

import copy
import unittest

from anima_toolchain import ContractError, PROJECTION
from turbo_source import canonicalize_turbo


class TurboSourceTest(unittest.TestCase):
    def fixture(self):
        values = {f"net.blocks.{index}.self_attn.q_proj.weight":
                  {"dtype": "BF16", "shape": [2048, 2048], "file_offset": 100 + index * 8}
                  for index in range(28)}
        base = {"tensors": values}
        turbo = {"path": "unchanged.safetensors", "tensors": {
            "model.diffusion_model." + name[4:]: dict(value) for name, value in values.items()}}
        return turbo, base

    def test_explicit_mapping_preserves_offsets_and_inputs(self):
        turbo, base = self.fixture()
        original = copy.deepcopy(turbo)
        canonical = canonicalize_turbo(turbo, base)
        self.assertEqual(canonical["tensors"], base["tensors"])
        self.assertEqual(canonical["path"], turbo["path"])
        self.assertEqual(turbo, original)
        canonical["tensors"][PROJECTION]["file_offset"] = 999
        self.assertEqual(turbo, original)

    def test_unknown_prefix_and_mixed_names_are_rejected(self):
        turbo, base = self.fixture()
        turbo["tensors"][PROJECTION] = dict(base["tensors"][PROJECTION])
        with self.assertRaises(ContractError):
            canonicalize_turbo(turbo, base)

    def test_missing_extra_shape_and_dtype_changes_are_rejected(self):
        for mutation in ("missing", "extra", "shape", "dtype"):
            turbo, base = self.fixture()
            name = "model.diffusion_model.blocks.0.self_attn.q_proj.weight"
            if mutation == "missing":
                del turbo["tensors"][name]
            elif mutation == "extra":
                turbo["tensors"]["model.diffusion_model.extra.weight"] = dict(turbo["tensors"][name])
            elif mutation == "shape":
                turbo["tensors"][name]["shape"] = [1024, 2048]
            else:
                turbo["tensors"][name]["dtype"] = "F16"
            with self.subTest(mutation=mutation), self.assertRaises(ContractError):
                canonicalize_turbo(turbo, base)


if __name__ == "__main__":
    unittest.main()
