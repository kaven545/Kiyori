from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import integration as subject


class IntegrationTest(unittest.TestCase):
    def test_actual_pristine_tree_and_all_production_sources_are_locked(self):
        lock = subject.audit()
        self.assertEqual(lock["revision"], subject.REVISION)
        self.assertEqual(len([p for p in lock["files"] if p.startswith("app/src/main/")]), 258)
        for name in ("MainActivity.kt", "HarnessViewModel.kt", "BackendProcess.kt", "Executor.kt", "Graph.kt"):
            self.assertIn("app/src/main/java/com/abrah/nightmare/" + name, lock["files"])
        self.assertEqual(len(lock["native"]["files"]), 13)
        self.assertTrue(any(p.endswith("NativeBridge.kt") for p in lock["foxlet"]["files"]))

    def test_audit_rejects_mutation_extra_and_missing_original_files(self):
        for operation in ("mutate", "extra", "missing"):
            with self.subTest(operation=operation), tempfile.TemporaryDirectory() as temp:
                module = Path(temp)
                original = module / "upstream/a.kt"
                subject.write(original, "original")
                expected = subject.entries(module / "upstream")
                subject.write(module / "upstream.json", json.dumps({"files": expected, "foxlet": {"files": {}}}))
                if operation == "mutate":
                    original.write_text("changed", encoding="utf-8")
                elif operation == "extra":
                    subject.write(module / "upstream/injected.kt", "injected")
                else:
                    original.unlink()
                with patch.object(subject, "MODULE", module), self.assertRaisesRegex(ValueError, "Pristine source mismatch"):
                    subject.audit()

    def test_exact_compatibility_patch_refuses_missing_or_ambiguous_input(self):
        for value in ("none", "marker marker"):
            with self.assertRaisesRegex(ValueError, "expected one match"):
                subject.replace_once(value, "marker", "patched", "example")

    def test_resource_and_code_generation_preserves_android_references_and_source_bytes(self):
        with tempfile.TemporaryDirectory() as temp:
            module = Path(temp) / "module"
            cache = Path(temp) / "cache"
            src = module / "upstream/app/src/main"
            subject.write(src / "res/values/strings.xml", '<resources><string name="title">Same UI</string><string-array name="choices"><item>A</item></string-array></resources>')
            subject.write(src / "res/drawable/icon.xml", '<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="@android:color/black" /></shape>')
            subject.write(src / "java/example/View.kt", 'val x = R.string.title\nval y = android.R.string.ok\nval z = com.abrah.nightmare.R.array.choices\n')
            before = subject.entries(module / "upstream")
            cache.mkdir()
            apk = cache / "fixture.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("lib/arm64-v8a/libstable_diffusion_core.so", b"original-native")
            metadata = {"bytes": 15, "sha256": subject.digest(b"original-native")}
            subject.write(module / "upstream/NOTICE", "notice")
            subject.write(module / "upstream/LICENSE", "license")
            lock = {"files": subject.entries(module / "upstream"), "foxlet": {"files": {}},
                    "native": {"name": apk.name, "sha256": subject.digest(apk.read_bytes()),
                               "files": {"lib/arm64-v8a/libstable_diffusion_core.so": metadata}}}
            subject.write(module / "upstream.json", json.dumps(lock))
            output = Path(temp) / "build/main"
            with patch.object(subject, "MODULE", module), patch.object(subject, "CACHE", cache):
                subject.stage(output)
            text = (output / "java/example/View.kt").read_text(encoding="utf-8")
            self.assertIn("R.string.nightmare_title", text)
            self.assertIn("android.R.string.ok", text)
            self.assertIn("R.array.nightmare_choices", text)
            self.assertIn("Same UI", (output / "res/values/strings.xml").read_text(encoding="utf-8"))
            self.assertIn("@android:color/black", (output / "res/drawable/nightmare_icon.xml").read_text(encoding="utf-8"))
            self.assertEqual((output / "jniLibs/arm64-v8a/libnightmare_diffusion_core.so").read_bytes(), b"original-native")
            for name, meta in before.items():
                self.assertEqual(subject.entries(module / "upstream")[name], meta)

    def test_original_model_and_result_storage_is_not_a_kIyori_fallback(self):
        staged = subject.ROOT / "build/android/nightmare/generated/main/java/com/abrah/nightmare"
        if not staged.is_dir():
            self.skipTest("Run stage before checking the generated compatibility layer")
        self.assertIn('"libnightmare_diffusion_core.so"', (staged / "BackendProcess.kt").read_text(encoding="utf-8"))
        for path in staged.rglob("*.kt"):
            self.assertNotIn("com.kiyori.data.anima", path.read_text(encoding="utf-8"), str(path))


if __name__ == "__main__":
    unittest.main()
