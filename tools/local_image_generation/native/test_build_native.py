"""源码缓存只有完整复制验证后才能成为可编译输入。"""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from build_native import publish_source


class PreparedSourcePublicationTest(unittest.TestCase):
    def test_full_copy_and_existing_target_is_never_overwritten(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            staging = root / 'staging'; staging.mkdir()
            (staging / 'source.cpp').write_bytes(b'original\x00bytes')
            prepared = root / 'prepared'
            publish_source(staging, prepared, 'input-key')
            self.assertEqual((prepared / 'source.cpp').read_bytes(), b'original\x00bytes')
            self.assertEqual(json.loads((prepared / '.kiyori-prepared.json').read_text()), {'key': 'input-key'})
            with self.assertRaises(FileExistsError):
                publish_source(staging, prepared, 'other-key')
            self.assertEqual((prepared / 'source.cpp').read_bytes(), b'original\x00bytes')

    def test_interrupted_or_corrupted_copy_never_publishes_ready_marker(self):
        for corrupt in (False, True):
            with self.subTest(corrupt=corrupt), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                staging = root / 'staging'; staging.mkdir()
                (staging / 'source.cpp').write_bytes(b'original')
                prepared = root / 'prepared'
                def copy(*args, **kwargs):
                    prepared.mkdir()
                    (prepared / 'source.cpp').write_bytes(b'corrupt')
                    if not corrupt:
                        raise OSError('interrupted')
                with patch('build_native.shutil.copytree', side_effect=copy):
                    with self.assertRaises((OSError, ValueError)):
                        publish_source(staging, prepared, 'key')
                self.assertFalse((prepared / '.kiyori-prepared.json').exists())


if __name__ == '__main__':
    unittest.main()
