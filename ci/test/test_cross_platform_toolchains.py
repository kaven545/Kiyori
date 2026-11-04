from copy import deepcopy
from pathlib import Path
import json
import tempfile
import unittest

from tools.cross_platform.check_environment import build_declaration_checks, command_check, read_contract, rust_toolchain_checks


REPOSITORY = Path(__file__).resolve().parents[2]


class CrossPlatformToolchainsTest(unittest.TestCase):
    def test_prerelease_cannot_enter_pinned_contract(self):
        original = json.loads((REPOSITORY / "toolchains.json").read_text(encoding="utf-8"))
        for field in ("version", "dartVersion"):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as directory:
                contract = deepcopy(original)
                contract["flutter"][field] += "-rc.1"
                root = Path(directory)
                (root / "toolchains.json").write_text(json.dumps(contract), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "Stable exact version"):
                    read_contract(root)

    def test_beta_channel_is_rejected_even_with_numeric_version(self):
        contract = json.loads((REPOSITORY / "toolchains.json").read_text(encoding="utf-8"))
        contract["flutter"]["channel"] = "beta"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "toolchains.json").write_text(json.dumps(contract), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "stable channel"):
                read_contract(root)

    def test_missing_pinned_executable_does_not_fall_back_to_path(self):
        with tempfile.TemporaryDirectory() as directory:
            report = command_check("python", Path(directory) / "python.exe", ["--version"], "3.14.8")
        self.assertFalse(report["ok"])
        self.assertEqual(report["error"], "missing_pinned_executable")

    def test_build_inputs_are_compared_to_contract(self):
        contract = read_contract(REPOSITORY)
        altered = deepcopy(contract)
        altered["android"]["agp"] = "999.0.0"
        reports = build_declaration_checks(REPOSITORY, altered)
        report = next(item for item in reports if item["name"] == "host.agp")
        self.assertFalse(report["ok"])
        self.assertNotEqual(report["actual"], report["expected"])


    def test_crate_toolchain_cannot_drift_from_workspace(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            root_input = (REPOSITORY / "rust-toolchain.toml").read_text(encoding="utf-8")
            (root / "rust-toolchain.toml").write_text(root_input, encoding="utf-8")
            local = root / "crates/kiyori_ffi/rust-toolchain.toml"
            local.parent.mkdir(parents=True)
            contract = read_contract(REPOSITORY)
            selected = contract["rust"]["version"]
            self.assertIn(f'"{selected}"', root_input)
            local.write_text(root_input.replace(f'"{selected}"', '"999.0.0"', 1), encoding="utf-8")
            reports = rust_toolchain_checks(root, contract)
            self.assertFalse(next(item for item in reports if item["name"] == "rust.nativeAssetsToolchain")["ok"])


if __name__ == "__main__":
    unittest.main()
