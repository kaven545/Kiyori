from __future__ import annotations

import subprocess
import tempfile
import unittest
from pathlib import Path

from ci.test.test_cmake_git_source import find_cmake


ROOT = Path(__file__).resolve().parents[2]
CONDITION = "#elif defined(__x86_64__) || defined(__aarch64__) || defined(__riscv)"


class QuickJsHeaderTest(unittest.TestCase):
    def prepare(self, header: str) -> tuple[subprocess.CompletedProcess[str], str, str]:
        cmake = find_cmake()
        if cmake is None:
            self.skipTest("cmake is not available")
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "quickjs.h").write_text(header, encoding="utf-8")
            helper = (ROOT / "libraries/quickjs/src/main/cpp/prepare_quickjs_header.cmake").as_posix()
            script = root / "prepare.cmake"
            script.write_text(
                f'include("{helper}")\nkiyori_prepare_quickjs_header("{root.as_posix()}" "{root.as_posix()}/generated")\n',
                encoding="utf-8",
            )
            result = subprocess.run([cmake, "-P", str(script)], capture_output=True, text=True)
            generated = root / "generated/quickjs.h"
            wrapper = root / "generated/kiyori_quickjs.h"
            self.assertEqual((root / "quickjs.h").read_text(encoding="utf-8"), header)
            return result, generated.read_text(encoding="utf-8") if generated.exists() else "", wrapper.read_text(encoding="utf-8") if wrapper.exists() else ""

    def test_preserves_upstream_but_excludes_android_from_47_bit_values(self) -> None:
        header = f"#if !defined(JS_PTR64)\n#define JS_NAN_BOXING\n{CONDITION}\n#define JS_NAN_BOXING\n#endif\n"
        result, generated, wrapper = self.prepare(header)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("#elif !defined(__ANDROID__) && (defined(__x86_64__)", generated)
        self.assertIn("static_assert(sizeof(JSValue) == 16", wrapper)
        self.assertIn("_Static_assert(sizeof(JSValue) == 16", wrapper)
        self.assertIn('#error "Android QuickJS must preserve all heap pointer bits"', wrapper)

    def test_unknown_or_duplicate_layout_is_rejected(self) -> None:
        for header in ("unknown layout", f"{CONDITION}\n{CONDITION}\n"):
            with self.subTest(header=header):
                result, generated, _ = self.prepare(header)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("QuickJS value representation changed", result.stdout + result.stderr)
                self.assertEqual(generated, "")


if __name__ == "__main__":
    unittest.main()
