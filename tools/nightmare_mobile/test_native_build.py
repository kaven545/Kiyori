import tempfile
from pathlib import Path
import unittest
import re
from unittest.mock import patch

import native_build


class NativeBuildTest(unittest.TestCase):
    def test_existing_poisoned_archive_is_rejected_without_download(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "quickjs-v0.16.2.tar.gz").write_bytes(b"poisoned")
            with patch.object(native_build, "INPUTS", root), patch.object(native_build.urllib.request, "urlopen") as download:
                with self.assertRaisesRegex(ValueError, "QuickJS archive digest differs"):
                    native_build.prepare()
                download.assert_not_called()

    def test_source_generation_cannot_write_outside_build(self):
        with tempfile.TemporaryDirectory() as temp:
            with self.assertRaisesRegex(ValueError, "inside repository build"):
                native_build.stage(Path(temp))

    def test_original_jni_reflection_classes_are_kept(self):
        source = native_build.MODULE / "upstream/app/src/main/cpp"
        rules = (native_build.MODULE / "consumer-rules.pro").read_text(encoding="utf-8")
        names = set().union(*(set(re.findall(r'FindClass\(env, "(com/abrah/[^\"]+)"', p.read_text(encoding="utf-8"))) for p in source.glob("*.c")))
        self.assertTrue(names)
        for name in names:
            self.assertIn("-keep class " + name.replace("/", ".") + " { *; }", rules)


if __name__ == "__main__":
    unittest.main()
