"""Exercise the Windows launcher in fresh processes, using the actual pinned JVM."""
from pathlib import Path
import base64
import json
import os
import shutil
import subprocess
import tempfile
import unittest
import zipfile


REPOSITORY = Path(__file__).resolve().parents[2]
POWERSHELL = Path(os.environ.get("SystemRoot", "C:/Windows")) / "System32/WindowsPowerShell/v1.0/powershell.exe"


@unittest.skipUnless(os.name == "nt", "Windows Gradle launcher")
class GradleJdkSelectionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.contract = json.loads((REPOSITORY / "toolchains.json").read_text(encoding="utf-8"))
        cls.environment_root = Path(os.environ.get("KIYORI_ENVIRONMENT_ROOT", "D:/01_Environment"))
        cls.java = cls.environment_root / "Toolchains/Java" / cls.contract["jdk"]["directory"]
        if not (cls.java / "bin/javac.exe").is_file():
            raise unittest.SkipTest("Install the pinned managed JDK to run launcher integration tests")
        cls.compilation = tempfile.TemporaryDirectory(prefix="kiyori jdk classes ")
        cls.addClassCleanup(cls.compilation.cleanup)
        classes = Path(cls.compilation.name)
        source = classes / "GradleWrapperMain.java"
        source.write_text('''package org.gradle.wrapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
public class GradleWrapperMain {
    public static void main(String[] args) {
        System.out.println("JDK=" + System.getProperty("java.runtime.version"));
        System.out.println("HOME=" + System.getenv("JAVA_HOME"));
        System.out.println("PATH_HEAD=" + System.getenv("PATH").split(";", 2)[0]);
        for (String arg : args) {
            System.out.println("ARG=" + Base64.getEncoder().encodeToString(arg.getBytes(StandardCharsets.UTF_8)));
            if (arg.equals("--fail")) System.exit(7);
        }
    }
}
''', encoding="utf-8")
        subprocess.run([str(cls.java / "bin/javac.exe"), "-d", str(classes), str(source)], check=True, capture_output=True)
        cls.bytecode = (classes / "org/gradle/wrapper/GradleWrapperMain.class").read_bytes()

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="kiyori jdk launcher ")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.selector = self.root / "tools/cross_platform/select_gradle_jdk.ps1"
        self.selector.parent.mkdir(parents=True)
        shutil.copyfile(REPOSITORY / "tools/cross_platform/select_gradle_jdk.ps1", self.selector)
        shutil.copyfile(REPOSITORY / "gradlew.bat", self.root / "gradlew.bat")
        (self.root / "toolchains.json").write_text(json.dumps(self.contract), encoding="utf-8")
        wrapper = self.root / "gradle/wrapper/gradle-wrapper.jar"
        wrapper.parent.mkdir(parents=True)
        with zipfile.ZipFile(wrapper, "w") as archive:
            archive.writestr("org/gradle/wrapper/GradleWrapperMain.class", self.bytecode)
        self.cwd = self.root / "another working directory"
        self.cwd.mkdir()
        self.env = {**os.environ, "JAVA_HOME": str(self.root / "stale jdk"),
                    "KIYORI_ENVIRONMENT_ROOT": str(self.environment_root)}

    def select(self, *extra):
        return subprocess.run([str(POWERSHELL), "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                               "-File", str(self.selector), *extra], env=self.env, cwd=self.cwd,
                              capture_output=True, text=True, timeout=30)

    def launch(self, arguments=""):
        # cmd's outer quotes preserve a batch path containing spaces. The real
        # wrapper and JVM run; only the Gradle jar is an argument/environment probe.
        command = f'""{self.root / "gradlew.bat"}" {arguments}"'
        return subprocess.run('cmd.exe /d /s /c ' + command, env=self.env, cwd=self.cwd,
                              capture_output=True, text=True, timeout=30)

    def test_missing_and_stale_java_home_select_pinned_jvm(self):
        for home in ("", self.env["JAVA_HOME"], '"' + str(self.environment_root / "Toolchains/Java/current") + '"'):
            with self.subTest(home=home):
                self.env["JAVA_HOME"] = home
                result = self.launch()
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertIn("JDK=" + self.contract["jdk"]["version"], result.stdout)
                self.assertIn("HOME=" + str(self.java), result.stdout)
                self.assertIn("PATH_HEAD=" + str(self.java / "bin"), result.stdout)

    def test_exact_explicit_jdk_does_not_require_managed_installation(self):
        self.env["JAVA_HOME"] = '"' + str(self.java) + '"'
        self.env["KIYORI_ENVIRONMENT_ROOT"] = str(self.root / "missing environment")
        result = self.select()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), str(self.java))

    def test_managed_activation_requires_managed_jdk(self):
        self.env["JAVA_HOME"] = str(self.java)
        result = self.select("-ManagedOnly", "-EnvironmentRoot", str(self.root / "missing environment"))
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(result.stdout, "")

    def test_missing_pinned_jdk_does_not_use_java_on_path(self):
        self.env["KIYORI_ENVIRONMENT_ROOT"] = str(self.root / "missing environment")
        self.env["PATH"] = str(self.java / "bin") + ";" + self.env["PATH"]
        result = self.launch()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Pinned JDK", result.stderr)
        self.assertNotIn("JDK=", result.stdout)

    def test_runtime_build_must_match_contract(self):
        altered = json.loads(json.dumps(self.contract))
        altered["jdk"]["version"] += ".999"
        (self.root / "toolchains.json").write_text(json.dumps(altered), encoding="utf-8")
        self.env["JAVA_HOME"] = str(self.java)
        result = self.select()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("mismatched", result.stderr)
        self.assertEqual(result.stdout, "")

    def test_missing_contract_or_selector_fails_before_java(self):
        for path in (self.root / "toolchains.json", self.selector):
            with self.subTest(path=path):
                original = path.read_bytes()
                path.unlink()
                try:
                    result = self.launch()
                    self.assertNotEqual(result.returncode, 0)
                    self.assertNotIn("JDK=", result.stdout)
                finally:
                    path.write_bytes(original)

    def test_arguments_with_spaces_and_metacharacters_are_preserved(self):
        result = self.launch(':app:assembleDebug "-Pmessage=hello & world" "-Ppath=C:\\space dir\\file" --console=plain')
        self.assertEqual(result.returncode, 0, result.stderr)
        arguments = [base64.b64decode(line[4:]).decode() for line in result.stdout.splitlines() if line.startswith("ARG=")]
        self.assertEqual(arguments, [":app:assembleDebug", "-Pmessage=hello & world", "-Ppath=C:\\space dir\\file", "--console=plain"])

    def test_gradle_failure_remains_nonzero(self):
        result = self.launch("--fail")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("JDK=", result.stdout)

    def test_wrapper_does_not_change_calling_process_java_home(self):
        probe = self.root / "caller.cmd"
        probe.write_text(f'@echo off\ncall "{self.root / "gradlew.bat"}"\n'
                         'if errorlevel 1 exit /b 1\necho AFTER_HOME=%JAVA_HOME%\n', encoding="utf-8")
        result = subprocess.run(f'cmd.exe /d /s /c ""{probe}""', env=self.env, cwd=self.cwd,
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("AFTER_HOME=" + self.env["JAVA_HOME"], result.stdout)


if __name__ == "__main__":
    unittest.main()
