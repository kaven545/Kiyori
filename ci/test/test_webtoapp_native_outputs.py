"""Check the native task and registration blocks independently of other build adapters."""
import importlib.util
from pathlib import Path
import re
import sys
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
MODULE = Path("libraries/webtoapp")
TASK = Path("buildSrc/src/main/kotlin/com/kiyori/buildlogic/tasks/SyncNativeExecutableJniLibsTask.kt")


def load_tool(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "tools/webtoapp" / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


with patch.dict(sys.modules, {"integration": load_tool("integration")}):
    adapter = load_tool("configure_build")


class WebToAppNativeOutputsTest(unittest.TestCase):
    def test_native_task_and_both_module_bindings_are_reproducible(self):
        outputs = {}

        def collect(path, source):
            relative = path.relative_to(ROOT)
            self.assertNotIn(relative, outputs)
            outputs[relative] = source

        with patch.object(adapter, "write", side_effect=collect):
            adapter.configure()
        self.assertEqual((ROOT / TASK).read_bytes(), outputs[TASK].encode("utf-8"))
        self.assertNotIn("deleteRecursively", outputs[TASK])
        self.assertNotIn("overwrite = true", outputs[TASK])
        for relative, selection in (
            (MODULE / "build.gradle.kts", 'abiFilters += "arm64-v8a"'),
            (MODULE / "shell/build.gradle.kts",
             'abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")'),
        ):
            with self.subTest(module=relative):
                actual = (ROOT / relative).read_text(encoding="utf-8")
                self.assertIn(selection, actual)
                self.assertIn(selection, outputs[relative])
                pattern = r"^val nativeExecutableAbis = android\.defaultConfig\.ndk\.abiFilters\.toSet\(\)\nandroidComponents \{[\s\S]*?^}"
                blocks = re.findall(pattern, actual, re.MULTILINE)
                self.assertEqual(1, len(blocks))
                self.assertEqual(blocks, re.findall(pattern, outputs[relative], re.MULTILINE))
                for target in ("node_launcher", "go_exec_loader"):
                    self.assertIn(
                        'expectedAbis.set(nativeExecutableAbis)\n'
                        f'            executableName.set("{target}")\n'
                        f'            packagedLibraryName.set("lib{target}.so")',
                        blocks[0],
                    )
                self.assertEqual(2, blocks[0].count("dependsOn(nativeBuildTaskName)"))
                self.assertEqual(2, blocks[0].count("SyncNativeExecutableJniLibsTask::outputDir"))

    def test_registration_drift_fails_instead_of_guessing_the_producer(self):
        shell = (adapter.UPSTREAM / "shell/build.gradle.kts").read_text(encoding="utf-8")
        marker = '            executableName.set("go_exec_loader")'
        for altered in (shell.replace(marker, ""), shell + "\n" + marker):
            with self.assertRaisesRegex(ValueError, "go_exec_loader"):
                adapter.native_executable_wiring(altered)


if __name__ == "__main__":
    unittest.main()
