from copy import deepcopy
from pathlib import Path
import json
import tempfile
import unittest
from unittest.mock import patch
import subprocess

from tools.cross_platform.check_environment import build_declaration_checks, command_check, read_contract, rust_toolchain_checks


REPOSITORY = Path(__file__).resolve().parents[2]


class CrossPlatformToolchainsTest(unittest.TestCase):
    def test_machine_version_keeps_stderr_out_of_json_and_version_evidence(self):
        payload = json.dumps({"frameworkVersion": "3.50.0", "channel": "stable"})
        with tempfile.TemporaryDirectory() as directory:
            executable = Path(directory) / "flutter.bat"
            executable.touch()
            for stdout, stderr, accepted in (
                (payload, "Waiting for another flutter command to release the startup lock...", True),
                ('{"frameworkVersion":"0.0.0"}', "3.50.0 is available", False),
            ):
                with self.subTest(stdout=stdout), patch(
                    "tools.cross_platform.check_environment.subprocess.run",
                    return_value=subprocess.CompletedProcess([], 0, stdout, stderr),
                ):
                    report = command_check("flutter", executable, ["--version", "--machine"], "3.50.0", machine_json=True)
                self.assertEqual(accepted, report["ok"])
                self.assertEqual(json.loads(stdout), json.loads(report["actual"]))
                self.assertEqual(stderr, report["stderr"])

    def test_jdk_security_revision_is_exact_and_prerelease_is_rejected(self):
        original = json.loads((REPOSITORY / "toolchains.json").read_text(encoding="utf-8"))
        for version, accepted in (("27.0.1.0.2+1", True), ("27.0.2-ea+4", False), ("27.+", False)):
            with self.subTest(version=version), tempfile.TemporaryDirectory() as directory:
                contract = deepcopy(original)
                contract["jdk"]["version"] = version
                root = Path(directory)
                (root / "toolchains.json").write_text(json.dumps(contract), encoding="utf-8")
                if accepted:
                    self.assertEqual(version, read_contract(root)["jdk"]["version"])
                else:
                    with self.assertRaisesRegex(ValueError, "Stable exact version"):
                        read_contract(root)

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

    def test_second_android_jni_and_host_test_compiler_cannot_drift(self):
        contract = read_contract(REPOSITORY)
        version = contract["rust"]["version"]
        app = (REPOSITORY / "apps/android/build.gradle.kts").read_text(encoding="utf-8")
        android_token = f'rustToolchain.set("{version}")'
        second = app.rindex(android_token)
        changed_android = app[:second] + app[second:].replace(android_token, 'rustToolchain.set("999.0.0")', 1)
        for name, source in (
            ("host.androidJniRust", changed_android),
            ("host.testJniRust", app.replace(f'args("+{version}", "build"', 'args("+999.0.0", "build"')),
        ):
            with self.subTest(check=name), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                for relative in ("gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.properties", "gradle.properties", "build.gradle.kts"):
                    path = root / relative
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes((REPOSITORY / relative).read_bytes())
                target = root / "apps/android/build.gradle.kts"
                target.parent.mkdir(parents=True)
                target.write_text(source, encoding="utf-8")
                report = next(item for item in build_declaration_checks(root, contract) if item["name"] == name)
                self.assertFalse(report["ok"])


if __name__ == "__main__":
    unittest.main()
