"""Offline cache, path and transport boundaries for the Anima source builder."""
import hashlib
import importlib.util
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

MODULE = Path(__file__).resolve().parents[2] / 'tools/local_image_generation/native/build_native.py'
spec = importlib.util.spec_from_file_location('anima_native_build', MODULE)
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)


class Response(io.BytesIO):
    def __init__(self, data, status=200, content_range=None):
        super().__init__(data)
        self.status = status
        self.headers = {'Content-Range': content_range}


class AnimaNativeBuildTest(unittest.TestCase):
    def test_dit_storage_pointer_stays_owned_by_pipeline_and_changed_source_is_rejected(self):
        source = ('#include <dlfcn.h>\n'
                  'PipelineDit(std::string params_backend) : params_backend_(std::move(params_backend)) {}\n'
                  'void initialize() { params.params_backend = params_backend_.c_str(); }\n'
                  'const std::string params_backend_;\n')
        with tempfile.TemporaryDirectory() as root:
            cpp = Path(root); (cpp / 'src').mkdir()
            header = cpp / 'src/PipelineDit.hpp'; header.write_text(source, encoding='utf-8')
            builder.configure_dit_storage(cpp)
            patched = header.read_text(encoding='utf-8')
            self.assertIn('params.params_backend = params_backend_.c_str();', patched)
            self.assertIn('const std::string params_backend_;', patched)
            self.assertNotIn('storage.c_str()', patched)
            self.assertIn('KIYORI_DIT_RESIDENT', patched)
            self.assertIn('diffusion=CPU,te=disk,vae=disk', patched)
            self.assertIn('params_backend_([&]', patched)
            header.write_text(source.replace('params_backend_(std::move(params_backend))', 'changed_constructor()'), encoding='utf-8')
            with self.assertRaises(ValueError): builder.configure_dit_storage(cpp)

    def record(self, data=b'source'):
        return {'url': 'https://codeload.github.com/owner/repo/tar.gz/' + 'a' * 40,
                'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest()}

    def test_only_relative_archive_paths_are_accepted(self):
        for name in ('../escape', '/absolute', 'C:/absolute', 'a\\b', 'a/../b'):
            with self.assertRaises(ValueError): builder.relative(name)
        self.assertEqual(Path('app/src/file'), builder.relative('app/src/file'))

    def test_existing_cache_is_verified_and_never_overwritten(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / 'archive.tar.gz'; path.write_bytes(b'source')
            with patch.object(builder.urllib.request, 'urlopen') as fetch:
                builder.download(path, self.record()); fetch.assert_not_called()
                path.write_bytes(b'changed')
                with self.assertRaises(ValueError): builder.download(path, self.record())
                self.assertEqual(b'changed', path.read_bytes()); fetch.assert_not_called()

    def test_range_and_download_failures_cannot_publish_or_remove_unknown_files(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / 'archive.tar.gz'; pending = path.with_suffix('.part')
            pending.write_bytes(b'unknown')
            with self.assertRaises(FileExistsError): builder.download(path, self.record())
            self.assertEqual(b'unknown', pending.read_bytes()); pending.unlink()
            for data in (b'truncated', b'exceeds-pinned-length'):
                with patch.object(builder.urllib.request, 'urlopen', return_value=Response(data)):
                    with self.assertRaises(ValueError): builder.download(path, self.record())
                self.assertFalse(path.exists()); self.assertFalse(pending.exists())
            with patch.object(builder.urllib.request, 'urlopen', return_value=Response(b'source')):
                builder.download(path, self.record())
            self.assertEqual(b'source', path.read_bytes())

    def test_sdk_requires_exact_partial_response_and_size(self):
        sdk = {'url': 'https://softwarecenter.qualcomm.com/example', 'archiveBytes': 1024}
        for status, content_range, data in ((200, 'bytes 0-1023/1024', b'x' * 1024),
                (206, 'bytes 0-1023/2048', b'x' * 1024), (206, 'bytes 0-1023/1024', b'x' * 100)):
            with patch.object(builder.urllib.request, 'urlopen', return_value=Response(data, status, content_range)):
                with self.assertRaises(ValueError): builder.SdkZip(sdk).read(4)
        with patch.object(builder.urllib.request, 'urlopen', return_value=Response(b'x' * 1024, 206, 'bytes 0-1023/1024')):
            self.assertEqual(b'xxxx', builder.SdkZip(sdk).read(4))


if __name__ == '__main__': unittest.main()
