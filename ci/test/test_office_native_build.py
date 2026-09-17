"""原生办公输入门禁：错误源码/宿主/工具链不得进入配置。"""
import importlib.util
import json
import os
import io
import subprocess
from pathlib import Path
from unittest import TestCase, mock, skipUnless


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("office_prepare", ROOT / "tools/office_native_build/prepare.py")
prepare = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(prepare)


class FakeHost:
    def __init__(self, overrides=None):
        self.overrides = overrides or {}
        self.calls = []

    def run(self, arguments, cwd=None):
        self.calls.append((arguments, cwd))
        key = tuple(arguments)
        default = ""
        if key == ("uname", "-s"):
            default = "Linux"
        elif key == ("uname", "-m"):
            default = "x86_64"
        elif arguments[-2:] == ["rev-parse", "HEAD"]:
            default = "8221e31b3ac356a1623c672912a3d2b492f7e3d1"
        elif arguments[0] == "cat":
            default = "Pkg.Revision = 29.0.14206865\n"
        code, output = self.overrides.get(key, (0, default))
        return subprocess.CompletedProcess(arguments, code, output, "")


class OfficeNativeBuildTest(TestCase):
    def setUp(self):
        self.lock = prepare.load_lock(ROOT / "tools/office_native_build/source_lock.json")

    def inspect(self, overrides=None):
        host = FakeHost(overrides)
        return prepare.inspect(host, self.lock, "/source", "/ndk", "/sdk"), host

    def test_complete_inputs_are_ready_but_do_not_run_configure(self):
        report, host = self.inspect()
        self.assertTrue(report["ready"])
        self.assertEqual("not_integrated", report["packaging_status"])
        self.assertFalse(any(call[0][0] == "./autogen.sh" for call in host.calls))

    def test_wrong_commit_and_dirty_source_are_rejected(self):
        for key, output in [
            (("git", "-C", "/source", "rev-parse", "HEAD"), "a" * 40),
            (("git", "-C", "/source", "status", "--porcelain", "--untracked-files=no"), " M configure.ac"),
        ]:
            with self.subTest(key=key):
                report, _ = self.inspect({key: (0, output)})
                self.assertFalse(report["ready"])

    def test_wrong_host_missing_tool_and_missing_library_accumulate(self):
        report, _ = self.inspect({
            ("uname", "-s"): (0, "Darwin"),
            ("test", "-x", "/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"): (1, ""),
            ("pkg-config", "--exists", "fontconfig"): (1, ""),
        })
        self.assertFalse(report["ready"])
        self.assertEqual(3, len(report["errors"]))

    def test_unpinned_ndk_revision_is_rejected(self):
        report, _ = self.inspect({("cat", "/ndk/source.properties"): (0, "Pkg.Revision = 28.2.13676358")})
        self.assertFalse(report["ready"])
        self.assertIn("NDK 版本必须为 29.0.14206865", report["errors"])

    def test_source_license_and_sdk_must_exist(self):
        report, _ = self.inspect({
            ("test", "-f", "/source/COPYING.MPL"): (1, ""),
            ("test", "-f", "/sdk/platforms/android-35/android.jar"): (1, ""),
        })
        self.assertFalse(report["ready"])
        self.assertEqual(2, len(report["errors"]))

    def test_paths_remain_arguments_and_never_become_shell_code(self):
        path = "/build/with space;$(touch unexpected)"
        self.assertEqual(path, prepare.absolute_directory(path))
        arguments = prepare.configure_arguments(self.lock, path, "/sdk", 8)
        with mock.patch.object(prepare.subprocess, "run") as run:
            prepare.Host("Ubuntu-26.04").run(arguments, cwd=path)
        passed = run.call_args.args[0]
        self.assertEqual(["wsl.exe", "--distribution", "Ubuntu-26.04", "--cd", path, "--exec"], passed[:6])
        self.assertIn(f"--with-android-ndk={path}", passed)
        self.assertNotIn("shell", run.call_args.kwargs)

    def test_relative_parent_and_nul_paths_are_rejected(self):
        for path in ("relative", "/source/../other", "/source\x00", "/source\nother"):
            with self.subTest(path=path), self.assertRaises(prepare.BuildInputError):
                prepare.absolute_directory(path)

    def test_parallelism_is_bounded(self):
        for jobs in (0, -1, 65):
            with self.subTest(jobs=jobs), self.assertRaises(prepare.BuildInputError):
                prepare.configure_arguments(self.lock, "/ndk", "/sdk", jobs)

    def test_configure_request_is_blocked_when_preflight_fails(self):
        argv = ["prepare.py", "--source", "/source", "--ndk", "/ndk", "--sdk", "/sdk", "--configure"]
        with mock.patch.object(prepare.sys, "argv", argv), \
                mock.patch.object(prepare.sys, "stdout", new_callable=io.StringIO), \
                mock.patch.object(prepare, "inspect", return_value={"ready": False, "errors": ["fontconfig"]}), \
                mock.patch.object(prepare.Host, "run") as run:
            self.assertEqual(1, prepare.main())
            run.assert_not_called()

    def test_lock_requires_exact_commit(self):
        invalid = dict(self.lock, commit="libreoffice-26.2.6.3")
        with mock.patch.object(Path, "read_text", return_value=json.dumps(invalid)):
            with self.assertRaises(prepare.BuildInputError):
                prepare.load_lock(Path("unused"))

    @skipUnless(os.environ.get("KIYORI_OFFICE_TEST_WSL"), "显式选择 WSL 后才运行宿主集成检查")
    def test_real_wsl_preserves_literal_arguments_without_shell_expansion(self):
        literal = "/source/with space;$KIYORI_OFFICE_UNSET_LITERAL"
        host = prepare.Host(os.environ["KIYORI_OFFICE_TEST_WSL"])
        result = host.run(["printf", "%s", literal])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(literal, result.stdout)
