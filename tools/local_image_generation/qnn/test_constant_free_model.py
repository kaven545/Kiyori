"""无权重图的显式入口不能放过缺失、伪装或有静态张量的模型。"""
import json
from pathlib import Path
import tempfile
import unittest

from compile_windows import verify_constant_free


class ConstantFreeTest(unittest.TestCase):
    def test_absent_archive_is_only_valid_with_no_static_tensors_or_raw_symbols(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / 'model.cpp'
            path.write_text('extern "C" { void model(); }', encoding='utf-8')
            net = path.with_name('model_net.json')
            net.write_text(json.dumps({'graph': {'tensors': {'query': {'type': 0}, 'out': {'type': 1}}}}))
            verify_constant_free(path)
            path.with_suffix('.bin').write_bytes(b'weights')
            with self.assertRaisesRegex(ValueError, 'weight archive'):
                verify_constant_free(path)

    def test_static_tensor_or_external_raw_symbol_cannot_be_treated_as_constant_free(self):
        for static, source in [(True, 'void model();'), (False, 'extern int _binary_obj_binary_weight_raw_start;')]:
            with self.subTest(static=static), tempfile.TemporaryDirectory() as temporary:
                path = Path(temporary) / 'model.cpp'
                path.write_text(source)
                path.with_name('model_net.json').write_text(json.dumps({'graph': {'tensors': {'tensor': {'type': 4 if static else 0}}}}))
                with self.assertRaisesRegex(ValueError, 'external/static'):
                    verify_constant_free(path)

    def test_missing_converter_metadata_is_not_accepted(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / 'model.cpp'
            path.write_text('void model();')
            with self.assertRaises(FileNotFoundError):
                verify_constant_free(path)


if __name__ == '__main__':
    unittest.main()
