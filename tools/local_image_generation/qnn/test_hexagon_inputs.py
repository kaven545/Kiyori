"""SDK下载缓存与路径边界的故障用例；不联网或执行厂商编译器。"""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from prepare_hexagon_inputs import Archive, audit_bytes, relative, safe_file


class Response:
    status = 206

    def __init__(self, data=b'abcd', content_range='bytes 0-3/4'):
        self.data, self.headers = data, {'Content-Range': content_range}

    def __enter__(self):
        return self

    def __exit__(self, *unused):
        pass

    def read(self, count):
        return self.data[:count]


class HexagonInputTest(unittest.TestCase):
    def test_public_lf_lock_reproduces_fixed_original_audit(self):
        data = audit_bytes(Path(__file__).with_name('hexagon-sdk-inputs.json'))
        self.assertEqual(len(json.loads(data)['files']), 2073)

    def test_download_and_checked_cache_are_identical(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Archive(Path(directory), {'archive_bytes': 4, 'url': 'https://example.invalid/sdk'})
            with patch('urllib.request.urlopen', return_value=Response()) as request:
                self.assertEqual(archive.read(4), b'abcd')
                self.assertEqual(request.call_count, 1)
            archive.seek(1)
            with patch('urllib.request.urlopen', side_effect=AssertionError('cache must not use network')):
                self.assertEqual(archive.read(2), b'bc')

    def test_wrong_range_or_overlong_body_never_enters_cache(self):
        for response in (Response(content_range='bytes 0-3/5'), Response(b'abcde'), Response(b'abc')):
            with self.subTest(response=response), tempfile.TemporaryDirectory() as directory:
                archive = Archive(Path(directory), {'archive_bytes': 4, 'url': 'https://example.invalid/sdk'})
                with patch('urllib.request.urlopen', return_value=response), self.assertRaises(ValueError):
                    archive.read(4)
                self.assertEqual(list(archive.cache.iterdir()), [])

    def test_corrupted_cached_range_is_rejected_without_redownload(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Archive(Path(directory), {'archive_bytes': 4, 'url': 'https://example.invalid/sdk'})
            (archive.cache / '0000000000.bin').write_bytes(b'bad!')
            (archive.cache / '0000000000.json').write_text(json.dumps(dict(start=0, end=3,
                sha256=hashlib.sha256(b'abcd').hexdigest())), encoding='utf8')
            with patch('urllib.request.urlopen', side_effect=AssertionError('must preserve corrupt input')), self.assertRaises(ValueError):
                archive.read(4)

    def test_path_escape_and_inroot_link_are_rejected(self):
        for name in ('../out', '/absolute', 'C:/outside', 'a\\b'):
            with self.subTest(name=name), self.assertRaises(ValueError):
                relative(name)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            target = root / 'target'
            target.write_bytes(b'input')
            link = root / 'linked'
            try:
                link.symlink_to(target)
            except OSError as error:
                self.skipTest('host cannot create a test symlink: ' + str(error))
            with self.assertRaises(ValueError):
                safe_file(root, 'linked')


if __name__ == '__main__':
    unittest.main()
