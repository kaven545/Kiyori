"""拒绝漏层、权重重复、作业路径越界和清单混入旧图，避免打包假阳性。"""
from pathlib import Path
import tempfile
import unittest

from audit_flexible_graphs import owned_file, unique_owners
from package_flexible_model import manifest, jobs, text_jobs
from package_model import COMPONENTS


class FlexiblePackageContractTest(unittest.TestCase):
    def test_missing_weight_rejected(self):
        with self.assertRaisesRegex(ValueError, 'missing='):
            unique_owners({'layer0': ['w0']}, {'w0', 'w1'}, 'fixture')

    def test_duplicate_weight_between_graphs_rejected(self):
        with self.assertRaisesRegex(ValueError, 'duplicated tensor'):
            unique_owners({'layer0': ['w0'], 'layer1': ['w0']}, {'w0'}, 'fixture')

    def test_duplicate_within_graph_rejected(self):
        with self.assertRaisesRegex(ValueError, 'duplicated tensor'):
            unique_owners({'layer0': ['w0', 'w0']}, {'w0'}, 'fixture')

    def test_unexpected_weight_rejected(self):
        with self.assertRaisesRegex(ValueError, 'extra='):
            unique_owners({'layer0': ['w0', 'w1']}, {'w0'}, 'fixture')

    def test_owned_path_rejects_absolute_and_parent(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            child = root / 'context.bin'
            child.write_bytes(b'fixture')
            self.assertEqual(owned_file(root, 'context.bin'), child)
            for name in (str(child), '../context.bin', 'sub/../../context.bin'):
                with self.subTest(name=name), self.assertRaises(ValueError):
                    owned_file(root, name)

    def test_owned_path_rejects_in_root_symlink(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            child = root / 'context.bin'
            child.write_bytes(b'fixture')
            link = root / 'link.bin'
            try:
                link.symlink_to(child)
            except OSError as error:
                self.skipTest('host cannot create a symlink: ' + str(error.winerror))
            with self.assertRaisesRegex(ValueError, 'reparse'):
                owned_file(root, 'link.bin')

    @staticmethod
    def fixture():
        keys = [f'b{index:02d}-{kind}' for index in range(28) for kind in ('qkv', 'post')]
        keys += [job['key'] for job in jobs()]
        keys += [job['key'] for job in text_jobs()]
        graphs = [dict(key=key, file=key + '.bin', sha256='a' * 64) for key in keys]
        components = {row['file']: row['sha256'] for row in graphs}
        components.update({name: digest for name, digest in COMPONENTS.items() if name in ('tokenizer.json', 'tokenizer_t5.json')})
        components.update({'token_emb.bin': 'e' * 64, 'adapter_emb.bin': 'f' * 64})
        hmx = dict(artifacts={'libkiyori_hmx_skel.so': dict(sha256='b' * 64)})
        return graphs, components, hmx

    def test_exact_model_identity_and_canvas(self):
        value = manifest(*self.fixture())
        self.assertEqual(value['canvas'], dict(min_width=8, min_height=8, max_width=2048, max_height=2048, alignment=8))
        self.assertEqual(value['profile'], 'kiyori.anima.flexible.v1')
        self.assertEqual(len(value['components']), 176)

    def test_same_count_wrong_layer_rejected(self):
        graphs, components, hmx = self.fixture()
        graphs[-1]['key'] = 'vae-wrong'
        with self.assertRaises(ValueError):
            manifest(graphs, components, hmx)

    def test_graph_hash_substitution_rejected(self):
        graphs, components, hmx = self.fixture()
        graphs[0]['sha256'] = 'c' * 64
        with self.assertRaisesRegex(ValueError, 'binding'):
            manifest(graphs, components, hmx)

    def test_missing_text_or_old_vae_rejected(self):
        for removed, added in [('adapter_emb.bin', None), (None, 'vae_decoder.bin'), (None, 'clip.bin')]:
            graphs, components, hmx = self.fixture()
            if removed:
                del components[removed]
            if added:
                components[added] = 'd' * 64
            with self.subTest(removed=removed, added=added), self.assertRaises(ValueError):
                manifest(graphs, components, hmx)

    def test_non_sha_component_rejected(self):
        graphs, components, hmx = self.fixture()
        components['token_emb.bin'] = 'A' * 64
        with self.assertRaisesRegex(ValueError, 'SHA-256'):
            manifest(graphs, components, hmx)


if __name__ == '__main__':
    unittest.main()
