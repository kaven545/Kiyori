from __future__ import annotations

import json
import re
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "tools" / "example_packages"))

from sync_example_packages import (  # noqa: E402
    _manifest_runtime_files,
    _npm_executable,
    _pack_toolpkg_folder,
    _read_whitelist_file,
    _resolve_plan_item_from_roots,
    _prebuild_examples,
    _prebuild_planned_child_names,
    _collect_all_example_items,
    _compute_file_sha256,
    _delete_unplanned_outputs,
    _hot_reload_packages,
    _sync_outputs,
    plan_outputs,
    SyncPlanItem,
)


class PackageOutputIsolationTest(unittest.TestCase):
    def setUp(self) -> None:
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        self.examples = self.root / "extensions"
        self.examples.mkdir()
        self.assets = self.root / "apps/android/src/main/assets/packages"
        self.assets.mkdir(parents=True)
        self.whitelist = self.root / "tools/example_packages/packages_whitelist.txt"
        self.whitelist.parent.mkdir(parents=True)
        self.whitelist.write_text("release.js\n", encoding="utf-8")
        (self.examples / "tsconfig.json").write_text("{}", encoding="utf-8")
        (self.examples / "release.js").write_bytes(b"release")
        (self.examples / "demo.js").write_bytes(b"demo")
        (self.assets / "release.js").write_bytes(b"before")

    def test_alternating_modes_only_publish_default_js_and_keep_separate_state(self) -> None:
        custom = self.root / "custom.json"
        custom.write_text('["demo.js"]', encoding="utf-8")
        normal = plan_outputs(self.root, "normal")
        testing = plan_outputs(self.root, "test")
        extra = plan_outputs(self.root, "normal", include=("demo.js",))
        selected = plan_outputs(self.root, "normal", whitelist=custom)
        self.assertEqual(len({p.state_dir for p in (normal, testing, extra, selected)}), 4)
        for generation in (b"release", b"edited"):
            (self.examples / "release.js").write_bytes(generation)
            original = (self.assets / "release.js").read_bytes()
            for layout in (testing, extra, selected):
                _sync_outputs(self.root, layout, dry_run=False)
                self.assertEqual(b"demo", (layout.packages_dir / "demo.js").read_bytes())
                self.assertEqual(original, (self.assets / "release.js").read_bytes())
                self.assertEqual({"release.js"}, {path.name for path in self.assets.iterdir()})
            _sync_outputs(self.root, normal, dry_run=False)
            self.assertEqual(generation, (self.assets / "release.js").read_bytes())
            self.assertEqual({"release.js"}, {path.name for path in normal.packages_dir.iterdir()})

    def test_preflight_rejects_missing_input_and_conflicting_names(self) -> None:
        nested = self.examples / "another"
        nested.mkdir()
        (nested / "release.js").write_bytes(b"conflict")
        for selection in ("missing.js", "another/release.js", "../release.js"):
            with self.subTest(selection=selection), self.assertRaises((FileNotFoundError, ValueError)):
                plan_outputs(self.root, "normal", include=(selection,))
        self.whitelist.unlink()
        with self.assertRaises(FileNotFoundError):
            plan_outputs(self.root, "normal")
        self.assertFalse((self.root / "build").exists())
        self.assertEqual(b"before", (self.assets / "release.js").read_bytes())

    def test_staging_path_cannot_redirect_into_assets(self) -> None:
        try:
            (self.root / "build").symlink_to(self.assets, target_is_directory=True)
        except OSError as error:
            self.skipTest(f"directory symlinks unavailable: {error}")
        with self.assertRaisesRegex(ValueError, "Unsafe package output"):
            plan_outputs(self.root, "test")
        self.assertEqual([self.assets / "release.js"], list(self.assets.iterdir()))

    def test_only_selected_managed_output_is_rebuilt_after_lock_change(self) -> None:
        (self.examples / "release.ts").write_bytes(b"source")
        lock = self.root / "package-lock.json"
        lock.write_bytes(b"first")
        normal = plan_outputs(self.root, "normal")
        with patch("sync_example_packages._run_checked_command") as run:
            _sync_outputs(self.root, normal, dry_run=False)
            _sync_outputs(self.root, normal, dry_run=False)
            self.assertEqual(1, run.call_count)
            lock.write_bytes(b"second")
            _sync_outputs(self.root, normal, dry_run=False)
            self.assertEqual(2, run.call_count)
            (self.assets / "release.js").write_bytes(b"manual edit")
            with self.assertRaisesRegex(ValueError, "changed independently"):
                _sync_outputs(self.root, normal, dry_run=False)
            self.assertEqual(b"manual edit", (self.assets / "release.js").read_bytes())

    def test_switching_back_rebuilds_shared_js_when_only_ts_was_restored(self) -> None:
        source = self.examples / "release.ts"
        shared = self.examples / "release.js"
        source.write_bytes(b"A")
        normal = plan_outputs(self.root, "normal")
        testing = plan_outputs(self.root, "test")

        def emit(*args, **kwargs):
            shared.write_bytes(b"compiled-" + source.read_bytes())

        with patch("sync_example_packages._run_checked_command", side_effect=emit) as run:
            _sync_outputs(self.root, normal, dry_run=False)
            source.write_bytes(b"B")
            _sync_outputs(self.root, testing, dry_run=False)
            self.assertEqual(b"compiled-B", shared.read_bytes())
            self.assertEqual(b"compiled-A", (self.assets / "release.js").read_bytes())
            source.write_bytes(b"A")
            _sync_outputs(self.root, normal, dry_run=False)
            _sync_outputs(self.root, normal, dry_run=False)
            self.assertEqual(3, run.call_count)
        self.assertEqual(b"compiled-A", (self.assets / "release.js").read_bytes())
        self.assertEqual(b"compiled-B", (testing.packages_dir / "release.js").read_bytes())

    def test_mixed_source_assets_and_modified_cache_fail_closed(self) -> None:
        normal = plan_outputs(self.root, "normal")
        unexpected = self.assets / "extra.toolpkg"
        unexpected.write_bytes(b"unowned")
        with self.assertRaisesRegex(ValueError, "Unexpected production asset"):
            _sync_outputs(self.root, normal, dry_run=False)
        self.assertEqual(b"unowned", unexpected.read_bytes())
        self.assertEqual(b"before", (self.assets / "release.js").read_bytes())

        testing = plan_outputs(self.root, "test")
        _sync_outputs(self.root, testing, dry_run=False)
        modified = testing.packages_dir / "demo.js"
        modified.write_bytes(b"external edit")
        with self.assertRaisesRegex(ValueError, "modified staging"):
            _sync_outputs(self.root, testing, dry_run=False)
        self.assertEqual(b"external edit", modified.read_bytes())

    def test_late_archive_failure_never_publishes_earlier_js_and_dry_run_is_read_only(self) -> None:
        package = self.examples / "bundle"
        package.mkdir()
        (package / "manifest.json").write_text('{"main":"main.js"}', encoding="utf-8")
        (package / "tsconfig.json").write_text("{}", encoding="utf-8")
        (package / "main.js").write_bytes(b"bundle")
        self.whitelist.write_text("release.js\nbundle\n", encoding="utf-8")
        normal = plan_outputs(self.root, "normal")
        with patch("sync_example_packages._run_checked_command"), patch(
            "sync_example_packages._iter_files_for_pack", return_value=[package / "manifest.json", package / "main.js"]
        ):
            _sync_outputs(self.root, normal, dry_run=True)
            self.assertFalse(normal.state_dir.exists())
            with patch("sync_example_packages._pack_toolpkg_folder", side_effect=OSError("full")):
                with self.assertRaises(OSError):
                    _sync_outputs(self.root, normal, dry_run=False)
            self.assertEqual(b"before", (self.assets / "release.js").read_bytes())
            self.assertFalse(normal.packages_dir.exists())
            _sync_outputs(self.root, normal, dry_run=False)
        self.assertTrue(zipfile.is_zipfile(normal.packages_dir / "bundle.toolpkg"))
        self.assertFalse((self.assets / "bundle.toolpkg").exists())

    def test_unchanged_selection_cannot_delete_modified_or_unknown_files(self) -> None:
        testing = plan_outputs(self.root, "test")
        _sync_outputs(self.root, testing, dry_run=False)
        (self.examples / "demo.js").unlink()
        reduced = plan_outputs(self.root, "test")
        _sync_outputs(self.root, reduced, dry_run=False)
        self.assertFalse((reduced.packages_dir / "demo.js").exists())
        other = reduced.packages_dir / "private.js"
        other.write_bytes(b"retain")
        with self.assertRaises(ValueError):
            _sync_outputs(self.root, reduced, dry_run=False)
        self.assertEqual(b"retain", other.read_bytes())

    def test_hot_reload_always_reads_selected_outputs_and_never_deletes_across_scopes(self) -> None:
        normal = plan_outputs(self.root, "normal")
        testing = plan_outputs(self.root, "test")
        with patch("sync_example_packages._adb_command") as adb:
            for layout in (normal, testing, normal):
                _sync_outputs(self.root, layout, dry_run=False)
                adb.reset_mock()
                _hot_reload_packages(
                    state_dir=layout.state_dir, packages_dir=layout.packages_dir,
                    plans=list(layout.plans), device_serial="fixture",
                )
                pushed = {Path(call.args[2]) for call in adb.call_args_list if call.args[1] == "push"}
                self.assertEqual({layout.packages_dir / plan.destination_name for plan in layout.plans}, pushed)
                self.assertFalse(any("rm" in call.args for call in adb.call_args_list))


class ToolPkgRuntimeFilesTest(unittest.TestCase):
    def test_native_tool_scripts_survive_both_sync_modes(self) -> None:
        examples = REPO_ROOT / "extensions"
        roots = [examples, REPO_ROOT]
        modes = {
            "normal": _read_whitelist_file(REPO_ROOT / "tools/example_packages/packages_whitelist.txt"),
            "test": _collect_all_example_items(examples),
        }
        names = {"media_studio.js", "question_bank.js", "web_packager.js"}
        for mode, items in modes.items():
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as temporary:
                plans = [_resolve_plan_item_from_roots(roots, item) for item in items]
                destinations = {plan.destination_name for plan in plans if plan is not None}
                self.assertTrue(names <= destinations)
                packages = Path(temporary)
                for name in names:
                    (packages / name).write_bytes((examples / name).read_bytes())
                (packages / "retired.js").write_text("retired", encoding="utf-8")
                owned = {"retired.js": "old:" + _compute_file_sha256(packages / "retired.js")}
                self.assertEqual(1, _delete_unplanned_outputs(packages, destinations, owned=owned, dry_run=False))
                for name in names:
                    self.assertEqual((examples / name).read_bytes(), (packages / name).read_bytes())

    def test_copied_bundle_builds_its_source_project_and_invalidates_on_source_changes(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            examples = root / "extensions"
            child = examples / "bundle"
            child.mkdir(parents=True)
            (examples / "tsconfig.json").write_text("{}", encoding="utf-8")
            (child / "tsconfig.json").write_text("{}", encoding="utf-8")
            (child / "package.json").write_text('{"scripts":{"build":"node build.js"}}', encoding="utf-8")
            source = child / "index.ts"
            source.write_text("export const value = 1;", encoding="utf-8")
            plan = SyncPlanItem("copy", examples / "bundle.js", "bundle.js")
            plan.source.write_bytes(b"compiled bundle")
            state = {}
            self.assertEqual(_prebuild_planned_child_names(examples, [plan]), {"bundle"})
            with patch("sync_example_packages._run_checked_command") as run:
                _prebuild_examples(root, examples, [plan], dry_run=False, local_state=state)
                self.assertEqual(run.call_count, 2)
                self.assertEqual(run.call_args.args[0][-2:], ["run", "build"])
                self.assertEqual(run.call_args.kwargs["cwd"], child)
                run.reset_mock()
                _prebuild_examples(root, examples, [plan], dry_run=False, local_state=state)
                run.assert_not_called()
                plan.source.write_bytes(b"other selection")
                _prebuild_examples(root, examples, [plan], dry_run=False, local_state=state)
                self.assertEqual(run.call_count, 2)
                run.reset_mock()
                source.write_text("export const value = 2;", encoding="utf-8")
                _prebuild_examples(root, examples, [plan], dry_run=False, local_state=state)
                self.assertEqual(run.call_count, 2)

    def test_npm_executable_uses_windows_command_shim(self) -> None:
        self.assertEqual(_npm_executable("win32"), "npm.cmd")

    def test_npm_executable_uses_posix_command(self) -> None:
        self.assertEqual(_npm_executable("linux"), "npm")

    def test_production_copy_assets_match_their_whitelisted_sources(self) -> None:
        whitelist = _read_whitelist_file(
            REPO_ROOT / "tools" / "example_packages" / "packages_whitelist.txt"
        )
        source_roots = [REPO_ROOT / "extensions", REPO_ROOT]
        packages_dir = REPO_ROOT / "apps/android" / "src" / "main" / "assets" / "packages"

        for item in whitelist:
            with self.subTest(item=item):
                plan = _resolve_plan_item_from_roots(source_roots, item)
                self.assertIsNotNone(plan, f"Production ToolPkg whitelist item is missing: {item}")
                if plan is None or plan.mode != "copy":
                    continue

                destination = packages_dir / plan.destination_name
                self.assertTrue(
                    destination.is_file(),
                    f"Production ToolPkg asset is missing: {destination}",
                )
                self.assertEqual(
                    plan.source.read_bytes(),
                    destination.read_bytes(),
                    f"Production ToolPkg asset drifted from its source: {plan.destination_name}",
                )

    def test_code_runner_keeps_persistent_terminal_cwd_valid(self) -> None:
        source = (REPO_ROOT / "extensions" / "code_runner.ts").read_text(encoding="utf-8")

        self.assertIn('return `(cd ${directoryArgument} && ${command})`;', source)
        self.assertIn('executeSourceCommand(buildSubshellCommand(tempDirPath, `go build ${buildFlags} -o main main.go`), "go compile"', source)
        self.assertIn('executeSourceCommand(buildSubshellCommand(tempDirPath, `${RUST_TOOLCHAIN_ENV} && ${CARGO_MIRROR_ENV} && cargo build ${cargoFlags}`), "rust compile"', source)
        self.assertNotRegex(source, r'execute(?:Terminal|Source)Command\(`cd \$\{temp(?:DirPath|GoDir|RustDir)\}')

    def test_code_runner_python_environment_commands_use_stable_home(self) -> None:
        source = (REPO_ROOT / "extensions" / "code_runner.ts").read_text(encoding="utf-8")

        self.assertGreaterEqual(source.count("executeFromHome("), 8)
        self.assertIn("const exists = await executeFromHome", source)
        self.assertIn("await pythonEnvironmentDir()", source)
        self.assertIn("venvs/code-runner/current", source)
        self.assertIn("runner-python", source)
        self.assertNotIn("python3 -m venv", source)
        self.assertNotIn("rustup default stable", source)
        self.assertIn("const r2 = await executeFromHome", source)
        self.assertIn("const result = await executeFromHome", source)
        self.assertIn('executeSourceCommand(`${pythonBin} -u ${pythonFlags} --', source)
        self.assertIn('await Tools.Files.write(path, normalized, false, "linux")', source)
        self.assertNotIn("executeTerminalCommand(`${pythonBin} ${pythonFlags} '${escapedTempFilePath}'", source)

    def test_code_runner_rust_requires_rustc_and_cargo_from_one_explicit_path(self) -> None:
        source = (REPO_ROOT / "extensions" / "code_runner.ts").read_text(encoding="utf-8")

        self.assertIn('const RUST_TOOLCHAIN_ENV = \'export PATH="$HOME/.cargo/bin:$PATH"\';', source)
        self.assertIn("rustc --version && cargo --version", source)
        self.assertGreaterEqual(source.count("${RUST_TOOLCHAIN_ENV} && ${CARGO_MIRROR_ENV} && cargo build"), 3)

    def test_code_runner_source_writes_do_not_pass_through_pty(self) -> None:
        source = (REPO_ROOT / "extensions" / "code_runner.ts").read_text(encoding="utf-8")

        self.assertNotIn("buildWriteFileCommand", source)
        self.assertNotIn("__CODE_RUNNER_FILE_", source)
        self.assertIn("if (!result.successful)", source)

    def test_code_runner_javascript_files_use_ubuntu_and_capture_completion_values(self) -> None:
        source = (REPO_ROOT / "extensions" / "code_runner.ts").read_text(encoding="utf-8")

        self.assertIn("return eval(${JSON.stringify(script)});", source)
        self.assertIn("const executeFunctionBody = new Function('console'", source)
        self.assertIn("const fileResult = await executeTerminalCommand(`cat '${escapedPath}'`);", source)
        self.assertNotIn("Tools.Files.read(filePath)", source)

    def test_terminal_manager_passes_host_timezone_to_every_isolated_ubuntu_entry(self) -> None:
        terminal = REPO_ROOT / "libraries/terminal/src/main/java/com/ai/assistance/operit/terminal"
        source = (terminal / "TerminalManager.kt").read_text(encoding="utf-8")

        self.assertIn("val hostTimeZone = TimeZone.getDefault().id", source)
        self.assertRegex(source, r"renderLoginUbuntuBlock\([^)]*\bhostTimeZone\s*=\s*hostTimeZone,")
        # 探测和实际登录分属两个脚本。每条清空环境的命令都必须单独传入宿主时区。
        for file, minimum in (("TerminalManager.kt", 3), ("TerminalStartScript.kt", 2)):
            script = (terminal / file).read_text(encoding="utf-8").replace("\\\n", " ")
            entries = [line for line in script.splitlines() if "/usr/bin/env -i" in line]
            self.assertGreaterEqual(len(entries), minimum, file)
            for entry in entries:
                environment = entry.split("/usr/bin/env -i", 1)[1].split(" /bin/bash", 1)[0]
                self.assertEqual(environment.split().count("TZ=$hostTimeZone"), 1, file)

    def test_super_admin_uses_typed_timeouts_and_unique_background_sessions(self) -> None:
        source = (REPO_ROOT / "extensions" / "super_admin.ts").read_text(encoding="utf-8")

        self.assertRegex(source, r'"name": "background"[\s\S]*?"type": "boolean"')
        self.assertRegex(source, r'"name": "timeoutMs"[\s\S]*?"type": "number"')
        self.assertIn("function parseTimeout(timeoutMs: number | undefined, defaultTimeoutMs: number): number", source)
        self.assertIn("Number.isInteger(timeoutMs)", source)
        self.assertIn("backgroundSessionSequence += 1", source)
        # The bridge may transport booleans as strings. Reject non-boolean text before execution.
        self.assertIn('typeof params.background === "boolean"', source)
        self.assertIn('typeof params.background === "string"', source)
        self.assertIn('const lowered = params.background.trim().toLowerCase()', source)
        self.assertIn('if (lowered === "true") background = true;', source)
        self.assertIn('else if (lowered === "false") background = false;', source)
        self.assertIn('else throw new Error("background必须是布尔值")', source)
        self.assertIn("const isBackground = background === true;", source)
        self.assertIn(r"/^\d+$/.test(params.timeoutMs.trim())", source)
        self.assertIn("isBackground && timeoutMs !== undefined", source)
        self.assertIn("timeoutMsIgnored = parseTimeout(timeoutMs, MIN_TIMEOUT_MS)", source)
        self.assertIn(
            'await Tools.System.terminal.exec(sessionId, command, undefined, { timeoutPolicy: "none" });',
            source,
        )
        # 同一条命令只执行一次；失败输出由 executeTerminalWithDetails 保留，不能为取证重发。
        self.assertEqual(source.count("await Tools.System.terminal.exec(sessionId, command, timeout)"), 1)
        self.assertIn("async function executeTerminalWithDetails", source)
        self.assertIn('timeoutPolicy: timeoutMsIgnored === undefined ? "none" : "ignored"', source)
        self.assertIn("waitScope: \"shell_idle\"", source)
        self.assertIn("output_bytes", source)
        self.assertIn("output_lines", source)
        self.assertIn("output_is_preview", source)
        self.assertIn("params.input.length === 0", source)

    def test_sensitive_toolpkg_values_are_not_written_to_internal_console_logs(self) -> None:
        super_admin = (REPO_ROOT / "extensions" / "super_admin.ts").read_text(encoding="utf-8")
        file_converter = (REPO_ROOT / "extensions" / "file_converter.ts").read_text(encoding="utf-8")

        self.assertIn("describeSensitiveTextForLog(command)", super_admin)
        self.assertNotIn("执行终端命令: ${command}", super_admin)
        self.assertNotIn("执行Shell命令: ${command}", super_admin)
        self.assertNotIn("console.error(error.stack)", super_admin)

        self.assertIn("describeSensitiveTextForLog(converter.command)", file_converter)
        self.assertNotIn("apt-get", file_converter)
        self.assertIn("open_environment_setup", file_converter)
        self.assertIn("E_ENV_MISSING", file_converter)
        self.assertNotIn("Executing conversion command: ${converter.command}", file_converter)
        self.assertNotIn("Output: ${updateResult.output}", file_converter)
        self.assertNotIn("${installResult.output}", file_converter)
        self.assertNotIn('console.error(`Function ${func.name} failed: ${message}`, error)', file_converter)

    def test_ignored_runtime_files_are_included_in_archive(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            repository = Path(directory)
            subprocess.run(
                ["git", "init", "-b", "main"],
                cwd=repository,
                check=True,
                capture_output=True,
            )
            package = repository / "example"
            package.mkdir()
            (package / "modules").mkdir()
            (package / '.gitignore').write_text("main.js\nmodules/\n", encoding="utf-8")
            (package / "manifest.json").write_text(
                json.dumps(
                    {
                        "toolpkg_id": "com.operit.test",
                        "main": "main.js",
                        "wasm_modules": [{"id": "core", "path": "modules/core.wasm"}],
                    }
                ),
                encoding="utf-8",
            )
            (package / "main.js").write_text("exports.test = true;\n", encoding="utf-8")
            (package / "modules" / "core.wasm").write_bytes(b"\x00asm")
            archive = repository / "example.toolpkg"

            _pack_toolpkg_folder(repository, package, archive)

            with zipfile.ZipFile(archive) as stream:
                names = set(stream.namelist())
            self.assertIn("main.js", names)
            self.assertIn("modules/core.wasm", names)

    def test_missing_runtime_file_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            package = Path(directory)
            (package / "manifest.json").write_text(
                json.dumps({"toolpkg_id": "com.operit.test", "main": "dist/main.js"}),
                encoding="utf-8",
            )

            with self.assertRaisesRegex(FileNotFoundError, "Missing ToolPkg runtime file"):
                _manifest_runtime_files(package)

    def test_runtime_path_cannot_escape_package(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            package = Path(directory)
            (package / "manifest.json").write_text(
                json.dumps({"toolpkg_id": "com.operit.test", "main": "../outside.js"}),
                encoding="utf-8",
            )

            with self.assertRaisesRegex(ValueError, "escapes the package directory"):
                _manifest_runtime_files(package)

    def test_runtime_symlink_cannot_escape_package(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "package"
            package.mkdir()
            outside = root / "outside.js"
            outside.write_text("outside\n", encoding="utf-8")
            (package / "main.js").symlink_to(outside)
            (package / "manifest.json").write_text(
                json.dumps({"toolpkg_id": "com.operit.test", "main": "main.js"}),
                encoding="utf-8",
            )

            with self.assertRaisesRegex(ValueError, "symbolic link"):
                _manifest_runtime_files(package)


if __name__ == "__main__":
    unittest.main()
