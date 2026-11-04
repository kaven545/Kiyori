"""QAIRT entrypoint must load ONNX's real version module without altering vendor code."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


ENTRYPOINT = Path(__file__).resolve().parents[2] / "tools/local_image_generation/qnn/sdk_onnx_converter.py"


class QnnSdkConverterTest(unittest.TestCase):
    def test_loads_version_module_and_preserves_vendor_arguments(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "onnx"
            package.mkdir()
            (package / "__init__.py").write_text("", encoding="utf-8")
            (package / "version.py").write_text('version = "test-version"\n', encoding="utf-8")
            converter = root / "qnn-onnx-converter"
            source = (
                "import json, onnx, sys\n"
                'assert onnx.version.version == "test-version"\n'
                "print(json.dumps(sys.argv))\n"
            )
            converter.write_text(source, encoding="utf-8")
            arguments = ["--input_network", str(root / "input with spaces.onnx"), "--preserve_io"]
            result = subprocess.run(
                [sys.executable, "-B", str(ENTRYPOINT), str(converter), *arguments],
                env={**os.environ, "PYTHONPATH": str(root)}, capture_output=True, text=True, check=True,
            )
            self.assertEqual(json.loads(result.stdout), [str(converter.resolve()), *arguments])
            self.assertEqual(converter.read_text(encoding="utf-8"), source)

    def test_rejects_unexpected_script_before_executing_it(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            script = root / "unexpected-converter.py"
            script.write_text('raise AssertionError("must not execute")\n', encoding="utf-8")
            result = subprocess.run(
                [sys.executable, "-B", str(ENTRYPOINT), str(script)], capture_output=True, text=True,
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("Expected the audited QAIRT", result.stderr)
            self.assertNotIn("AssertionError: must not execute", result.stderr)
