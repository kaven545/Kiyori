import hashlib
import io
import json
import struct
from pathlib import Path
import tempfile
import unittest
import warnings
from unittest.mock import patch
import zipfile

import package_anima


class AnimaPackageTest(unittest.TestCase):
    def bf16_fixture(self, root, bits=0x3F80, dtype="BF16"):
        header = {f"tensor{i}": {"dtype": dtype, "shape": [1], "data_offsets": [i * 2, i * 2 + 2]}
                  for i in range(685)}
        encoded = json.dumps(header).encode()
        source = root / "original.safetensors"
        source.write_bytes(struct.pack("<Q", len(encoded)) + encoded + struct.pack("<H", bits) * 685)
        return source

    def test_bf16_audit_rejects_reencoded_bits_and_nonfinite_weights(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = self.bf16_fixture(root)
            target = root / "dit.safetensors"
            target.write_bytes(source.read_bytes())
            self.assertEqual(0, package_anima.audit_bf16(source, target)["quantized_tensors"])
            target.write_bytes(target.read_bytes()[:-1] + b"\x00")
            with self.assertRaisesRegex(ValueError, "original source bytes"):
                package_anima.audit_bf16(source, target)
            source = self.bf16_fixture(root, bits=0x7F80)
            target.write_bytes(source.read_bytes())
            with self.assertRaisesRegex(ValueError, "Non-finite BF16"):
                package_anima.audit_bf16(source, target)

    def test_bf16_label_cannot_make_other_precision_valid(self):
        with tempfile.TemporaryDirectory() as temp:
            source = self.bf16_fixture(Path(temp), dtype="F16")
            with self.assertRaisesRegex(ValueError, "original BF16 tensors"):
                package_anima.audit_bf16(source, source)

    def test_bf16_profile_keeps_source_and_uses_unquantized_encoder(self):
        original = package_anima.read_lock()
        high = package_anima.read_lock("bf16")
        self.assertEqual(original["files"][0], high["files"][0])
        self.assertEqual(high["files"][0]["bytes"], high["output_bytes"])
        self.assertIn(".f16.gguf", high["files"][1]["path"])
        self.assertNotEqual(original["files"][1]["sha256"], high["files"][1]["sha256"])

    def test_user_baseline_keeps_bf16_identity_resolution_and_steps(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for kind in ("text", "image"):
                flow = {"format": 1, "requires": [], "nodes": [{"type": "animadit.sample", "params": {
                    "model": package_anima.BF16_MODEL_ID, "width": "2048", "height": "1152", "steps": "8",
                    "cfg": "1.0", "scheduler": "euler", "seed": "0", "denoise": "0.65",
                }, "inputs": {"image": "image"} if kind == "image" else {}}]}
                (root / f"anima-2048x1152-8step-{kind}-to-image.workflow.json").write_text(json.dumps(flow), encoding="utf-8")
            self.assertEqual(2, len(package_anima.verify_workflows(root, package_anima.BF16_MODEL_ID, baseline=True)))
            file = root / "anima-2048x1152-8step-text-to-image.workflow.json"
            flow = json.loads(file.read_text(encoding="utf-8"))
            for key, wrong in (("model", package_anima.MODEL_ID), ("height", "2048"), ("steps", "10")):
                with self.subTest(key=key):
                    edited = json.loads(json.dumps(flow))
                    edited["nodes"][0]["params"][key] = wrong
                    file.write_text(json.dumps(edited), encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, "2048 generation contract"):
                        package_anima.verify_workflows(root, package_anima.BF16_MODEL_ID, baseline=True)

    def test_poisoned_cached_input_never_downloads_or_overwrites(self):
        with tempfile.TemporaryDirectory() as temp:
            dest = Path(temp) / "llm.gguf"
            dest.write_bytes(b"broken")
            expected = {"bytes": 6, "sha256": hashlib.sha256(b"correct").hexdigest()}
            with patch.object(package_anima.urllib.request, "urlopen") as request:
                with self.assertRaisesRegex(ValueError, "integrity mismatch"):
                    package_anima.download(expected, dest)
                request.assert_not_called()
            self.assertEqual(b"broken", dest.read_bytes())

    def test_downloaded_html_or_truncated_weight_is_never_published(self):
        item = {"repo": "test/model", "revision": "a" * 40, "path": "weight.gguf", "bytes": 12,
                "sha256": hashlib.sha256(b"model-weight").hexdigest()}
        with tempfile.TemporaryDirectory() as temp:
            dest = Path(temp) / "llm.gguf"
            with patch.object(package_anima.urllib.request, "urlopen", return_value=io.BytesIO(b"<html>")):
                with self.assertRaisesRegex(ValueError, "integrity mismatch"):
                    package_anima.download(item, dest)
            self.assertFalse(dest.exists())

    def test_oversized_response_cannot_become_a_model(self):
        item = {"repo": "test/model", "revision": "a" * 40, "path": "weight.gguf", "bytes": 3,
                "sha256": hashlib.sha256(b"abc").hexdigest()}
        with tempfile.TemporaryDirectory() as temp:
            dest = Path(temp) / "llm.gguf"
            with patch.object(package_anima.urllib.request, "urlopen", return_value=io.BytesIO(b"abcdef")):
                with self.assertRaisesRegex(ValueError, "Oversized response"):
                    package_anima.download(item, dest)
            self.assertFalse(dest.exists())

    def test_importer_flattening_cannot_hide_nested_or_duplicate_components(self):
        for names in (["model/dit.gguf"], ["../dit.gguf"], ["dit.gguf", "dit.gguf"]):
            with self.subTest(names=names), tempfile.TemporaryDirectory() as temp:
                path = Path(temp) / "package.zip"
                with warnings.catch_warnings(record=True) as observed:
                    warnings.simplefilter("always")
                    with zipfile.ZipFile(path, "w") as archive:
                        for name in names:
                            archive.writestr(name, b"x")
                self.assertEqual(len(names) != len(set(names)), bool(observed))
                with self.assertRaisesRegex(ValueError, "unique root-level"):
                    package_anima.verify_package(path)

    def test_workflow_cannot_silently_lower_the_requested_canvas(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for kind in ("text", "image"):
                flow = {"format": 1, "requires": [], "nodes": [{"type": "animadit.sample", "params": {
                    "model": package_anima.MODEL_ID, "width": "2048", "height": "2048", "steps": "10",
                    "cfg": "1.0", "scheduler": "euler", "seed": "0", "denoise": "0.65",
                }, "inputs": {"image": "image"} if kind == "image" else {}}]}
                (root / f"anima-2048-{kind}-to-image.workflow.json").write_text(json.dumps(flow), encoding="utf-8")
            self.assertEqual(2, len(package_anima.verify_workflows(root)))
            file = root / "anima-2048-text-to-image.workflow.json"
            flow = json.loads(file.read_text(encoding="utf-8"))
            flow["nodes"][0]["params"]["width"] = "1024"
            file.write_text(json.dumps(flow), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "2048 generation contract"):
                package_anima.verify_workflows(root)


if __name__ == "__main__":
    unittest.main()
