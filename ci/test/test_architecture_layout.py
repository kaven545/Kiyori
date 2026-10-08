from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "script"))
from check_architecture_boundaries import check_ownership, source_files  # noqa: E402


class ArchitectureLayoutTest(unittest.TestCase):
    def fixture(self, root: Path, imports: tuple[str, ...], frozen_count: int | None = None) -> Path:
        source = root / "apps/android/src/main/java/com/kiyori/app/Host.kt"
        source.parent.mkdir(parents=True)
        source.write_text(
            "package com.kiyori.app\n" + "".join(f"import {name}\n" for name in imports) + "class Host\n",
            encoding="utf-8",
        )
        config = root / "config/architecture"
        config.mkdir(parents=True)
        (config / "inherited-runtime-symbols.txt").write_text(
            "com.kiyori.runtime.tools.ExistingTool\ncom.kiyori.runtime.tools.OtherTool\n", encoding="utf-8"
        )
        ownership = config / "package-ownership.toml"
        ownership.write_text(
            'schema_version = 1\n[[ownership]]\nid = "kiyori-app"\n'
            'path = "apps/android/src/main/java/com/kiyori/app/**"\n'
            'owner = "kiyori-app"\nsync_zone = "C"\nphase = "current"\n'
            'allowed_import_roots = ["com.kiyori.app", "com.kiyori.runtime"]\n'
            'forbid_inherited_runtime = true\n', encoding="utf-8"
        )
        if frozen_count is not None:
            (config / "inherited-dependency-edges.json").write_text(json.dumps({
                "schema_version": 1,
                "edges": [{"owner": "kiyori-app", "path": source.relative_to(root).as_posix(),
                           "import": "com.kiyori.runtime.tools.ExistingTool", "count": frozen_count}],
            }), encoding="utf-8")
        return ownership

    def test_relocated_symbol_retains_original_dependency_boundary(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            ownership = self.fixture(root, ("com.kiyori.runtime.tools.ExistingTool",))
            errors: list[str] = []
            check_ownership(root, ownership, errors)
            self.assertTrue(any(error.startswith("ARCH004") for error in errors), errors)

    def test_frozen_edge_accepts_existing_count(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            ownership = self.fixture(root, ("com.kiyori.runtime.tools.ExistingTool",), 1)
            errors: list[str] = []
            check_ownership(root, ownership, errors)
            self.assertEqual([], errors)

    def test_frozen_edge_does_not_authorize_another_symbol(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            ownership = self.fixture(root, ("com.kiyori.runtime.tools.ExistingTool", "com.kiyori.runtime.tools.OtherTool"), 1)
            errors: list[str] = []
            check_ownership(root, ownership, errors)
            self.assertTrue(any("OtherTool" in error and error.startswith("ARCH004") for error in errors), errors)

    def test_frozen_edge_rejects_added_and_removed_occurrences(self) -> None:
        for imports in ((), ("com.kiyori.runtime.tools.ExistingTool",) * 2):
            with self.subTest(imports=imports), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                ownership = self.fixture(root, imports, 1)
                errors: list[str] = []
                check_ownership(root, ownership, errors)
                self.assertTrue(any(error.startswith("ARCH013 inherited dependency count") for error in errors), errors)

    def test_compatibility_source_is_scanned_and_requires_an_owner(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            ownership = self.fixture(root, ())
            source = root / "apps/android/src/compatibility/java/com/ai/assistance/operit/Entry.kt"
            source.parent.mkdir(parents=True)
            source.write_text("package com.ai.assistance.operit\nclass Entry\n", encoding="utf-8")
            scanned = source_files(root / "apps/android/src/main/java", (".kt",))
            self.assertIn(source, scanned)
            errors: list[str] = []
            check_ownership(root, ownership, errors)
            self.assertTrue(any("unmanaged source file" in error and "compatibility" in error for error in errors), errors)


if __name__ == "__main__":
    unittest.main()
