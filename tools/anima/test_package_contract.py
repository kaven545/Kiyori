from __future__ import annotations

import copy
import json
import unittest

from anima_toolchain import ContractError, HERE
from model_recipe import turbo_sources
from package_contract import ENGINE, GENERATION, LICENSE_NAME, TARGET, file_bounds, license_name, package_identity, validate_manifest
from verify_tokenizer_corpus import compare


def manifest():
    files = [{"path": name, "bytes": bounds[0], "sha256": "0" * 64} for name, bounds in file_bounds().items()]
    return {"format": "kiyori.anima.package", "schema_version": 1, "engine": ENGINE,
        "model_id": "anima-turbo11-mt6991-hostqk-512-r1", "title": "Anima Turbo v1.1 · W8A16 · 512×512", "target": copy.deepcopy(TARGET), "generation": copy.deepcopy(GENERATION),
        "sources": turbo_sources(json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))), "license": LICENSE_NAME,
        "verification": {"state": "experimental", "device_executed": False, "quality_accepted": False,
            "evidence_sha256": {name: "1" * 64 for name in ("dit", "qwen", "adapter", "vae", "tokenizers")}},
        "files": files, "total_bytes": sum(row["bytes"] for row in files)}


class PackageContractTest(unittest.TestCase):
    def test_repaired_package_has_independent_revision_and_archive_identity(self):
        value = manifest()
        model_id, title, archive = package_identity(value["sources"], 2)
        self.assertTrue(model_id.endswith("-r2"))
        self.assertTrue(archive.endswith("-r2.anima.zip"))
        self.assertNotEqual(model_id, value["model_id"])
        value.update(model_id=model_id, title=title)
        validate_manifest(value)
        value["model_id"] = model_id.replace("-r2", "-r3")
        with self.assertRaises(ContractError):
            validate_manifest(value)
        for revision in (0, 3, True):
            with self.assertRaises(ContractError):
                package_identity(value["sources"], revision)

    def test_base_lora_cannot_be_mislabeled_as_complete_turbo(self):
        value = manifest()
        lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
        value["sources"] = {"base": lock["models"]["base"], "turbo_lora": lock["models"]["turbo_lora"], "source_verified": True}
        with self.assertRaisesRegex(ContractError, "label differs"):
            validate_manifest(value)
        value["model_id"], value["title"], archive = package_identity(value["sources"])
        with self.assertRaisesRegex(ContractError, "license differs"):
            validate_manifest(value)
        value["license"] = license_name(value["sources"])
        with self.assertRaisesRegex(ContractError, "file coverage"):
            validate_manifest(value)
        value["files"] = [{"path": name, "bytes": bounds[0], "sha256": "0" * 64}
                          for name, bounds in file_bounds(value["sources"]).items()]
        value["total_bytes"] = sum(row["bytes"] for row in value["files"])
        validate_manifest(value)
        self.assertEqual(len(value["files"]), 217)
        self.assertIn("turbolora02", archive)
        value["title"] = "Anima Turbo v1.1 · W8A16 · 512×512"
        with self.assertRaises(ContractError):
            validate_manifest(value)

    def test_closed_coverage_and_exact_fixed_contract(self):
        value = manifest()
        self.assertEqual(len(value["files"]), 215)
        validate_manifest(value)

    def test_paths_duplicates_missing_extra_and_sizes_rejected(self):
        for bad in ("../outside", "/absolute", "dit/../outer.bin", "dit\\outer.bin", "dit/OUTER.bin", "", "extra.file"):
            value = manifest()
            value["files"][0]["path"] = bad
            with self.subTest(path=bad), self.assertRaises(ContractError):
                validate_manifest(value)
        for kind in ("duplicate", "missing", "extra", "negative", "bool", "hash", "extent", "total"):
            value = manifest()
            if kind == "duplicate": value["files"][1] = value["files"][0].copy()
            elif kind == "missing": value["files"].pop()
            elif kind == "extra": value["files"].append(value["files"][0].copy())
            elif kind == "negative": value["files"][0]["bytes"] = -1
            elif kind == "bool": value["files"][0]["bytes"] = True
            elif kind == "hash": value["files"][0]["sha256"] = "g" * 64
            elif kind == "extent": value["files"][0]["bytes"] += 1
            else: value["total_bytes"] += 1
            with self.subTest(kind=kind), self.assertRaises(ContractError):
                validate_manifest(value)

    def test_metadata_cannot_promote_experimental_or_change_execution(self):
        for kind in ("soc", "compiler", "cfg", "float", "steps", "schema", "engine", "id", "device", "quality", "source", "unknown"):
            value = manifest()
            if kind == "soc": value["target"]["soc"] = "mt6993"
            elif kind == "compiler": value["target"]["compiler_version"] = "9.0.0"
            elif kind == "cfg": value["generation"]["cfg"] = True
            elif kind == "float": value["generation"]["height"] = 512.0
            elif kind == "steps": value["generation"]["steps"] = [4]
            elif kind == "schema": value["schema_version"] = True
            elif kind == "engine": value["engine"] = "other"
            elif kind == "id": value["model_id"] = "../escape"
            elif kind == "device": value["verification"]["device_executed"] = True
            elif kind == "quality": value["verification"]["quality_accepted"] = True
            elif kind == "source": value["sources"]["checkpoint"]["sha256"] = "f" * 64
            else: value["unknown"] = 1
            with self.subTest(kind=kind), self.assertRaises(ContractError):
                validate_manifest(value)

    def test_tokenizer_comparison_uses_fp32_bits_and_rejection_identity(self):
        expected = [{"index": 0, "qwenIds": [2], "t5Ids": [3, 1], "t5Weights": [1.100000023841858, 1.0]},
                    {"index": 1, "error": "ANIMA_PROMPT_INVALID"}]
        actual = [{"index": 0, "tokens": {"qwenIds": [2], "t5Ids": [3, 1], "t5Weights": [1.1, 1]}}, expected[1].copy()]
        self.assertEqual(compare(expected, actual), (1, 1))
        for kind in ("ids", "weight", "error", "index", "missing"):
            changed = copy.deepcopy(actual)
            if kind == "ids": changed[0]["tokens"]["qwenIds"] = [3]
            elif kind == "weight": changed[0]["tokens"]["t5Weights"][0] = 1.1001
            elif kind == "error": changed[1]["error"] = "other"
            elif kind == "index": changed[0]["index"] = 1
            else: changed.pop()
            with self.subTest(kind=kind), self.assertRaises(ContractError):
                compare(expected, changed)


if __name__ == "__main__":
    unittest.main()
