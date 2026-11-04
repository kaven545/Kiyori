from __future__ import annotations

import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest


CMAKE = os.environ.get("KIYORI_CMAKE") or shutil.which("cmake")
REPOSITORY = Path(__file__).resolve().parents[2]
HEADER = "v8_0_10/host/include/neuron/api/NeuronAdapter.h"


@unittest.skipUnless(CMAKE, "CMake is required for native input cache behavior tests")
class AnimaSdkCacheTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="kiyori-sdk-cache-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.header = b"// pinned test header\n"
        self.archive = self.root / "sdk.tar.gz"
        with tarfile.open(self.archive, "w:gz") as archive:
            for name, data in ((HEADER, self.header), ("LICENSE AGREEMENT.pdf", b"test license\n")):
                member = tarfile.TarInfo("neuro_pilot/" + name)
                member.size = len(data)
                archive.addfile(member, io.BytesIO(data))
        self.digest = hashlib.sha256(self.archive.read_bytes()).hexdigest()
        script = self.root / "libraries/mnn/anima.cmake"
        script.parent.mkdir(parents=True)
        shutil.copyfile(REPOSITORY / "libraries/mnn/anima.cmake", script)
        lock = self.root / "tools/anima/source_lock.json"
        lock.parent.mkdir(parents=True)
        lock.write_text(json.dumps({"sdk": {"url": self.archive.as_uri(), "sha256": self.digest,
            "files": {HEADER: hashlib.sha256(self.header).hexdigest()}}}), encoding="utf-8")
        self.cache = self.root / "inputs"
        self.cached_header = self.cache / ("anima-neuron-" + self.digest[:16]) / "neuro_pilot" / HEADER

    def run_cmake(self, build: str, *, cache: bool = True, explicit: Path | None = None):
        directory = self.root / build
        directory.mkdir()
        # 这里只验证真实下载/校验与缓存合同，不生成或编译数值内核。
        source = "\n".join(f"function({name})\nendfunction()" for name in (
            "target_sources", "set_source_files_properties", "target_include_directories", "target_link_libraries"))
        if cache:
            source += f'\nset(KIYORI_NATIVE_SOURCE_CACHE "{self.cache.as_posix()}")'
        if explicit is not None:
            source += f'\nset(KIYORI_ANIMA_NEURON_SDK_DIR "{explicit.as_posix()}")'
        source += f'\ninclude("{(self.root / "libraries/mnn/anima.cmake").as_posix()}")\n'
        script = directory / "test.cmake"
        script.write_text(source, encoding="utf-8")
        return subprocess.run([str(CMAKE), "-P", str(script)], cwd=directory,
            capture_output=True, text=True, encoding="utf-8", errors="replace")

    def assert_success(self, result):
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_verified_sdk_survives_recreated_abi_build_tree(self):
        self.assert_success(self.run_cmake("build-first"))
        self.assertEqual(self.header, self.cached_header.read_bytes())
        shutil.rmtree(self.root / "build-first")
        self.archive.unlink()  # 第二次配置不能依赖原下载源仍可访问。
        self.assert_success(self.run_cmake("build-second"))
        self.assertEqual(self.header, self.cached_header.read_bytes())

    def test_corrupted_cached_header_is_rejected_without_redownload(self):
        self.assert_success(self.run_cmake("build-first"))
        self.cached_header.write_bytes(b"corrupt")
        self.archive.unlink()
        result = self.run_cmake("build-second")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("header digest mismatch", result.stderr)

    def test_explicit_verified_sdk_does_not_require_default_cache(self):
        explicit = self.root / "explicit"
        header = explicit / HEADER
        header.parent.mkdir(parents=True)
        header.write_bytes(self.header)
        self.archive.unlink()
        self.assert_success(self.run_cmake("build-explicit", cache=False, explicit=explicit))
        self.assertFalse(self.cache.exists())

    def test_missing_cache_contract_fails_before_downloading(self):
        result = self.run_cmake("build-missing", cache=False)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("KIYORI_NATIVE_SOURCE_CACHE must be supplied", result.stderr)

    def test_invalid_explicit_sdk_is_rejected_without_using_default_cache(self):
        explicit = self.root / "explicit"
        header = explicit / HEADER
        header.parent.mkdir(parents=True)
        header.write_bytes(b"corrupt")
        result = self.run_cmake("build-invalid-explicit", explicit=explicit)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("header digest mismatch", result.stderr)
        self.assertFalse(self.cache.exists())

    def test_wrong_archive_digest_is_rejected(self):
        self.archive.write_bytes(b"invalid archive")
        result = self.run_cmake("build-wrong-archive")
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(self.cached_header.exists())


if __name__ == "__main__":
    unittest.main()
