from __future__ import annotations

import argparse
import contextlib
import copy
import io
from pathlib import Path
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from anima_toolchain import ContractError
from model_recipe import add_recipe_arguments, load_recipe, turbo_sources, validate_sampling_sources


class ModelRecipeTest(unittest.TestCase):
    def setUp(self):
        self.lock = {"models": {"base": {"sha256": "base"}, "turbo_lora": {"sha256": "lora"},
                                "turbo": {"sha256": "turbo"}}}

    def args(self, **values):
        return SimpleNamespace(**({"base": None, "turbo": None, "lora": None} | values))

    def test_cli_requires_exactly_one_checkpoint(self):
        parser = argparse.ArgumentParser()
        add_recipe_arguments(parser)
        for arguments in ([], ["--base", "base", "--turbo", "turbo"]):
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                parser.parse_args(arguments)
        self.assertEqual(parser.parse_args(["--turbo", "turbo"]).turbo, Path("turbo"))

    def test_incompatible_recipe_fails_before_reading_models(self):
        with patch("model_recipe.inspect") as base, patch("model_recipe.verify_file") as verify:
            for args in (self.args(), self.args(base=Path("b"), turbo=Path("t")),
                         self.args(turbo=Path("t"), lora=Path("l")), self.args(base=Path("b"))):
                with self.assertRaises(ContractError):
                    load_recipe(args, self.lock, distilled=True)
            base.assert_not_called()
            verify.assert_not_called()

    def test_base_keeps_existing_source_report_and_loader(self):
        report = {"base": self.lock["models"]["base"], "turbo_lora": self.lock["models"]["turbo_lora"]}
        header, pairs = {"tensors": {}}, [{"target": "example"}]
        with patch("model_recipe.inspect", return_value=(report, header, pairs)) as inspect:
            recipe = load_recipe(self.args(base=Path("b"), lora=Path("l")), self.lock, distilled=True)
            inspect.assert_called_once_with(Path("b"), Path("l"), self.lock)
            self.assertIs(recipe.sources, report)
            self.assertIs(recipe.header, header)
            self.assertIs(recipe.pairs, pairs)
            self.assertEqual(recipe.path, Path("b"))

    def test_turbo_verifies_locked_file_and_preserves_original_offsets(self):
        tensors = {f"model.diffusion_model.blocks.{index}.self_attn.q_proj.weight":
                   {"dtype": "BF16", "shape": [2048, 2048], "file_offset": 100 + index * 8}
                   for index in range(28)}
        tensors.update({f"model.diffusion_model.extra_{index}": {"dtype": "BF16", "shape": [1], "file_offset": 2000 + index * 2}
                        for index in range(657)})
        with patch("model_recipe.verify_file") as verify, patch("model_recipe.read_safetensors", return_value={"tensors": tensors}):
            recipe = load_recipe(self.args(turbo=Path("t")), self.lock, distilled=True)
            verify.assert_called_once_with(Path("t"), self.lock["models"]["turbo"])
            self.assertEqual(recipe.header["tensors"]["net.blocks.0.self_attn.q_proj.weight"]["file_offset"], 100)
            self.assertEqual(recipe.sources, turbo_sources(self.lock))
            self.assertEqual(recipe.pairs, [])
        with patch("model_recipe.verify_file", side_effect=ContractError("bad hash")), patch("model_recipe.read_safetensors") as read:
            with self.assertRaises(ContractError):
                load_recipe(self.args(turbo=Path("t")), self.lock)
            read.assert_not_called()

    def test_sampling_and_bundle_source_validator_rejects_cross_recipe_bindings(self):
        base = {"base": self.lock["models"]["base"], "turbo_lora": self.lock["models"]["turbo_lora"]}
        turbo = turbo_sources(self.lock)
        self.assertEqual(validate_sampling_sources(base, self.lock), "anima-base-v1.0+turbo-lora-v0.2")
        self.assertEqual(validate_sampling_sources(turbo, self.lock), "anima-turbo-v1.1")
        for bad in ({**base, "turbo_lora": None}, {**base, "recipe": "anima-turbo-v1.1"},
                    {**turbo, "base": base["base"]}, {**turbo, "turbo_lora": base["turbo_lora"]},
                    {**turbo, "checkpoint": base["base"]}, {**turbo, "source_verified": False},
                    {**turbo, "checkpoint_tensor_count": 684}):
            with self.assertRaises(ContractError):
                validate_sampling_sources(bad, self.lock)
        for bad in (None, [], "turbo"):
            with self.assertRaises(ContractError):
                validate_sampling_sources(bad, self.lock)
        changed_lock = copy.deepcopy(self.lock)
        changed_lock["models"]["turbo"]["sha256"] = "new"
        with self.assertRaises(ContractError):
            validate_sampling_sources(turbo, changed_lock)


if __name__ == "__main__":
    unittest.main()
