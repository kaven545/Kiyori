"""真实 C++ 图片标签边界回归，沿用 PR Check 的 ci/test 自动发现入口。"""

from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class ImageLinkXmlTest(unittest.TestCase):
    def test_native_streaming_image_boundaries(self):
        compiler = shutil.which("g++") or shutil.which("clang++") or shutil.which("cl")
        if compiler is None:
            self.skipTest("需要宿主 C++ 编译器；Windows 使用 tools/android/activate.ps1 -HostTests")
        source_root = ROOT / "apps/android/src/main/cpp/streamnative"
        sources = [ROOT / "ci/native/image_link_xml_test.cpp", source_root / "plugins/StreamXmlPlugin.cpp"]
        with tempfile.TemporaryDirectory(prefix="kiyori-image-xml-") as temporary:
            executable = Path(temporary) / "image_link_xml_test.exe"
            if Path(compiler).stem.lower() == "cl":
                command = [compiler, "/nologo", "/std:c++17", "/EHsc", "/utf-8", "/W3", "/WX",
                           f"/I{source_root}", *map(str, sources), f"/Fe:{executable}"]
            else:
                command = [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror",
                           f"-I{source_root}", *map(str, sources), "-o", str(executable)]
            compiled = subprocess.run(command, cwd=temporary, capture_output=True, text=True, timeout=60)
            self.assertEqual(0, compiled.returncode, compiled.stdout + compiled.stderr)
            result = subprocess.run([str(executable)], check=True, capture_output=True, text=True, timeout=10)
            self.assertIn("9 checks passed", result.stdout)
