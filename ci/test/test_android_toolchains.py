from copy import deepcopy
from pathlib import Path
import json
import tempfile
import unittest
from unittest.mock import patch
import subprocess

from tools.android.check_environment import build_declaration_checks, command_check, read_contract, rust_toolchain_checks


REPOSITORY = Path(__file__).resolve().parents[2]


class AndroidToolchainsTest(unittest.TestCase):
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

    def test_prerelease_rust_cannot_enter_pinned_contract(self):
        contract = read_contract(REPOSITORY)
        contract["rust"]["version"] += "-rc.1"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "toolchains.json").write_text(json.dumps(contract), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Stable exact version"):
                read_contract(root)

    def test_retired_product_requirements_are_rejected(self):
        for key in ("flutter", "flutterRustBridge", "windows", "ios", "macos", "linux"):
            with self.subTest(key=key), tempfile.TemporaryDirectory() as directory:
                contract = read_contract(REPOSITORY)
                contract[key] = {}
                root = Path(directory)
                (root / "toolchains.json").write_text(json.dumps(contract), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "Retired product"):
                    read_contract(root)

    def test_android_preflight_never_invokes_flutter_or_desktop_tools(self):
        from tools.android.check_environment import inspect_environment
        contract = read_contract(REPOSITORY)
        with tempfile.TemporaryDirectory() as directory:
            environment = Path(directory)
            sdk = environment / "Toolchains/Android"
            for relative, version in (
                (f'ndk/{contract["android"]["ndk"]}/source.properties', contract["android"]["ndk"]),
                (f'cmdline-tools/{contract["android"]["commandLineTools"]}/source.properties', contract["android"]["commandLineTools"]),
                ('platform-tools/source.properties', contract["android"]["platformTools"]),
            ):
                path = sdk / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(f"Pkg.Revision = {version}\n", encoding="utf-8")
            with patch("tools.android.check_environment.command_check", side_effect=lambda name, *a, **kw: {"name": name, "ok": True}) as commands, patch(
                "tools.android.check_environment.subprocess.run", return_value=subprocess.CompletedProcess(
                    [], 0, "\n".join(contract["rust"]["targets"]), "")), patch(
                "tools.android.check_environment.windows_file_version", side_effect=AssertionError("desktop product check")):
                report = inspect_environment(REPOSITORY, environment)
            self.assertTrue(report["ready"], report)
            self.assertFalse(report["hostTests"])
            for call in commands.call_args_list:
                self.assertNotIn(call.args[0], {"flutter", "frb.codegen", "windows.visualStudio"})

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


    def test_workspace_toolchain_cannot_drift(self):
        contract = read_contract(REPOSITORY)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            text = (REPOSITORY / "rust-toolchain.toml").read_text(encoding="utf-8")
            for altered in (text.replace(contract["rust"]["version"], "999.0.0"),
                            text.replace('"aarch64-linux-android"', '"x86_64-linux-android"')):
                (root / "rust-toolchain.toml").write_text(altered, encoding="utf-8")
                self.assertFalse(rust_toolchain_checks(root, contract)[0]["ok"])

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
