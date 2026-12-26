"""Verify immutable runtime sources and stage the reviewed Kiyori integration."""
from __future__ import annotations

import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from ui_adaptation import adapt, adapt_values

ROOT = Path(__file__).resolve().parents[2]
MODULE = ROOT / "libraries/nightmare"
CACHE = ROOT / ".cxx/android/nightmare/inputs"
REVISION = "8e6f9a7d42a6cd32bf86a73f7d3293f54cc244f3"
FOXLET = "3e6b7b006ff3837e45338eeac16698a504a51d02"
APK_NAME = "nightmare-1.6.293.apk"
APK_SHA = "a79d7aedca16048d1368880b454d58f698e1a402136ca7e4311935ae45ec6f17"


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def write(path: Path, data: bytes | str) -> None:
    if isinstance(data, str):
        data = data.encode("utf-8")
    if path.is_file() and path.read_bytes() == data:
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def entries(path: Path) -> dict[str, dict]:
    return {p.relative_to(path).as_posix(): {"bytes": p.stat().st_size, "sha256": digest(p.read_bytes())}
            for p in sorted(path.rglob("*")) if p.is_file()}


def import_upstream(checkout: Path) -> None:
    """One-time explicit import; regular builds never depend on a sibling checkout."""
    if MODULE.joinpath("upstream.json").exists():
        raise ValueError("Source lock already exists; an upstream update needs deliberate review")
    head = subprocess.check_output(["git", "-C", str(checkout), "rev-parse", "HEAD"], text=True).strip()
    if head != REVISION:
        raise ValueError(f"Expected {REVISION}, got {head}")
    archive = subprocess.check_output(["git", "-C", str(checkout), "archive", REVISION,
                                       "app/src", "app/build.gradle.kts", "build.gradle.kts",
                                       "gradle", "tools", "backend-patches", "examples", "guide",
                                       "README.md", "LICENSE", "NOTICE"])
    with tarfile.open(fileobj=io.BytesIO(archive)) as tf:
        tf.extractall(MODULE / "upstream", filter="data")
    lock = {"schema": 1, "repository": "https://github.com/AbrahamPaulJ/nightmare-mobile",
            "revision": REVISION, "version": "1.6.294", "versionCode": 601,
            "license": "CC-BY-NC-4.0", "files": entries(MODULE / "upstream"),
            "native": {"tag": "v1.6.293", "name": APK_NAME, "bytes": 29503926,
                       "sha256": APK_SHA, "files": {}},
            "foxlet": {"repository": "https://github.com/yinvoke/foxlet-translate", "revision": FOXLET}}
    write(MODULE / "upstream.json", json.dumps(lock, ensure_ascii=False, indent=2) + "\n")
    print(f"Imported {len(lock['files'])} original files from {head}")


def download_inputs() -> None:
    # 已形成的来源锁不允许 prepare 将本地污染重新写成可信来源。
    existing = json.loads((MODULE / "upstream.json").read_text(encoding="utf-8"))
    if existing["foxlet"].get("files"):
        audit()
    CACHE.mkdir(parents=True, exist_ok=True)
    apk = CACHE / APK_NAME
    if not apk.exists():
        subprocess.run(["gh", "release", "download", "v1.6.293", "--repo",
                        "AbrahamPaulJ/nightmare-mobile", "--pattern", APK_NAME, "--dir", str(CACHE)], check=True)
    if apk.stat().st_size != 29503926 or digest(apk.read_bytes()) != APK_SHA:
        raise ValueError("Original APK digest/length mismatch")
    fox = CACHE / f"foxlet-{FOXLET}.tar.gz"
    if not fox.exists():
        url = f"https://codeload.github.com/yinvoke/foxlet-translate/tar.gz/{FOXLET}"
        with urllib.request.urlopen(url, timeout=60) as response:
            write(fox, response.read())
    lock = json.loads((MODULE / "upstream.json").read_text(encoding="utf-8"))
    archive_sha = digest(fox.read_bytes())
    if "archiveSha256" in lock["foxlet"] and lock["foxlet"]["archiveSha256"] != archive_sha:
        raise ValueError("Foxlet archive changed")
    lock["foxlet"]["archiveSha256"] = archive_sha
    with tarfile.open(fox) as tf:
        for member in tf.getmembers():
            parts = Path(member.name).parts[1:]
            if member.isfile() and parts and (parts[0] in {"foxlet", "LICENSE", "NOTICE"}):
                # Preserve the API source at its exact revision; native comes from the matched APK.
                if "build" in parts or any(p.startswith(".") for p in parts):
                    continue
                write(MODULE / "foxlet" / Path(*parts), tf.extractfile(member).read())
    lock["foxlet"]["files"] = entries(MODULE / "foxlet")
    with zipfile.ZipFile(apk) as z:
        selected = [n for n in z.namelist() if n in {
            "lib/arm64-v8a/libstable_diffusion_core.so", "lib/arm64-v8a/libnmjs.so",
            "lib/arm64-v8a/libnmqnn.so", "lib/arm64-v8a/libfoxlet.so"} or
            n.startswith(("assets/ditlibs/", "assets/npu/")) and not n.endswith("/")]
        required = {"libstable_diffusion_core.so", "libnmjs.so", "libnmqnn.so", "libfoxlet.so"}
        if not required <= {Path(n).name for n in selected}:
            raise ValueError(f"Original APK missing native components: {selected}")
        lock["native"]["files"] = {n: {"bytes": len(z.read(n)), "sha256": digest(z.read(n))} for n in selected}
    if existing["foxlet"].get("files") and lock != existing:
        raise ValueError("Prepared inputs differ from the reviewed source lock")
    write(MODULE / "upstream.json", json.dumps(lock, ensure_ascii=False, indent=2) + "\n")
    print(json.dumps({"apk": str(apk), "native": lock["native"]["files"],
                      "foxletFiles": len(lock["foxlet"]["files"])}, indent=2))


def audit() -> dict:
    lock = json.loads((MODULE / "upstream.json").read_text(encoding="utf-8"))
    for folder, expected in [(MODULE / "upstream", lock["files"]),
                             (MODULE / "foxlet", lock["foxlet"].get("files", {}))]:
        actual = entries(folder)
        if actual != expected:
            changed = sorted(k for k in actual.keys() | expected.keys() if actual.get(k) != expected.get(k))
            raise ValueError(f"Pristine source mismatch in {folder.name}: {changed[:20]}")
    return lock


def resource_map(res: Path) -> dict[tuple[str, str], str]:
    result = {}
    for f in sorted(res.rglob("*")):
        if not f.is_file():
            continue
        kind = f.parent.name.split("-")[0]
        if kind == "values":
            for item in ET.fromstring(f.read_bytes()):
                name = item.get("name")
                if name:
                    kind = item.get("type", item.tag)
                    if kind in {"string-array", "integer-array"}:
                        kind = "array"
                    result[kind, name] = "nightmare_" + name
        else:
            result[kind, f.name.split(".")[0]] = "nightmare_" + f.name.split(".")[0]
    return result


def replace_once(text: str, before: str, after: str, label: str) -> str:
    if text.count(before) != 1:
        raise ValueError(f"Compatibility patch {label}: expected one match, got {text.count(before)}")
    return text.replace(before, after)


def stage(output: Path) -> None:
    lock = audit()
    src = MODULE / "upstream/app/src/main"
    mapping = resource_map(src / "res")
    def xml_refs(t: str) -> str:
        return re.sub(r"([@?])(\w+)/([\w.]+)",
                      lambda m: m[1] + m[2] + "/" + mapping.get((m[2], m[3]), m[3]), t)
    for p in sorted(src.rglob("*")):
        if not p.is_file() or p.name == "AndroidManifest.xml" or "cpp" in p.relative_to(src).parts:
            continue
        relative = p.relative_to(src)
        data = p.read_bytes()
        if relative.parts[0] == "res" and (relative.parts[1].startswith("mipmap") or p.name == "brand_logo.png"):
            # 原应用的启动图标/字标不属于内置工具；精确移除旧生成物，不触碰只读来源。
            stale = output / relative.with_name("nightmare_" + relative.name)
            if stale.is_file():
                if stale.read_bytes() != data and p.suffix != ".xml":
                    raise ValueError(f"Unexpected generated branding resource: {stale}")
                stale.unlink()
            continue
        if p.suffix == ".kt":
            t = adapt(relative, data.decode("utf-8").replace("\r\n", "\n"))
            t = re.sub(r"(?<!android\.)\bR\.(\w+)\.(\w+)",
                       lambda m: "R." + m[1] + "." + mapping.get((m[1], m[2]), m[2]), t)
            if p.name == "NodeInspector.kt":
                # 新 Material3 将菜单改成顶层扩展并重命名 anchor 类型，交互参数保持原值。
                t = replace_once(t, "import androidx.compose.material3.ExposedDropdownMenuBox",
                    "import androidx.compose.material3.ExposedDropdownMenuBox\n"
                    "import androidx.compose.material3.ExposedDropdownMenu", "menu-extension")
                old = "androidx.compose.material3.MenuAnchorType.PrimaryNotEditable"
                if t.count(old) != 2:
                    raise ValueError("Expected exactly two original menu anchors")
                t = t.replace(old, "androidx.compose.material3.ExposedDropdownMenuAnchorType.PrimaryNotEditable")
            notices = {
                "OpService.kt": ("harness-ops", "NOTIFICATION_ID = 1", "NOTIFICATION_ID = 0x4E4D0001"),
                "BackendKeepAliveService.kt": ("backend-keepalive", "NOTIFICATION_ID = 2", "NOTIFICATION_ID = 0x4E4D0002"),
                "DownloadNotice.kt": ("downloads", "ID = 4201", "ID = 0x4E4D0003"),
                "ApiService.kt": ("api", "NOTIFICATION_ID = 8820", "NOTIFICATION_ID = 0x4E4D0004"),
            }
            if p.name in notices:
                channel, old_id, own_id = notices[p.name]
                t = replace_once(t, f'const val CHANNEL = "{channel}"',
                    f'const val CHANNEL = "nightmare.{channel}"', "notification-channel-" + p.stem)
                t = replace_once(t, "const val " + old_id, "const val " + own_id,
                    "notification-id-" + p.stem)
            if p.name == "BackendKeepAliveService.kt":
                t = replace_once(t, '.setContentTitle("Nightmare")',
                    '.setContentTitle(context.getString(R.string.nightmare_app_name))', "tool-notification-title")
            if p.name == "SettingsScreen.kt":
                t = replace_once(t, 'val manager = remember { context.getSystemService(android.app.LocaleManager::class.java) } ?: return',
                    'val manager = remember { com.abrah.nightmare.embedded.NightmareLocales(context) }', "module-language-owner")
            if p.name == "BackendProcess.kt":
                t = replace_once(t, 'const val EXECUTABLE = "libstable_diffusion_core.so"',
                                 'const val EXECUTABLE = "libnightmare_diffusion_core.so"', "core-name")
            if p.name == "HarnessViewModel.kt":
                block = "            try {\n                block()\n            } catch (e: kotlinx.coroutines.CancellationException) {"
                t = replace_once(t, block, "            try {\n" +
                    '                if (com.abrah.nightmare.embedded.NightmareEntitlements.requiresModelAccess(label)) {\n'
                    '                    val allowed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {\n'
                    '                        com.abrah.nightmare.embedded.NightmareEntitlements.canRender(getApplication())\n'
                    '                    }\n'
                    '                    if (!allowed) {\n'
                    '                        runError = text(R.string.kiyori_render_entitlement_required)\n'
                    '                        say(runError.orEmpty(), bad = true)\n'
                    '                        return@launch\n'
                    '                    }\n'
                    '                }\n'
                    '                block()\n'
                    '            } catch (e: kotlinx.coroutines.CancellationException) {', "host-entitlement-canvas")
            if p.name == "HarnessOps.kt":
                start = '    suspend fun run(op: String, arg: String? = null) {\n'
                t = replace_once(t, start, start +
                    '        if (com.abrah.nightmare.embedded.NightmareEntitlements.requiresHarnessAccess(op)) {\n'
                    '            val allowed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {\n'
                    '                com.abrah.nightmare.embedded.NightmareEntitlements.canRender(ctx)\n'
                    '            }\n'
                    '            if (!allowed) {\n'
                    '                say(ctx.getString(R.string.kiyori_render_entitlement_required), bad = true)\n'
                    '                return\n'
                    '            }\n'
                    '        }\n', "host-entitlement-harness")
            if p.name == "ApiCore.kt":
                start = "        if (!RunLock.tryAcquire(holder)) {"
                t = replace_once(t, start,
                    '        if (!com.abrah.nightmare.embedded.NightmareEntitlements.canRender(ctx)) {\n'
                    '            File(uploadsDir, p.runId).deleteRecursively()\n'
                    '            throw ApiError(403, "A valid Kiyori model entitlement is required for a new render")\n'
                    '        }\n' + start, "host-entitlement-api")
            if p.name == "Share.kt":
                t = replace_once(t, 'private const val AUTHORITY_SUFFIX = ".share"',
                                 'private const val AUTHORITY_SUFFIX = ".nightmare.share"', "share-authority")
            if p.name == "MainActivity.kt":
                t = replace_once(t, 'class MainActivity : ComponentActivity() {',
                    'class MainActivity : ComponentActivity() {\n'
                    '    override fun attachBaseContext(base: android.content.Context) {\n'
                    '        super.attachBaseContext(com.abrah.nightmare.embedded.NightmareContext.wrap(base))\n'
                    '    }', "activity-context")
                t = replace_once(t, 'if (intent.component?.className != "$packageName.HarnessEntry") return',
                    'if (intent.component?.className != "com.abrah.nightmare.HarnessEntry") return', "harness-identity")
                t = replace_once(t, 'val vm: HarnessViewModel = viewModel()',
                    'val vm: HarnessViewModel = androidx.lifecycle.viewmodel.compose.viewModel<HarnessViewModel> {\n'
                    '                val epoch = com.abrah.nightmare.embedded.GenerationPreparation.currentEpoch()\n'
                    '                HarnessViewModel(app).also {\n'
                    '                    com.abrah.nightmare.embedded.GenerationPreparation.acknowledge(epoch)\n'
                    '                }\n'
                    '            }\n'
                    '            androidx.compose.runtime.LaunchedEffect(hostIntent) {\n'
                    '                val initial = hostIntent?.getStringExtra("nightmare.initial_view")\n'
                    '                if (initial != null) {\n'
                    '                    com.abrah.nightmare.embedded.applyInitialImageGenerationView(vm, initial)\n'
                    '                    hostIntent?.removeExtra("nightmare.initial_view")\n'
                    '                }\n'
                    '            }', "initial-destination")
            if p.name in {"OpService.kt", "BackendKeepAliveService.kt", "ApiService.kt"}:
                name = p.stem
                t = replace_once(t, f'class {name} : Service() {{',
                    f'class {name} : Service() {{\n'
                    '    override fun attachBaseContext(base: android.content.Context) {\n'
                    '        super.attachBaseContext(com.abrah.nightmare.embedded.NightmareContext.wrap(base))\n'
                    '    }', "service-context-" + name)
            data = t.encode("utf-8")
        elif relative.parts[0] == "res":
            kind = relative.parts[1].split("-")[0]
            if kind == "values":
                t = adapt_values(p, data.decode("utf-8"))
                t = re.sub(r'(<(?:string|color|style|dimen|bool|integer|plurals|string-array|integer-array|array)\b[^>]*\bname=")([^\"]+)(")',
                           lambda m: m[1] + "nightmare_" + m[2] + m[3], t)
                t = re.sub(r'<string name="nightmare_app_name">[^<]*</string>',
                           '<string name="nightmare_app_name" translatable="false">图片生成</string>', t)
                # Explicit style parents may name a local style without an @style reference.
                t = re.sub(r'(parent=")([^\"]+)(")',
                           lambda m: m[1] + mapping.get(("style", m[2]), m[2]) + m[3], t)
                data = xml_refs(t).encode("utf-8")
            else:
                relative = relative.with_name("nightmare_" + relative.name)
                if p.suffix == ".xml":
                    data = xml_refs(data.decode("utf-8")).encode("utf-8")
        write(output / relative, data)
    apk = CACHE / lock["native"]["name"]
    if not apk.exists() or digest(apk.read_bytes()) != lock["native"]["sha256"]:
        raise ValueError("Run integration.py prepare: verified original APK is required")
    with zipfile.ZipFile(apk) as z:
        for name, meta in lock["native"]["files"].items():
            data = z.read(name)
            if len(data) != meta["bytes"] or digest(data) != meta["sha256"]:
                raise ValueError(f"Native digest mismatch: {name}")
            if name.startswith("lib/"):
                target = Path("jniLibs/arm64-v8a") / Path(name).name.replace(
                    "libstable_diffusion_core.so", "libnightmare_diffusion_core.so")
                if Path(name).name in {"libnmjs.so", "libnmqnn.so"}:
                    # 原发布库只有 4KB 对齐；由原版源码重新链接为 16KB，不能重复打包旧库。
                    stale = output / target
                    if stale.exists():
                        if digest(stale.read_bytes()) != meta["sha256"]:
                            raise ValueError(f"Unknown stale native output: {stale}")
                        stale.unlink()
                    continue
            else:
                target = Path(name)
            write(output / target, data)
    write(output / "assets/nightmare-origin/NOTICE", (MODULE / "upstream/NOTICE").read_bytes())
    write(output / "assets/nightmare-origin/LICENSE", (MODULE / "upstream/LICENSE").read_bytes())
    foxlet_license = MODULE / "foxlet/LICENSE"
    if foxlet_license.exists():
        write(output / "assets/nightmare-origin/foxlet-LICENSE", foxlet_license.read_bytes())
    test_source = MODULE / "upstream/app/src/test/java"
    for p in sorted(test_source.rglob("*.kt")):
        if p.name == "ShellDrawerScreenshotTest.kt":
            # 两个场景转入宿主 ImageGenerationUiTest，直接渲染真实共享抽屉。
            # 库不依赖 app，原独立字标/赞助抽屉截图已不属于当前产品契约。
            stale = output.parent / "test/java" / p.relative_to(test_source)
            if stale.exists():
                stale.unlink()
            continue
        t = p.read_text(encoding="utf-8")
        t = re.sub(r"(?<!android\.)\bR\.(\w+)\.(\w+)",
                   lambda m: "R." + m[1] + "." + mapping.get((m[1], m[2]), m[2]), t)
        # 保留断言和截图内容，仅将原版相对产物路径放入宿主标准 build 根。
        t = t.replace('"src/test/screenshots/', '"${System.getProperty("nightmare.test.output")}/screenshots/')
        t = t.replace('File("build/', 'File("${System.getProperty("nightmare.test.output")}/build/')
        if p.name == "NarrowPhoneTest.kt":
            # 原说明按钮已由当前设备信息入口替代，继续逐一测量所有实际控件的可见宽度。
            t = replace_once(
                t,
                '"What the three views are"',
                'androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()'
                '.getString(com.abrah.nightmare.R.string.kiyori_gen_device_info)',
                "device-info-width-test",
            )
        if p.name == "LoadReadoutTest.kt":
            # 每个场景释放自己启动的任务；不能让上一场景持有全局 RunLock 污染下一个。
            t = replace_once(t, 'class LoadReadoutTest {', '''class LoadReadoutTest {
    private val viewModels = mutableListOf<HarnessViewModel>()
    @org.junit.Before fun installEntitledAccountFixture() {
        val uriAuthority = "${app.packageName}.account.entitlement"
        val provider = com.abrah.nightmare.embedded.GrantedModelEntitlementProvider()
        provider.attachInfo(app, android.content.pm.ProviderInfo().apply { authority = uriAuthority })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
            uriAuthority,
            provider,
        )
    }
    @org.junit.After fun releaseRuns() {
        viewModels.forEach { it.cancelRun() }
        awaitMain { viewModels.none { it.load?.running == true } }
    }
    private fun awaitMain(done: () -> Boolean) {
        val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while (!done() && System.nanoTime() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        org.junit.Assert.assertTrue("Main coroutine did not reach the expected state", done())
    }
''', "load-readout-run-isolation")
            t = t.replace('val vm = HarnessViewModel(app)', 'val vm = HarnessViewModel(app).also { viewModels += it }')
            t = replace_once(t, '        val m = vm.missingModel as?',
                             '        awaitMain { vm.missingModel != null }\n        val m = vm.missingModel as?', "await-checkpoint-question")
            t = replace_once(t, '        val m = vm.missingModel\n',
                             '        awaitMain { vm.missingModel != null }\n        val m = vm.missingModel\n', "await-segment-question")
            # 诊断采样在 IO 子协程结束后才释放 busy；等待真实清理完成，不放宽最终空闲断言。
            t = replace_once(t, '        assertTrue(vm.load?.running != true)', '''        val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while (vm.load?.running == true && System.nanoTime() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(vm.load?.running != true)''', "await-resource-sampler-cleanup")
        if p.name == "DialogGoldenTest.kt":
            # 管理页顶栏已由宿主持有；保留原截图场景，动作随真实页面插槽移动。
            t = replace_once(t, '''            com.abrah.nightmare.ui.LibraryScreen(
                tab = com.abrah.nightmare.ui.LibraryTab.FLOWS, onTab = {}, showTabs = false,
                models = {}, flows = {},
                flowsAction = { com.abrah.nightmare.ui.ImportButton(enabled = true) {} },
            )''', '''            val chrome = com.abrah.nightmare.embedded.ImageGenerationComponentTestChrome
            chrome.Page("工作流", {}, {}, fixedHeader = true,
                headerAction = { com.abrah.nightmare.ui.ImportButton(enabled = true) {} }) {
                com.abrah.nightmare.ui.LibraryScreen(
                    tab = com.abrah.nightmare.ui.LibraryTab.FLOWS, onTab = {}, showTabs = false,
                    models = {}, flows = {},
                )
            }''', "library-page-action-test")
        if p.name in {"SettingsScreenshotTest.kt", "ResultsFullscreenTest.kt"} or "CanvasScreen(" in t:
            # 完整宿主呈现已转到 app 测试；模块仍验证原选项内容与全屏作品窗口。
            declaration = re.search(r"(?:open )?class \w+\s*\{", t).group(0)
            t = replace_once(t, declaration, declaration + "\n"
                "    @org.junit.Before fun installComponentChrome() {\n"
                "        com.abrah.nightmare.embedded.ImageGenerationDesign.install(\n"
                "            com.abrah.nightmare.embedded.ImageGenerationComponentTestChrome)\n"
                "    }\n", "component-test-chrome")
        if p.name == "TestHygieneTest.kt":
            t = replace_once(t, 'File("src/test/java")',
                'File(requireNotNull(System.getProperty("nightmare.test.sources")))', "test-source-hygiene")
        if p.name == "TemplateLoraTest.kt":
            # Windows 的 File("").exists() 为 true；原版这里意在检测真实的可选文件。
            # 加强夹具前置条件，绝不把当前目录误当成真实 LoRA/targets，也不修改数值断言。
            t = replace_once(t, "assumeTrue(lora.exists() && targetsFile.exists() && ref.isDirectory)",
                "assumeTrue(lora.isFile && targetsFile.isFile && ref.isDirectory)", "optional-hi-lora-fixture")
            t = replace_once(t, "assumeTrue(lora.exists() && targets.exists() && ref.isDirectory)",
                "assumeTrue(lora.isFile && targets.isFile && ref.isDirectory)", "optional-lora-fixture")
        write(output.parent / "test/java" / p.relative_to(test_source), t)
    print(json.dumps({"staged": str(output), "originalFiles": len(lock["files"]),
                      "resources": len(mapping), "nativeFiles": len(lock["native"]["files"])}))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["import", "prepare", "audit", "stage"])
    parser.add_argument("--checkout", type=Path)
    parser.add_argument("--output", type=Path, default=ROOT / "build/android/nightmare/generated/main")
    args = parser.parse_args()
    if args.command == "import":
        if args.checkout is None:
            parser.error("import requires --checkout")
        import_upstream(args.checkout)
    elif args.command == "prepare":
        download_inputs()
        from native_build import prepare
        prepare()
    elif args.command == "audit":
        lock = audit()
        print(json.dumps({"revision": lock["revision"], "files": len(lock["files"]), "valid": True}))
    else:
        stage(args.output)
        from native_build import stage as stage_native
        stage_native(args.output.parent / "native-source")


if __name__ == "__main__":
    main()
