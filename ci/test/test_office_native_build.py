"""原生办公输入门禁：错误源码/宿主/工具链不得进入配置。"""
import importlib.util
import json
import os
import io
import hashlib
import subprocess
import tempfile
from pathlib import Path
from unittest import TestCase, mock, skipUnless


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("office_prepare", ROOT / "tools/office_native_build/prepare.py")
prepare = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(prepare)
LOCK = prepare.load_lock(ROOT / "tools/office_native_build/source_lock.json")


class FakeHost:
    def __init__(self, overrides=None):
        self.overrides = overrides or {}
        self.calls = []

    def run(self, arguments, cwd=None, input_bytes=None):
        self.calls.append((arguments, cwd))
        key = tuple(arguments)
        default = ""
        default_code = 0
        if key == ("uname", "-s"):
            default = "Linux"
        elif key == ("uname", "-m"):
            default = "x86_64"
        elif arguments[-2:] == ["rev-parse", "HEAD"]:
            default = "8221e31b3ac356a1623c672912a3d2b492f7e3d1"
        elif arguments[0] == "cat":
            default = "Pkg.Revision = 29.0.14206865\n"
        elif arguments[0] == "sha256sum":
            patch = next(p for p in prepare.source_patches(LOCK) if arguments[-1].endswith(p["source_path"]))
            default = patch["patched_sha256"] + "  source"
        elif arguments[0:2] == ["test", "-L"]:
            default_code = 1
        elif "--name-only" in arguments:
            default = "".join(p["source_path"] + "\0" for p in prepare.source_patches(LOCK))
        code, output = self.overrides.get(key, (default_code, default))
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
        self.assertFalse(any("./autogen.sh" in call[0] for call in host.calls))

    def test_wrong_commit_and_dirty_source_are_rejected(self):
        for key, output in [
            (("git", "-C", "/source", "rev-parse", "HEAD"), "a" * 40),
            (("git", "-C", "/source", "diff", "HEAD", "--name-only", "-z", "--"), "configure.ac\0"),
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
        self.assertEqual(["wsl.exe", "--distribution", "Ubuntu-26.04", "--cd", path, "--exec",
                          "/usr/bin/env", f"PATH={prepare.LINUX_PATH}"], passed[:8])
        self.assertIn(f"--with-android-ndk={path}", passed)
        self.assertNotIn("shell", run.call_args.kwargs)

    def test_build_uses_the_configured_makefile_and_bounded_parallelism(self):
        self.assertEqual(["/usr/bin/make", "-j8", "ENABLE_ANDROID_LOK=TRUE"], prepare.build_arguments(8))
        for jobs in (0, -1, 65):
            with self.subTest(jobs=jobs), self.assertRaises(prepare.BuildInputError):
                prepare.build_arguments(jobs)

    def test_long_build_streams_output_without_changing_exit_status(self):
        with mock.patch.object(prepare.subprocess, "run", return_value=subprocess.CompletedProcess([], 7, None, None)) as run:
            result = prepare.Host("Ubuntu-26.04").run(prepare.build_arguments(8), cwd="/source", stream=True)
        self.assertFalse(run.call_args.kwargs["capture_output"])
        self.assertEqual(7, result.returncode)
        self.assertEqual("", result.stdout)

    def test_new_patch_is_required_without_reapplying_the_existing_patch(self):
        patches = prepare.source_patches(self.lock)
        for new in self.lock["additional_patches"]:
            with self.subTest(new=new["source_path"]):
                applied = [patch for patch in patches if patch is not new]
                host = FakeHost({
                    ("git", "-C", "/source", "diff", "HEAD", "--name-only", "-z", "--"): (0,
                        "".join(patch["source_path"] + "\0" for patch in applied)),
                    ("sha256sum", "--", "/source/" + new["source_path"]): (0, new["upstream_sha256"] + "  source"),
                })
                states = prepare.source_patch_states(host, self.lock, "/source")
                for patch in applied:
                    self.assertEqual("applied", states[patch["source_path"]])
                self.assertEqual("required", states[new["source_path"]])
                # 校验拒绝仅应用了一半的单份补丁，不能借支持多补丁续接放行任意工作树。
                host.overrides[("sha256sum", "--", "/source/" + new["source_path"])] = (0, "0" * 64 + "  source")
                with self.assertRaises(prepare.BuildInputError):
                    prepare.source_patch_states(host, self.lock, "/source")

    def test_duplicate_patch_targets_are_rejected(self):
        invalid = dict(self.lock, additional_patches=[self.lock["source_patch"]])
        with mock.patch.object(Path, "read_text", return_value=json.dumps(invalid)):
            with self.assertRaises(prepare.BuildInputError):
                prepare.load_lock(Path("unused"))

    def test_link_patch_is_accepted_by_real_git_away_from_end_of_file(self):
        # Make recipe 的 context 前有空格+Tab；重写补丁表示时不能把中间 hunk 误做 EOF hunk。
        patch = prepare.locked_patch_file(self.lock["additional_patches"][0])
        lines = patch.splitlines(keepends=True)
        header = next(index for index, line in enumerate(lines) if line.startswith(b"@@"))
        body = lines[header + 1:]
        before = b"".join(line[1:] for line in body if line.startswith((b" ", b"-")))
        after = b"".join(line[1:] for line in body if line.startswith((b" ", b"+")))
        prefix = b"# preceding make rule\n" * 59
        suffix = b"\t# following recipe must remain\n"
        with tempfile.TemporaryDirectory() as temp:
            target = Path(temp) / self.lock["additional_patches"][0]["source_path"]
            target.parent.mkdir(parents=True)
            target.write_bytes(prefix + before + suffix)
            for reverse, expected in ((False, after), (True, before)):
                arguments = ["git", "-c", "core.autocrlf=false", "apply", "--whitespace=error-all"] + (["--reverse"] if reverse else [])
                result = subprocess.run(arguments + ["-"], input=patch, cwd=temp, capture_output=True)
                self.assertEqual(0, result.returncode, result.stderr.decode())
                self.assertEqual(prefix + expected + suffix, target.read_bytes())

    def test_wsl_calls_pin_a_linux_path_so_windows_tools_cannot_change_configure(self):
        # PATH 中出现 mingw64 会让 configure.ac 误判为 Windows 构建并索要 strawberry-perl。
        with mock.patch.object(prepare.subprocess, "run") as run:
            prepare.Host("Ubuntu-26.04").run(["/bin/sh", "./autogen.sh"], cwd="/source")
        passed = run.call_args.args[0]
        self.assertIn(f"PATH={prepare.LINUX_PATH}", passed)
        self.assertNotIn("mingw64", prepare.LINUX_PATH)
        self.assertFalse(any(entry.startswith("/mnt/") for entry in prepare.LINUX_PATH.split(":")))

    def test_autogen_runs_through_an_explicit_interpreter(self):
        # autogen.sh 无 shebang，wsl --exec 直接执行会失败；解释器必须显式给出。
        arguments = prepare.configure_arguments(self.lock, "/ndk", "/sdk", 8)
        self.assertEqual(["/bin/sh", "./autogen.sh"], arguments[:2])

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

    def test_unpatched_source_needs_explicit_action_and_does_not_write(self):
        patch = self.lock["source_patch"]
        report, host = self.inspect({
            ("git", "-C", "/source", "diff", "HEAD", "--name-only", "-z", "--"): (0,
                "".join(p["source_path"] + "\0" for p in self.lock["additional_patches"])),
            ("sha256sum", "--", "/source/" + patch["source_path"]): (0, patch["upstream_sha256"] + "  source"),
        })
        self.assertFalse(report["ready"])
        self.assertEqual("required", report["facts"]["source_patch"])
        self.assertFalse(any("apply" in call[0] for call in host.calls))

    def test_bad_digest_symlink_and_mode_change_reject_configure(self):
        for key, value in [
            (("sha256sum", "--", "/source/desktop/source/lib/init.cxx"), (0, "a" * 64 + " source")),
            (("sha256sum", "--", "/source/desktop/source/lib/init.cxx"), (0, "")),
            (("test", "-L", "/source/desktop/source"), (0, "")),
            (("git", "-C", "/source", "diff", "HEAD", "--summary", "--"), (0, "mode change")),
        ]:
            with self.subTest(key=key):
                report, _ = self.inspect({key: value})
                self.assertFalse(report["ready"])

    def test_patch_file_and_lock_tampering_are_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            path = directory / self.lock["source_patch"]["path"]
            path.parent.mkdir(parents=True)
            path.write_bytes(b"invalid")
            with self.assertRaises(prepare.BuildInputError):
                prepare.locked_patch(self.lock, directory)
        for key, value in [("sha256", "a"), ("path", "../outside"), ("source_path", "/tmp/other"),
                           ("source_path", "desktop/../other"), ("path", "C:\\outside")]:
            invalid = dict(self.lock, source_patch=dict(self.lock["source_patch"], **{key: value}))
            with self.subTest(key=key, value=value), mock.patch.object(Path, "read_text", return_value=json.dumps(invalid)):
                with self.assertRaises(prepare.BuildInputError):
                    prepare.load_lock(Path("unused"))

    def test_patch_input_is_binary_and_not_shell_text(self):
        content = b"a\nb\n"
        with mock.patch.object(prepare.subprocess, "run", return_value=subprocess.CompletedProcess([], 0, b"ok", b"")) as run:
            result = prepare.Host("Ubuntu-26.04").run(["git", "apply", "-"], input_bytes=content)
        self.assertEqual(content, run.call_args.kwargs["input"])
        self.assertNotIn("text", run.call_args.kwargs)
        self.assertEqual("ok", result.stdout)

    def test_real_git_apply_is_idempotent_and_preserves_unrelated_work(self):
        # 用真实 git 验证应用、重复执行和拒绝覆盖；仅模拟 Linux 文件探测以便 Windows CI 运行。
        class LocalHost(prepare.Host):
            def __init__(self):
                super().__init__(None)

            def run(self, arguments, cwd=None, input_bytes=None):
                if arguments[0:2] == ["test", "-L"]:
                    return subprocess.CompletedProcess(arguments, 0 if Path(arguments[2]).is_symlink() else 1, "", "")
                if arguments[0] == "sha256sum":
                    value = hashlib.sha256(Path(arguments[2]).read_bytes()).hexdigest()
                    return subprocess.CompletedProcess(arguments, 0, value + "  source", "")
                return super().run(arguments, cwd, input_bytes)

        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            original = b"first\nold\nlast\n"
            modified = b"first\nnew\nlast\n"
            target = root / "desktop/source/lib/init.cxx"
            target.parent.mkdir(parents=True)
            target.write_bytes(original)
            (root / "other.txt").write_bytes(b"original\n")
            host = LocalHost()
            for arguments in (["init", "--quiet"], ["config", "core.autocrlf", "false"], ["add", "."],
                              ["-c", "user.name=Test", "-c", "user.email=test@example.invalid", "-c", "commit.gpgsign=false", "commit", "--quiet", "-m", "fixture"]):
                result = host.run(["git", "-C", temp] + arguments)
                self.assertEqual(0, result.returncode, result.stderr)
            patch = b"diff --git a/desktop/source/lib/init.cxx b/desktop/source/lib/init.cxx\n--- a/desktop/source/lib/init.cxx\n+++ b/desktop/source/lib/init.cxx\n@@ -1,3 +1,3 @@\n first\n-old\n+new\n last\n"
            lock = dict(self.lock, additional_patches=[], commit=host.run(["git", "-C", temp, "rev-parse", "HEAD"]).stdout.strip(),
                source_patch=dict(self.lock["source_patch"], upstream_sha256=hashlib.sha256(original).hexdigest(),
                    patched_sha256=hashlib.sha256(modified).hexdigest()))
            with mock.patch.object(prepare, "locked_patch", return_value=patch):
                self.assertEqual("required", prepare.source_patch_state(host, lock, temp))
                self.assertEqual("applied", prepare.apply_source_patch(host, lock, temp))
                self.assertEqual(modified, target.read_bytes())
                self.assertEqual("applied", prepare.apply_source_patch(host, lock, temp))
                (root / "other.txt").write_bytes(b"user edit\n")
                with self.assertRaises(prepare.BuildInputError):
                    prepare.apply_source_patch(host, lock, temp)
                self.assertEqual(b"user edit\n", (root / "other.txt").read_bytes())
                self.assertEqual(modified, target.read_bytes())

    @skipUnless(os.environ.get("KIYORI_OFFICE_TEST_WSL"), "显式选择 WSL 后才运行宿主集成检查")
    def test_real_wsl_preserves_literal_arguments_without_shell_expansion(self):
        literal = "/source/with space;$KIYORI_OFFICE_UNSET_LITERAL"
        host = prepare.Host(os.environ["KIYORI_OFFICE_TEST_WSL"])
        result = host.run(["printf", "%s", literal])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(literal, result.stdout)
