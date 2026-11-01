"""构建主机选择明确，Linux/WSL共享同一DSP配方。"""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import build_flexible_runtime as builder


class FlexibleRuntimeBuildTest(unittest.TestCase):
    def test_supported_host_selects_its_native_ndk_compiler(self):
        for host, directory, name in [('win32', 'windows-x86_64', 'clang.exe'), ('linux', 'linux-x86_64', 'clang')]:
            with self.subTest(host=host):
                root = Path('/toolchain')
                self.assertEqual((root / 'toolchains/llvm/prebuilt' / directory, name), builder.host_toolchain(root, host))
        with self.assertRaises(ValueError):
            builder.host_toolchain(Path('/toolchain'), 'darwin')

    def test_linux_dsp_uses_frozen_compiler_and_does_not_claim_host_probe_execution(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            with patch('materialize_hexagon_inputs.materialize', return_value={'root': '/tmp/fixed-sdk'}), patch.object(builder, 'run') as run:
                builder.build_linux_dsp(root / 'hmx', root / 'sdk', {'source': 'locked'})
            command = run.call_args.args[0]
            self.assertIn(builder.QNN / 'compile_hmx_probe.py', command)
            self.assertIn('--wsl-job', command)
            report = __import__('json').loads((root / 'hmx/report.json').read_text())
            self.assertEqual('flexible_runtime_dsp_compiled', report['status'])
            self.assertFalse(report['device_executed'])


if __name__ == '__main__':
    unittest.main()
