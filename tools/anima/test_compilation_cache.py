from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest

from anima_toolchain import ContractError, sha256
from export_calibrated_dit import CompilationCache, artifact
from split_attention import SplitAttentionBlockPlan
from test_neuron_graph import small_block


class CompilationCacheTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        self.cache_root = self.root / "cache"
        self.directory = self.cache_root / "block-00"
        self.directory.mkdir(parents=True)
        (self.cache_root / "calibration.json").write_bytes(b"frozen calibration")
        (self.cache_root / "source-lock.json").write_bytes(b"source lock")
        module, inputs = small_block(7)
        self.plan = SplitAttentionBlockPlan(module, inputs)
        host = self.directory / "host-weights.bin"
        records = self.plan.write_host_weights(host)
        self.host = {**artifact(host), "tensors": records}
        self.block = {"index": 0, "directory": "block-00", "host_weights": self.host,
            "boundary": self.plan.boundary_report(), "linear_quantization": {},
            "observed_fp16_range_audit": {}, "branches": {}}
        for name, graph in self.plan.graphs.items():
            source = self.directory / name
            source.mkdir()
            graph.write(source)
            (source / "block.dla").write_bytes(b"synthetic DLA for cache validation only")
            (source / "compile_graph").write_bytes(b"synthetic compiler identity")
            native = {"status": "compiled", "all_operations_supported": True,
                "operation_count": len(graph.operations), "fp16_relaxation": False,
                "neuron_version": "8.2.30", "dla_bytes": (source / "block.dla").stat().st_size}
            self.write(source / "native.json", native)
            self.block["branches"][name] = {"directory": name, "operation_count": len(graph.operations),
                "inputs": [graph.operands[i] for i in graph.inputs], "outputs": [graph.operands[i] for i in graph.outputs],
                "artifacts": [artifact(source / file) for file in ("graph.bin", "constants.bin", "graph.json")],
                "compilation": {"native": native, "artifact": artifact(source / "block.dla"), "commands": {}}}
        self.program_hash = sha256(self.directory / "self_attn.pre/compile_graph")
        self.save()

    def tearDown(self):
        self.temporary.cleanup()

    @staticmethod
    def write(path, value):
        path.write_text(json.dumps(value), encoding="utf-8")

    def save(self):
        self.write(self.directory / "report.json", self.block)
        self.write(self.cache_root / "progress.json", [self.block])

    def cache(self, program_hash=None):
        return CompilationCache(self.cache_root, b"frozen calibration", b"source lock", program_hash or self.program_hash, False)

    def fresh(self):
        destination = self.root / "fresh"
        destination.mkdir()
        self.plan.graphs["self_attn.pre"].write(destination)
        return destination

    def test_validated_copy_preserves_dla_and_compiler_identity(self):
        cache = self.cache()
        cache.validate_block(0, self.host, self.plan.boundary_report(), {}, {})
        destination = self.fresh()
        result = cache.adopt(0, "self_attn.pre", self.plan.graphs["self_attn.pre"], destination)
        self.assertEqual(artifact(destination / "block.dla"), result["artifact"])
        self.assertEqual(sha256(destination / "compile_graph"), self.program_hash)
        self.assertEqual(result["reused_from"]["compiler_sha256"], self.program_hash)

    def test_tampered_dla_is_not_recompiled_or_accepted(self):
        cache = self.cache()
        (self.directory / "self_attn.pre/block.dla").write_bytes(b"tampered")
        destination = self.fresh()
        with self.assertRaises(ContractError):
            cache.adopt(0, "self_attn.pre", self.plan.graphs["self_attn.pre"], destination)
        self.assertFalse((destination / "block.dla").exists())

    def test_different_regenerated_source_or_compiler_is_rejected(self):
        destination = self.fresh()
        with self.assertRaises(ContractError):
            self.cache("0" * 64).adopt(0, "self_attn.pre", self.plan.graphs["self_attn.pre"], destination)
        (destination / "constants.bin").write_bytes(b"different")
        with self.assertRaises(ContractError):
            self.cache().adopt(0, "self_attn.pre", self.plan.graphs["self_attn.pre"], destination)

    def test_native_query_or_precision_cannot_be_claimed_compiled(self):
        native = self.block["branches"]["self_attn.pre"]["compilation"]["native"]
        native["status"] = "queried"
        self.write(self.directory / "self_attn.pre/native.json", native)
        self.save()
        with self.assertRaises(ContractError):
            self.cache().adopt(0, "self_attn.pre", self.plan.graphs["self_attn.pre"], self.fresh())

    def test_calibration_lock_prefix_and_host_mismatch_are_rejected(self):
        with self.assertRaises(ContractError):
            CompilationCache(self.cache_root, b"different", b"source lock", self.program_hash, False)
        with self.assertRaises(ContractError):
            self.cache().validate_block(0, {}, self.plan.boundary_report(), {}, {})
        self.block["index"] = 1
        self.save()
        with self.assertRaises(ContractError):
            self.cache()


if __name__ == "__main__":
    unittest.main()
