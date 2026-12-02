"""固定 LOK ABI 的真实 C++ 核心与 JNI 边界验证，不冒充真实 LibreOffice 运行。"""
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from unittest import TestCase, skipUnless

ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / "apps/android/src/main/cpp/office"


class OfficeNativeBridgeTest(TestCase):
    def test_reviewed_command_names_match_both_transport_guards(self):
        kotlin = (ROOT / "apps/android/src/main/java/com/kiyori/feature/documents/DocumentOfficeCommand.kt").read_text(encoding="utf-8")
        commands = kotlin.split("val writerCommands:", 1)[1].split("fun textCommit", 1)[0]
        native = (CORE / "office_session.cpp").read_text(encoding="utf-8").split("void Session::postCommand", 1)[1].split("void Session::commitText", 1)[0]
        self.assertEqual(set(re.findall(r'"(\.uno:[A-Za-z]+)"', commands)),
                         set(re.findall(r'name == "(\.uno:[A-Za-z]+)"', native)))

    def test_vendor_headers_match_fixed_office_source_and_license(self):
        manifest = json.loads((CORE / "upstream/manifest.json").read_text(encoding="utf-8"))
        lock = json.loads((ROOT / "tools/office_native_build/source_lock.json").read_text(encoding="utf-8"))
        self.assertEqual(lock["commit"], manifest["commit"])
        self.assertEqual("MPL-2.0", manifest["license"])
        self.assertEqual({"LibreOfficeKit.h", "LibreOfficeKitTypes.h", "LibreOfficeKitEnums.h", "COPYING.MPL"},
                         {entry["path"] for entry in manifest["files"]})
        for entry in manifest["files"]:
            with self.subTest(path=entry["path"]):
                self.assertEqual(entry["sha256"], hashlib.sha256((CORE / "upstream" / entry["path"]).read_bytes()).hexdigest())
        self.assertEqual((CORE / "upstream/COPYING.MPL").read_bytes(),
                         (ROOT / 'apps/android/src/main/assets/licenses/libreofficekit.MPL-2.0.txt').read_bytes())

    @skipUnless(sys.platform.startswith("linux") and shutil.which("g++") or os.environ.get("KIYORI_OFFICE_TEST_WSL"),
                "需要 Linux g++ 或显式 KIYORI_OFFICE_TEST_WSL")
    def test_compiled_native_session_against_real_c_abi(self):
        distribution = os.environ.get("KIYORI_OFFICE_TEST_WSL") if os.name == "nt" else None
        prefix = ["wsl.exe", "--distribution", distribution, "--exec"] if distribution else []

        def run(arguments):
            return subprocess.run(prefix + arguments, capture_output=True, check=True, timeout=60)

        def path(value):
            if not distribution:
                return str(value)
            return run(["wslpath", "-a", str(value)]).stdout.decode().strip()

        with tempfile.TemporaryDirectory(prefix="kiyori-office-native-") as temp:
            executable = path(Path(temp) / "office-session-test")
            run(["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-pthread",
                 "-I", path(CORE), path(CORE / "office_session.cpp"),
                 path(ROOT / "ci/native/office_session_test.cpp"), "-o", executable])
            result = run([executable])
            self.assertIn(b"native office assertions PASS", result.stdout)
            # CI 已安装 JDK。真实 JNI .so + 独立 JVM 验证符号、参数和初始化失败不可重放。
            if distribution:
                javac = run(["which", "javac"]).stdout.decode().strip()
                java_home = str(Path(run(["readlink", "-f", javac]).stdout.decode().strip()).parent.parent).replace("\\", "/")
            else:
                javac = shutil.which("javac")
                self.assertIsNotNone(javac, "Native JNI verification requires the project JDK")
                java_home = str(Path(javac).resolve().parent.parent)
            directory = path(Path(temp))
            include = ["-I", java_home + "/include", "-I", java_home + "/include/linux"]
            bridge = directory + "/libkiyori_office_bridge.so"
            run(["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-pthread", "-fPIC", "-shared",
                 *include, path(CORE / "office_session.cpp"), path(CORE / "office_jni.cpp"),
                 "-Wl,--version-script=" + path(CORE / "office_exports.map"), "-ldl", "-o", bridge])
            run(["g++", "-std=c++17", "-Wall", "-Wextra", "-Werror", "-fPIC", "-shared", *include,
                 "-I", path(CORE),
                 path(ROOT / "ci/native/office_bootstrap_probe.cpp"), "-o", directory + "/liblo-native-code.so"])
            (Path(temp) / "program").mkdir()
            (Path(temp) / "profile").mkdir()
            run([javac, "-encoding", "UTF-8", "-d", directory, path(ROOT / "ci/native/DocumentOfficeNativeBridge.java")])
            for mode in ("resource", "java_exception", "null_api", "short_api", "hook_exception", "success"):
                result = run(["env", "KIYORI_OFFICE_PROBE_MODE=" + mode, java_home + "/bin/java", "-Xcheck:jni", "-cp", directory,
                              "com.ai.assistance.operit.ui.features.documents.DocumentOfficeNativeBridge", bridge, directory, mode])
                self.assertIn(b"JNI boundary assertions PASS", result.stdout)
                self.assertNotIn(b"WARNING", result.stdout + result.stderr)
