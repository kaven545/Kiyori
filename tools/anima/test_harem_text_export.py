"""文本导出消费者拒绝过期生产者、混合夹具和越界文件名；无需模型或Torch。"""

import json
from pathlib import Path
import tempfile
import unittest

from anima_toolchain import ContractError, HERE, sha256
from export_harem_text import REFERENCE_SOURCES, VERSIONS, reference_inputs
from harem_text_contract import TEXT_SOURCE


class HaremTextExportTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.fixture = self.root / "condition-00.pt"
        self.fixture.write_bytes(b"opaque fixture identity; loading is a separate numerical check")
        self.report = {"status": "harem_text_fp32_cpu_verified", "text_source": TEXT_SOURCE,
                       "tensor_count": 428, "context_shape": [1, 256, 1024], "torch_version": VERSIONS["torch"],
                       "cases": [{}], "source_sha256": {name: sha256(HERE / name) for name in REFERENCE_SOURCES},
                       "artifacts": {self.fixture.name: {"size": self.fixture.stat().st_size, "sha256": sha256(self.fixture)}}}

    def write(self):
        (self.root / "report.json").write_text(json.dumps(self.report), encoding="utf-8")

    def test_identity_snapshot_and_changed_fixture(self):
        self.write()
        _, inputs = reference_inputs(self.root)
        self.assertEqual(set(inputs), {str(self.fixture.resolve()), str((self.root / "report.json").resolve())})
        self.fixture.write_bytes(b"changed")
        with self.assertRaisesRegex(ContractError, "fixture identity"):
            reference_inputs(self.root)

    def test_old_producer_and_wrong_storage_rejected(self):
        for field, value in (("torch_version", "2.9.1+cu130"), ("text_source", {**TEXT_SOURCE, "storage": "bf16"}),
                             ("source_sha256", {**self.report["source_sha256"], "harem_containers.py": "0" * 64}),
                             ("source_sha256", {}), ("context_shape", [1, 512, 1024])):
            old = self.report[field]
            self.report[field] = value
            self.write()
            with self.subTest(field=field), self.assertRaisesRegex(ContractError, "reference identity"):
                reference_inputs(self.root)
            self.report[field] = old

    def test_unexpected_fixture_names_rejected_before_read(self):
        entry = self.report["artifacts"][self.fixture.name]
        for name in ("../condition-00.pt", "condition-01.pt", "/condition-00.pt", "condition-00.pt/child"):
            self.report["artifacts"] = {name: entry}
            self.write()
            with self.subTest(name=name), self.assertRaisesRegex(ContractError, "reference identity"):
                reference_inputs(self.root)


if __name__ == "__main__":
    unittest.main()
