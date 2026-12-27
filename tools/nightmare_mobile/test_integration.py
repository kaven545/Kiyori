from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import integration as subject
from ui_adaptation import adapt, adapt_values, adapt_diagnostics


class IntegrationTest(unittest.TestCase):
    def test_production_ui_adaptations_are_complete_and_keep_sources_pristine(self):
        root = subject.MODULE / "upstream/app/src/main"
        # Exercise every production file, including structural guards, without relying on
        # a stale generated build or a fixture which mirrors the replacement implementation.
        before = subject.entries(root)
        sources = {p.relative_to(root).as_posix(): adapt(p, p.read_text(encoding="utf-8"))
                   for p in root.rglob("*.kt") if "cpp" not in p.relative_to(root).parts}
        all_ui = "\n".join(t for p, t in sources.items() if "/ui/" in p or "/canvas/" in p)
        for marker in ("buymeacoffee.com", "COFFEE_URL", "SupportDialog", "support_coffee", "brand_logo", '"v$version"'):
            self.assertNotIn(marker, all_ui)
        main = sources["java/com/abrah/nightmare/MainActivity.kt"]
        self.assertLess(main.index("setContent {"), main.index("private suspend fun prepareImageGeneration(app: android.app.Application)"))
        self.assertLess(main.index("private suspend fun prepareImageGeneration(app: android.app.Application)"), main.index("SelectedModel.load("))
        self.assertLess(main.index("SelectedModel.load("), main.index("ModelCatalog.refreshInstalled("))
        self.assertLess(main.index("ModelCatalog.refreshInstalled("), main.index("Prefs.load("))
        self.assertIn("Dispatchers.IO", main)
        self.assertIn("GenerationPreparation.await(app, ::prepareImageGeneration)", main)
        self.assertNotIn("this@MainActivity", main)
        self.assertIn("pendingOps::takeIfCurrent", main)
        # Root navigation must have exactly two full-page hosts; transient editor sheets
        # remain sheets. Counts use the existing owner rather than a parallel disk scan.
        self.assertEqual(main.count(".Page("), 2)
        self.assertIn("overlay = sidebar, fixedHeader = true", main)
        self.assertIn('flowPicker.launch(arrayOf("application/json", "application/octet-stream"))', main)
        self.assertEqual(main.count("val flowPicker ="), 1)
        self.assertEqual(main.count("vm.importOpen = true"), 1)
        self.assertNotIn("modelsAction =", main)
        library = sources["java/com/abrah/nightmare/ui/LibraryScreen.kt"]
        self.assertNotIn("modelsAction", library)
        self.assertNotIn("flowsAction", library)
        self.assertIn("modelCount = vm.modelRows.count { it.installed }", main)
        self.assertIn("flowCount = vm.savedWorkflows.size", main)
        self.assertIn("resultCount = vm.kept.size", main)
        self.assertIn("onDeviceInfo = { vm.setDeviceInfoVisible(true) }", main)
        canvas = sources["java/com/abrah/nightmare/canvas/CanvasScreen.kt"]
        self.assertNotIn("ViewsInfoDialog", canvas)
        self.assertIn("CanvasViewMenu(", canvas)
        self.assertNotIn("LockButton(", canvas)
        self.assertIn("ViewSwitch(picked, go, hideChat)", canvas)
        viewport = sources["java/com/abrah/nightmare/canvas/CanvasState.kt"]
        self.assertIn("focus == null || it.id == focus", viewport)
        self.assertIn("framePending = view == null", viewport)
        self.assertIn("zoomLocked || panLocked", viewport)
        self.assertIn("Icons.Outlined.Memory", canvas)
        self.assertIn("Icons.Outlined.Save", canvas)
        self.assertNotIn("Icons.Outlined.Collections", canvas)
        self.assertIn('.TopBar(stringResource(R.string.kiyori_gen_title), onMenu)', canvas)
        self.assertIn('contentDescription = stringResource(R.string.kiyori_gen_device_info)', canvas)
        # Algorithms, JNI and storage must be byte-equivalent apart from existing integration
        # rewrites; the UI transform has no authority to edit these owners.
        for name in ("Executor.kt", "ModelStorage.kt", "ImageSaver.kt", "Graph.kt"):
            path = root / "java/com/abrah/nightmare" / name
            self.assertEqual(adapt(path, path.read_text(encoding="utf-8")), path.read_text(encoding="utf-8"))
        # The ViewModel gains the reviewed sidebar/quick-picker region and a refresh revision;
        # everything outside this reviewed presentation scope must remain byte-equivalent.
        original = (root / "java/com/abrah/nightmare/HarnessViewModel.kt").read_text(encoding="utf-8")
        owner = sources["java/com/abrah/nightmare/HarnessViewModel.kt"]
        old_start = original.index("    fun refreshWorkflows()")
        old_end = original.index("    /**", old_start)
        new_start = owner.index("    private var workflowSummaryRevision")
        new_end = owner.index("    /**", new_start)
        restored = owner[:new_start] + original[old_start:old_end] + owner[new_end:]
        restored = restored.replace("    fun refreshResults() {\n        resultSummaryRevision++\n", "    fun refreshResults() {\n")
        # A delete failure must keep the draft/current name; this is the only existing
        # mutation widened in this increment. Everything outside its guard stays original.
        start = restored.index("    fun deleteSaved(name: String)")
        end = restored.index('        dropDraft("saved:$name")', start)
        self.assertIn('if (!store.delete(name))', restored[start:end])
        self.assertIn('workflowError = null', restored[start:end])
        restored = restored[:start] + '    fun deleteSaved(name: String) {\n        store.delete(name)\n' + restored[end:]
        restored = restored.replace('        if (spec.id == SelectedModel.id && quickModelRows.any { it.selected && it.spec.id == spec.id }) return',
                                    '        if (spec.id == SelectedModel.id) return')
        # Exit diagnostic handoff moved from VM constructor IO into GenerationPreparation.peek().
        self.assertEqual(owner.count('crashReport = com.abrah.nightmare.embedded.GenerationPreparation.peek()'), 1)
        init_block = owner[owner.index('    init {\n'):]
        self.assertLess(
            init_block.index('crashReport = com.abrah.nightmare.embedded.GenerationPreparation.peek()'),
            init_block.index('        refreshModels()'),
        )
        restored = restored.replace(
            '        crashReport = com.abrah.nightmare.embedded.GenerationPreparation.peek()',
            '        crashReport = runCatching { CrashReport.pending(app) }.getOrNull()',
        )
        # Diagnostics are a separate reviewed observation layer. The rest of the
        # owner still has to match upstream after removing the presentation edits.
        self.assertEqual(adapt_diagnostics(Path("HarnessViewModel.kt"), original), restored)
        # 从同一锁定来源重复适配。诊断身份必须先于任何可能失败的快照求值。
        self.assertEqual(owner, adapt(root / "java/com/abrah/nightmare/HarnessViewModel.kt", original))
        run = owner[owner.index("    private fun run(\n"):]
        run = run[:run.index("                runJob = null")]
        self.assertEqual(1, run.count("generationLogs.openRecord("))
        self.assertEqual(1, run.count("generationLogs.finishRecord("))
        self.assertNotIn("generationLogs.begin(", run)
        self.assertNotIn("generationLogs.end(", run)
        events = [
            'val diagnosticId = if (label == "health") null else generationLogs.openRecord(label)',
            'if (diagnosticId != null) generationLogs.attachSnapshot(diagnosticId) {',
            'workflow = canvas.workflow.toJson(nodeTypes)',
            'modelSummary = quickModelRows.filter',
            'GenerationLogStore.environment(getApplication())',
            'runJob = viewModelScope.launch {',
            'val resourceSampling = if (diagnosticId != null) launch(Dispatchers.IO)',
            'catch (e: kotlinx.coroutines.CancellationException)',
            'cancelled = true',
            'throw e',
            'diagnosticFailure = e.stackTraceToString()',
            '} finally {',
            'kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {',
            'resourceSampling?.cancel()',
            'resourceSampling?.join()',
            'if (diagnosticId != null) generationLogs.finishRecord(diagnosticId,',
            'busy = false',
        ]
        positions = [run.index(event) for event in events]
        self.assertEqual(sorted(positions), positions)
        self.assertIn('GenerationLogScreen(vm.generationLogs)', main)
        self.assertIn('GenerationLogButton(onOpenLogs, logSelected)', canvas)
        self.assertNotIn('if (logsVisible) com.abrah.nightmare.embedded.GenerationLogScreen', main)
        self.assertIn('logContent = if (logsVisible)', main)
        canvas = sources['java/com/abrah/nightmare/canvas/CanvasScreen.kt']
        self.assertIn('mainView.isCanvas && !logSelected', canvas)
        log_panel = canvas[canvas.index('    if (logContent != null) {'):]
        self.assertNotIn('PointerEventPass.Final', log_panel)
        self.assertIn('onHome = { logsVisible = false;', main)
        self.assertIn('fixedHeader = true, onMenu = { drawerOpen = true }', main)
        backend = sources['java/com/abrah/nightmare/BackendProcess.kt']
        self.assertLess(backend.index('GenerationLogStore.get(it).append("后端", line)'), backend.index('output.addFirst(line)'))
        self.assertLess(owner.index('generationLogs.append("应用", text, error = bad)'), owner.index('log.add(0, LogLine'))
        self.assertIn('vm.quickModelRows, vm.working, vm::switchInstalledModel', main)
        self.assertIn('.Preview(onDismiss = vm::closeResult)', main)
        results = sources['java/com/abrah/nightmare/ui/ResultsScreen.kt']
        self.assertIn('GridCells.Fixed(4)', results)
        self.assertIn('private val RESULT_GRID_GAP = 2.dp', results)
        picture = results[results.index('(imageFor(item.id) ?: thumbnailFor(item.id))?.let'):]
        self.assertIn('.viewerViewport(top = roomTop, bottom = roomBottom)', picture)
        self.assertLess(picture.index('.viewerZoom('), picture.index('Image('))
        drawing = canvas[canvas.index('internal fun Modifier.viewerPicture('):]
        self.assertIn('this.viewerViewport(chromeless, top, bottom)', drawing)
        self.assertIn('internal fun Modifier.viewerViewport(', drawing)
        self.assertIn('resourceSampling?.join()', owner)
        models = sources['java/com/abrah/nightmare/ui/ModelsScreen.kt']
        self.assertLess(models.index('ModelBrowserHeader('), models.index('        LazyColumn('))
        self.assertNotIn('item { SearchBox(query', models)
        self.assertIn('onMoveWorkflow = vm::moveSavedWorkflow', main)
        workflow = sources['java/com/abrah/nightmare/canvas/WorkflowIo.kt']
        original_workflow = (root / 'java/com/abrah/nightmare/canvas/WorkflowIo.kt').read_text(encoding='utf-8')
        self.assertEqual(workflow[:workflow.index('class WorkflowStore(')],
                         original_workflow[:original_workflow.index('class WorkflowStore(')])
        self.assertEqual(workflow[workflow.index('/** One of the user\'s saved graphs'):],
                         original_workflow[original_workflow.index('/** One of the user\'s saved graphs'):])
        self.assertEqual(subject.entries(root), before)

    def test_all_locales_remove_sponsorship_but_preserve_existing_storage_paths(self):
        for path in (subject.MODULE / "upstream/app/src/main/res").glob("values*/strings.xml"):
            text = adapt_values(path, path.read_text(encoding="utf-8"))
            self.assertNotIn('name="support_', text)
            self.assertNotIn('name="drawer_support"', text)
            original = path.read_text(encoding="utf-8")
            self.assertEqual(original.count("Download/Nightmare"), text.count("Download/Nightmare"))
        self.assertIn('stringResource(R.string.kiyori_gen_title)', adapt(Path("LibraryScreen.kt"),
            (subject.MODULE / "upstream/app/src/main/java/com/abrah/nightmare/ui/LibraryScreen.kt").read_text(encoding="utf-8")))
        zh = subject.MODULE / "upstream/app/src/main/res/values-zh/strings.xml"
        localized = adapt_values(zh, zh.read_text(encoding="utf-8"))
        self.assertIn('name="view_nodes">快捷生成<', localized)
        self.assertIn('name="view_graph">工作流<', localized)
        english = zh.parent.parent / "values/strings.xml"
        self.assertIn('name="view_graph">Graph<', adapt_values(english, english.read_text(encoding="utf-8")))
        self.assertIn('<string name="nav_flows">工作流</string>', localized)
        self.assertIn('<string name="nav_results">作品</string>', localized)

    def test_actual_pristine_tree_and_all_production_sources_are_locked(self):
        lock = subject.audit()
        self.assertEqual(lock["revision"], subject.REVISION)
        self.assertEqual(len([p for p in lock["files"] if p.startswith("app/src/main/")]), 258)
        for name in ("MainActivity.kt", "HarnessViewModel.kt", "BackendProcess.kt", "Executor.kt", "Graph.kt"):
            self.assertIn("app/src/main/java/com/abrah/nightmare/" + name, lock["files"])
        self.assertEqual(len(lock["native"]["files"]), 13)
        self.assertTrue(any(p.endswith("NativeBridge.kt") for p in lock["foxlet"]["files"]))

    def test_audit_rejects_mutation_extra_and_missing_original_files(self):
        for operation in ("mutate", "extra", "missing"):
            with self.subTest(operation=operation), tempfile.TemporaryDirectory() as temp:
                module = Path(temp)
                original = module / "upstream/a.kt"
                subject.write(original, "original")
                expected = subject.entries(module / "upstream")
                subject.write(module / "upstream.json", json.dumps({"files": expected, "foxlet": {"files": {}}}))
                if operation == "mutate":
                    original.write_text("changed", encoding="utf-8")
                elif operation == "extra":
                    subject.write(module / "upstream/injected.kt", "injected")
                else:
                    original.unlink()
                with patch.object(subject, "MODULE", module), self.assertRaisesRegex(ValueError, "Pristine source mismatch"):
                    subject.audit()

    def test_exact_compatibility_patch_refuses_missing_or_ambiguous_input(self):
        for value in ("none", "marker marker"):
            with self.assertRaisesRegex(ValueError, "expected one match"):
                subject.replace_once(value, "marker", "patched", "example")

    def test_resource_and_code_generation_preserves_android_references_and_source_bytes(self):
        with tempfile.TemporaryDirectory() as temp:
            module = Path(temp) / "module"
            cache = Path(temp) / "cache"
            src = module / "upstream/app/src/main"
            subject.write(src / "res/values/strings.xml", '<resources><string name="title">Same UI</string><string-array name="choices"><item>A</item></string-array></resources>')
            subject.write(src / "res/drawable/icon.xml", '<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="@android:color/black" /></shape>')
            subject.write(src / "java/example/View.kt", 'val x = R.string.title\nval y = android.R.string.ok\nval z = com.abrah.nightmare.R.array.choices\n')
            subject.write(src / "java/example/HarnessViewModel.kt",
                          "            try {\n                block()\n            } catch (e: kotlinx.coroutines.CancellationException) {\n")
            subject.write(src / "java/example/HarnessOps.kt",
                          '    suspend fun run(op: String, arg: String? = null) {\n        say("intent op: $op")\n')
            subject.write(src / "java/example/ApiCore.kt", "        if (!RunLock.tryAcquire(holder)) {\n")
            before = subject.entries(module / "upstream")
            cache.mkdir()
            apk = cache / "fixture.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("lib/arm64-v8a/libstable_diffusion_core.so", b"original-native")
            metadata = {"bytes": 15, "sha256": subject.digest(b"original-native")}
            subject.write(module / "upstream/NOTICE", "notice")
            subject.write(module / "upstream/LICENSE", "license")
            lock = {"files": subject.entries(module / "upstream"), "foxlet": {"files": {}},
                    "native": {"name": apk.name, "sha256": subject.digest(apk.read_bytes()),
                               "files": {"lib/arm64-v8a/libstable_diffusion_core.so": metadata}}}
            subject.write(module / "upstream.json", json.dumps(lock))
            output = Path(temp) / "build/main"
            with patch.object(subject, "MODULE", module), patch.object(subject, "CACHE", cache), \
                    patch.object(subject, "adapt", side_effect=lambda _path, text: text):
                subject.stage(output)
            text = (output / "java/example/View.kt").read_text(encoding="utf-8")
            self.assertIn("R.string.nightmare_title", text)
            self.assertIn("android.R.string.ok", text)
            self.assertIn("R.array.nightmare_choices", text)
            self.assertIn("Same UI", (output / "res/values/strings.xml").read_text(encoding="utf-8"))
            self.assertIn("@android:color/black", (output / "res/drawable/nightmare_icon.xml").read_text(encoding="utf-8"))
            self.assertEqual((output / "jniLibs/arm64-v8a/libnightmare_diffusion_core.so").read_bytes(), b"original-native")
            canvas = (output / "java/example/HarnessViewModel.kt").read_text(encoding="utf-8")
            harness = (output / "java/example/HarnessOps.kt").read_text(encoding="utf-8")
            api = (output / "java/example/ApiCore.kt").read_text(encoding="utf-8")
            self.assertLess(canvas.index("requiresModelAccess(label)"), canvas.index("block()"))
            self.assertLess(harness.index("requiresHarnessAccess(op)"), harness.index('say("intent op: $op'))
            self.assertLess(api.index("NightmareEntitlements.canRender(ctx)"), api.index("RunLock.tryAcquire(holder)"))
            for name, meta in before.items():
                self.assertEqual(subject.entries(module / "upstream")[name], meta)

    def test_original_model_and_result_storage_is_not_a_kIyori_fallback(self):
        staged = subject.ROOT / "build/android/nightmare/generated/main/java/com/abrah/nightmare"
        if not staged.is_dir():
            self.skipTest("Run stage before checking the generated compatibility layer")
        self.assertIn('"libnightmare_diffusion_core.so"', (staged / "BackendProcess.kt").read_text(encoding="utf-8"))
        for path in staged.rglob("*.kt"):
            self.assertNotIn("com.kiyori.data.anima", path.read_text(encoding="utf-8"), str(path))


if __name__ == "__main__":
    unittest.main()
