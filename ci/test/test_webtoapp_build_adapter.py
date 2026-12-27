"""Check the real WebToApp adapter without regenerating files in the checkout."""
import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
MODULE = Path("libraries/webtoapp")
TASKS = Path("buildSrc/src/main/kotlin/com/kiyori/buildlogic/tasks")
STRINGS_TASK = TASKS / "GenerateShellStringsTask.kt"
SHELL_BUILD = MODULE / "shell/build.gradle.kts"
EXPECTED = {
    MODULE / "build.gradle.kts", SHELL_BUILD, STRINGS_TASK,
    TASKS / "BuildMuslBridgeTask.kt", TASKS / "SyncNativeExecutableJniLibsTask.kt",
}


def load_tool(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "tools/webtoapp" / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


with patch.dict(sys.modules, {"integration": load_tool("integration")}):
    adapter = load_tool("configure_build")


class WebToAppBuildAdapterTest(unittest.TestCase):
    def test_locked_inputs_regenerate_exactly_the_checked_in_outputs(self):
        # Keep the real audit and input roots. Only the five destinations may be written.
        with tempfile.TemporaryDirectory() as directory:
            isolated = Path(directory)
            emitted = set()
            write = adapter.write

            def collect(path, content):
                relative = path.relative_to(isolated)
                self.assertIn(relative, EXPECTED)
                self.assertNotIn(relative, emitted)
                emitted.add(relative)
                write(path, content)

            with patch.multiple(adapter, ROOT=isolated, MODULE=isolated / MODULE, write=collect):
                adapter.configure()
            self.assertEqual(EXPECTED, emitted)
            for relative in sorted(emitted):
                with self.subTest(output=relative):
                    self.assertEqual((ROOT / relative).read_bytes(), (isolated / relative).read_bytes())

    def test_shell_task_uses_injected_execution_and_explicit_interpreter(self):
        task = (ROOT / STRINGS_TASK).read_text(encoding="utf-8")
        # Scan the whole task so moving a project read into a helper cannot satisfy the check.
        self.assertNotRegex(task, r"\b(?:project|rootProject|getProject|getRootProject|ProcessBuilder)\b")
        self.assertNotIn('System.getProperty("os.name")', task)
        self.assertRegex(task, r"@get:Input\s+abstract val pythonExecutable: Property<String>")
        self.assertIn("@Inject constructor(private val exec: ExecOperations)", task)
        self.assertRegex(task, r"commandLine\(\s*pythonExecutable\.get\(\),")
        build = (ROOT / SHELL_BUILD).read_text(encoding="utf-8")
        registration = build.split('tasks.register<GenerateShellStringsTask>("generateShellStrings") {', 1)[1]
        registration = registration.split("\n}", 1)[0]
        self.assertIn('if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python"', registration)
        self.assertIn("pythonExecutable.set(rootProject.layout.projectDirectory.file(interpreter).asFile.absolutePath)", registration)
        self.assertIn("dependsOn(syncShellRuntimeSources)", registration)
        self.assertIn('tasks.named("preBuild") { dependsOn(generateShellStrings) }', build)

    def test_ambiguous_interpreter_injection_site_is_rejected(self):
        shell = (adapter.UPSTREAM / "shell/build.gradle.kts").read_text(encoding="utf-8")
        marker = '    script.set(rootProject.layout.projectDirectory.file("scripts/generate_shell_strings.py"))'
        for changed in (shell.replace(marker, ""), shell + "\n" + marker):
            with self.assertRaisesRegex(ValueError, "shell strings interpreter"):
                adapter.shell_task_registration(changed)


if __name__ == "__main__":
    unittest.main()
