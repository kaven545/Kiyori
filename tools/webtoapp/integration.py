"""Stage pinned WebToApp sources with explicitly reviewed source patches."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
MODULE = ROOT / "libraries/webtoapp"
UPSTREAM = MODULE / "upstream"
REVISION = "6b5a8469439360c62a9bb0851711b346b0a7400d"
ANDROID = "{http://schemas.android.com/apk/res/android}"
ET.register_namespace("android", ANDROID[1:-1])
ET.register_namespace("tools", "http://schemas.android.com/tools")

# 上游 UI/设计/入口文件已由 libraries/webtoapp/src/main/java 中的 Kiyori 原生实现完整替代，
# 构建暂存阶段跳过这些同名上游文件；来源哈希保留在 upstream.json，审阅补丁独立校验。
REPLACED_UPSTREAM_SOURCES = frozenset({
    "java/com/webtoapp/ui/MainActivity.kt",
    "java/com/webtoapp/ui/design/WtaTokens.kt",
    "java/com/webtoapp/ui/design/WtaMotion.kt",
    "java/com/webtoapp/ui/design/WtaDialog.kt",
    "java/com/webtoapp/ui/design/WtaScaffold.kt",
    "java/com/webtoapp/ui/design/WtaSwipeBack.kt",
    "java/com/webtoapp/ui/design/WtaTransitions.kt",
    "java/com/webtoapp/ui/design/WtaCard.kt",
    "java/com/webtoapp/ui/design/WtaShapes.kt",
    "java/com/webtoapp/ui/animation/NavigationTransitions.kt",
    "java/com/webtoapp/ui/navigation/AppNavigation.kt",
    "java/com/webtoapp/ui/screens/HomeScreen.kt",
    "java/com/webtoapp/ui/screens/BuildApkScreen.kt",
    "java/com/webtoapp/ui/screens/PluginManagerScreen.kt",
    "java/com/webtoapp/ui/screens/SettingsScreen.kt",
    "java/com/webtoapp/ui/screens/AboutScreen.kt",
    "java/com/webtoapp/ui/screens/AboutLegalSheets.kt",
    "java/com/webtoapp/ui/screens/AiSettingsScreen.kt",
    "java/com/webtoapp/core/kernel/BrowserIdentity.kt",
})


def write(path: Path, data: str | bytes) -> None:
    if isinstance(data, str):
        data = data.encode("utf-8")
    if path.is_file() and path.read_bytes() == data:
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def entries(root: Path) -> dict:
    return {p.relative_to(root).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in sorted(root.rglob("*")) if p.is_file()}


def import_source(source: Path) -> None:
    if (MODULE / "upstream.json").exists():
        raise ValueError("Upstream import already exists; updates require an explicit reviewed revision")
    for name in ("app/src", "app/build.gradle.kts", "app/proguard-rules.pro", "app/schemas",
                 "shell/src", "shell/build.gradle.kts", "shell/proguard-rules.pro",
                 "scripts", "LICENSE", "README.md"):
        src = source / name
        if src.is_dir():
            shutil.copytree(src, UPSTREAM / name)
        elif src.is_file():
            write(UPSTREAM / name, src.read_bytes())
    write(MODULE / "upstream.json", json.dumps({
        "schema": 1, "repository": "https://github.com/shiaho777/web-to-app",
        "revision": REVISION, "license": "Unlicense", "files": entries(UPSTREAM)
    }, ensure_ascii=False, indent=2) + "\n")


def audit() -> dict:
    lock = json.loads((MODULE / "upstream.json").read_text(encoding="utf-8"))
    expected = dict(lock["files"])
    patch_path = MODULE / "source-patches.json"
    if patch_path.exists():
        patches = json.loads(patch_path.read_text(encoding="utf-8"))
        if patches.get("schema") != 1 or patches.get("revision") != lock["revision"]:
            raise ValueError("Source patches must match the pinned upstream revision")
        if not isinstance(patches.get("files"), dict):
            raise ValueError("Source patches must contain a reviewed file map")
        for name, record in patches["files"].items():
            # 原始哈希必须仍指向导入记录；新增文件显式使用 null，不能借补丁掩盖来源漂移。
            if (not isinstance(record, dict) or "upstreamSha256" not in record
                    or not name or name.startswith("/") or ":" in name or "\\" in name or ".." in Path(name).parts
                    or record.get("upstreamSha256") != lock["files"].get(name)
                    or not isinstance(record.get("reason"), str) or not record["reason"].strip()
                    or not isinstance(record.get("sha256"), str)
                    or not re.fullmatch(r"[0-9a-f]{64}", record["sha256"])):
                raise ValueError(f"Invalid reviewed source patch: {name}")
            expected[name] = record["sha256"]
    actual = entries(UPSTREAM)
    if lock["revision"] != REVISION or actual != expected:
        changed = sorted(k for k in actual.keys() | expected.keys()
                          if actual.get(k) != expected.get(k))
        raise ValueError(f"Unreviewed upstream source change: {changed[:12]}")
    return lock


def replace_once(text: str, old: str, new: str, name: str) -> str:
    if text.count(old) != 1:
        raise ValueError(f"{name}: expected one patch site, found {text.count(old)}")
    return text.replace(old, new)


def resources(root: Path) -> dict:
    mapping = {}
    for p in sorted(root.rglob("*")):
        if not p.is_file():
            continue
        kind = p.parent.name.split("-")[0]
        if kind == "values":
            for node in ET.fromstring(p.read_bytes()):
                name = node.get("name")
                if name:
                    typ = node.get("type", node.tag)
                    typ = "array" if typ in ("string-array", "integer-array") else typ
                    mapping[typ, name] = "wta_" + name
        else:
            mapping[kind, p.name.split(".")[0]] = "wta_" + p.name.split(".")[0]
    return mapping


def adapt_source(relative: Path, text: str) -> str:
    if ": ComponentActivity()" in text:
        text = text.replace("import androidx.activity.ComponentActivity", "import com.webtoapp.embedded.WebToAppComponentActivity as ComponentActivity")
    if ": AppCompatActivity()" in text:
        text = text.replace("import androidx.appcompat.app.AppCompatActivity", "import com.webtoapp.embedded.WebToAppCompatActivity as AppCompatActivity")
    if ": DocumentsProvider()" in text:
        text = text.replace("import android.provider.DocumentsProvider", "import com.webtoapp.embedded.WebToAppDocumentsProvider as DocumentsProvider")
    text = text.replace("import android.app.Service\n", "import com.webtoapp.embedded.WebToAppService as Service\n")
    text = text.replace("import org.koin.androidx.compose.koinViewModel", "import org.koin.compose.viewmodel.koinViewModel")
    text = text.replace("OkHttpClient.Builder()", "OkHttpClient.Builder().proxySelector(com.webtoapp.embedded.WebToAppProxyBridge.selector)")
    text = text.replace(".menuAnchor()", ".menuAnchor(androidx.compose.material3.ExposedDropdownMenuAnchorType.PrimaryNotEditable)")
    text = text.replace("androidx.compose.material3.MenuAnchorType", "androidx.compose.material3.ExposedDropdownMenuAnchorType")
    text = re.sub(r"\bMenuAnchorType\b", "ExposedDropdownMenuAnchorType", text)
    text = text.replace("override fun onNewIntent(intent: Intent?)", "override fun onNewIntent(intent: Intent)")
    if relative.name == "AgentPanel.kt":
        text = "@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)\n" + text
    if relative.name == "PreviewSessions.kt":
        text = replace_once(text, "it.taskInfo.baseIntent.data", "it.taskInfo?.baseIntent?.data", "recent-task-nullability")
    text = text.replace('}.fileprovider', '}.webtoapp.fileprovider').replace('}.library.documents', '}.webtoapp.library.documents')
    text = re.sub(r'(const val \w*CHANNEL\w*\s*=\s*")', r'\1webtoapp.', text)
    text = re.sub(r'(const val \w*NOTIFICATION_ID\w*\s*=\s*)(\d+)(\b)',
                  lambda m: m[1] + str(0x57540000 + int(m[2])) + m[3], text)
    text = text.replace(":nodejs", ":webtoapp_nodejs")
    for name in ("previewSystemCa", "previewSystemAndUserCa", "previewUserCa"):
        text = text.replace(name, "webtoapp_" + name)
    if relative.name == "WebToAppApplication.kt":
        text = replace_once(text, "    override fun attachBaseContext(base: Context) {",
            "    fun initializeEmbedded(host: Application) {\n"
            "        attachBaseContext(com.webtoapp.embedded.WebToAppContext.wrap(host))\n"
            "        onCreate()\n    }\n\n    override fun attachBaseContext(base: Context) {", "application-delegate")
    if relative.name == "ShellTemplateProvider.kt":
        text = replace_once(text, "AssetTemplateProvider(context),\n                    SelfAsTemplateProvider(context)",
                            "AssetTemplateProvider(context)", "shell-only-template")
    if relative.name == "ApkBuilder.kt":
        text = replace_once(text, "private val signer = JarSigner(context)",
                            "private val signer = com.webtoapp.embedded.WebToAppRuntime.createSigner(context)", "legacy-signing-migration")
        text = replace_once(text,
            'File(outputDir, "${sanitizeFileName(webApp.name)}_v${config.versionName}.APK")',
            'File(outputDir, "${sanitizeFileName(webApp.name).take(32)}_v${config.versionName.take(12)}_${java.util.UUID.randomUUID()}.apk")',
            "immutable-build-output")
        text = replace_once(text, "    ): BuildResult {\n        if (!AdvancedAppTypes", "    ): BuildResult = com.webtoapp.embedded.AppStudioOperations.withBuildLease(webApp.id) {\n        if (!AdvancedAppTypes", "studio-build-lease")
        text = replace_once(text, "return BuildResult.Error(Strings.advancedFeaturesOff)", "return@withBuildLease BuildResult.Error(Strings.advancedFeaturesOff)", "studio-build-disabled")
        text = replace_once(text, "        return withContext(Dispatchers.IO) {\n            ApkBuildService.acquire", "        withContext(Dispatchers.IO) {\n            com.webtoapp.embedded.AppStudioProjects.validateIcon(context, webApp)\n            com.webtoapp.embedded.AppStudioProjects.prepare(webApp, emptyList(), false)\n            ApkBuildService.acquire", "studio-build-validation")
        start = text.index("    private fun ApkConfig.requiresNetworkPermissions(): Boolean {")
        end = text.index("\n    fun installApk", start)
        text = text[:start] + "    // HTML 可在运行时拼接网络请求；内容扫描不能代替能力声明。\n    private fun ApkConfig.requiresNetworkPermissions(): Boolean = true\n" + text[end:]
        text = replace_once(text, "    rules = adBlockRules,", '    rules = adBlockRules.ifEmpty { if (adBlockEnabled) listOf("||doubleclick.net^", "||googlesyndication.com^", "||googleadservices.com^", "||adnxs.com^", "||adsrvr.org^", "||adservice.google.com^") else emptyList() },', "studio-default-adblock")
    if relative.name == "WebAppRepository.kt":
        text = text.replace("import kotlinx.coroutines.flow.Flow", "import kotlinx.coroutines.flow.Flow\nimport kotlinx.coroutines.flow.first\nimport com.webtoapp.embedded.AppStudioOperations\nimport com.webtoapp.embedded.AppStudioProjects")
        text = replace_once(text, "return webAppDao.insert(webApp)", '''return AppStudioOperations.exclusive {
            val prepared = AppStudioProjects.prepare(webApp, allWebApps.first(), true)
            context?.let { ctx ->
                AppStudioProjects.validateIcon(ctx, prepared)
                prepared.categoryId?.let { id -> require(com.webtoapp.data.database.AppDatabase.getInstance(ctx).appCategoryDao().getCategoryById(id) != null) { "INVALID_ARGUMENT: 分类不存在" } }
            }
            webAppDao.insert(prepared)
        }''', "studio-create-identity")
        text = replace_once(text, "suspend fun updateWebApp(webApp: WebApp) {\n        updateWebAppIfPresent(webApp)\n    }", '''suspend fun updateWebApp(webApp: WebApp) = AppStudioOperations.exclusive {
        val prepared = AppStudioProjects.prepare(webApp, allWebApps.first(), false)
        context?.let { ctx ->
            AppStudioProjects.validateIcon(ctx, prepared)
            prepared.categoryId?.let { id -> require(com.webtoapp.data.database.AppDatabase.getInstance(ctx).appCategoryDao().getCategoryById(id) != null) { "INVALID_ARGUMENT: 分类不存在" } }
        }
        check(updateWebAppIfPresent(prepared)) { "NOT_FOUND: 项目已删除" }
    }''', "studio-update-validation")
        text = replace_once(text, "suspend fun deleteWebApp(webApp: WebApp) {\n        webAppDao.delete(webApp)\n    }", '''suspend fun deleteWebApp(webApp: WebApp) = AppStudioOperations.exclusive {
        AppStudioOperations.requireProjectNotBuilding(webApp.id)
        webAppDao.delete(webApp)
    }''', "studio-delete-guard")
        text = replace_once(text, "suspend fun deleteWebAppById(id: Long) {\n        webAppDao.deleteById(id)\n    }", '''suspend fun deleteWebAppById(id: Long) = AppStudioOperations.exclusive {
        AppStudioOperations.requireProjectNotBuilding(id)
        webAppDao.deleteById(id)
    }''', "studio-delete-by-id-guard")
    if relative.name == "ApkExportPreflight.kt":
        text = replace_once(text, "        val issues = mutableListOf<ApkExportPreflightIssue>()", '''        val issues = mutableListOf<ApkExportPreflightIssue>()
        try {
            val apps = runCatching {
                val repository = com.webtoapp.WebToAppApplication.repository
                kotlinx.coroutines.runBlocking { repository.allWebApps.first() }
            }.getOrDefault(emptyList())
            com.webtoapp.embedded.AppStudioProjects.prepare(webApp, apps, false)
            com.webtoapp.embedded.AppStudioProjects.validateIcon(context, webApp)
        } catch (error: IllegalArgumentException) {
            issues += ApkExportPreflightIssue(ApkExportPreflightSeverity.Error, "project_input", "项目配置无效", error.message.orEmpty())
        }''', "studio-preflight-input")
        text = text.replace("import java.io.File", "import java.io.File\nimport kotlinx.coroutines.flow.first")
        text = replace_once(text, "val packageName = webApp.apkExportConfig?.customPackageName.orEmpty()", "val packageName = webApp.apkExportConfig?.customPackageName ?: webApp.packageName.orEmpty()", "studio-pinned-package-warning")
    if relative.name == "BuildHistory.kt":
        text = replace_once(text, "    fun listFor(packageName: String, appNameForFallback: String): List<BuildHistoryEntry> {", '''    fun listFor(packageName: String, appNameForFallback: String): List<BuildHistoryEntry> = read(packageName, appNameForFallback)

    fun listAll(): List<BuildHistoryEntry> = read(null, "")

    private fun read(packageName: String?, appNameForFallback: String): List<BuildHistoryEntry> {''', "studio-history-scan")
        text = text.replace("if (entry.packageName == packageName)", "if (packageName == null || entry.packageName == packageName)")
        text = text.replace('if (!apk.name.startsWith(fallbackPrefix, ignoreCase = true)) continue', 'if (packageName != null && !apk.name.startsWith(fallbackPrefix, ignoreCase = true)) continue')
    if relative.name == "PacProxyManager.kt":
        text = replace_once(text, "ProxyController.getInstance().clearProxyOverride(",
            "com.webtoapp.embedded.WebToAppProxyBridge.applyWebViewDefault(context,", "shared-webview-default-route")
    if relative.name == "LongPressHandler.kt":
        text = text.replace('Environment.DIRECTORY_PICTURES + "/WebToApp"', 'Environment.DIRECTORY_PICTURES + "/Kiyori/WebApps"')
        text = text.replace('File(picturesDir, "WebToApp")', 'File(picturesDir, "Kiyori/WebApps")')
    if relative.name == "AppDatabase.kt":
        text = replace_once(
            text,
            "                .fallbackToDestructiveMigrationOnDowngrade()\n"
            "                .fallbackToDestructiveMigrationFrom(1, 2, 3, 4, 5, 6, 7)\n"
            "                .build()",
            "                // 禁止静默删库重建；不兼容或降级 schema 必须显式报错并保留原始用户项目库。\n"
            "                .build()",
            "studio-no-destructive-migration",
        )
    if relative.name == "Theme.kt" and relative.parent.name == "theme":
        text = replace_once(text, "    val context = LocalContext.current\n    val themeManager",
            "    if (com.webtoapp.embedded.WebToAppDesign.isInstalled) {\n"
            "        com.webtoapp.embedded.WebToAppDesign.Theme { dark -> content(dark) }\n"
            "        return\n    }\n    val context = LocalContext.current\n    val themeManager", "host-theme")
    return text


def prepare(output: Path) -> None:
    audit()
    src = UPSTREAM / "app/src/main"
    mapping = resources(src / "res")
    java_names = {(kind, name.replace(".", "_")): new.replace(".", "_")
                  for (kind, name), new in mapping.items()}

    def xml_refs(text: str) -> str:
        return re.sub(r"([@?])([\w]+)/([\w.]+)",
            lambda m: m[1] + m[2] + "/" + mapping.get((m[2], m[3]), m[3]), text)

    for p in sorted(src.rglob("*")):
        if not p.is_file() or p.name == "AndroidManifest.xml":
            continue
        relative = p.relative_to(src)
        if relative.parts[0] not in {"java", "res", "assets", "proto"}:
            continue
        if relative.as_posix() in REPLACED_UPSTREAM_SOURCES:
            stale = output / relative
            if stale.exists():
                stale.unlink()
            continue
        data = p.read_bytes()
        if p.suffix == ".kt":
            text = adapt_source(relative, data.decode("utf-8").replace("\r\n", "\n"))
            text = re.sub(r"(?<!android\.)\bR\.(\w+)\.(\w+)",
                lambda m: "R." + m[1] + "." + java_names.get((m[1], m[2]), m[2]), text)
            data = text.encode("utf-8")
        elif relative.parts[0] == "res":
            kind = p.parent.name.split("-")[0]
            if kind == "values":
                node = ET.fromstring(data)
                for item in node:
                    name = item.get("name")
                    if name:
                        typ = item.get("type", item.tag)
                        typ = "array" if typ in ("string-array", "integer-array") else typ
                        item.set("name", mapping.get((typ, name), name))
                    if item.tag == "style" and "." in (name or "") and not item.get("parent"):
                        parent = name.rsplit(".", 1)[0]
                        item.set("parent", mapping.get(("style", parent), parent))
                data = xml_refs(ET.tostring(node, encoding="unicode")).encode("utf-8")
            elif p.suffix == ".xml":
                data = xml_refs(data.decode("utf-8")).encode("utf-8")
            relative = relative.with_name("wta_" + relative.name)
        write(output / relative, data)
    # Keep the upstream distribution adapters; Firebase remains optional and is not initialized by the host.
    for p in sorted((UPSTREAM / "app/src/google/java").rglob("*.kt")):
        write(output / "java" / p.relative_to(UPSTREAM / "app/src/google/java"),
              adapt_source(p, p.read_text(encoding="utf-8")))
    manifest = ET.fromstring((src / "AndroidManifest.xml").read_bytes())
    app = manifest.find("application")
    app.attrib.clear()
    for child in list(app):
        if child.tag == "property" or (child.tag == "meta-data" and child.get(ANDROID + "name") != "com.webtoapp.WTA_APP_MARKER"):
            app.remove(child)
            continue
        name = child.get(ANDROID + "name", "")
        if name.startswith("."):
            child.set(ANDROID + "name", "com.webtoapp" + name)
        if name == "androidx.core.content.FileProvider":
            child.set(ANDROID + "name", "com.webtoapp.embedded.WebToAppFileProvider")
        if child.tag in {"activity", "service", "receiver", "provider"}:
            process = child.get(ANDROID + "process")
            child.set(ANDROID + "process", ":webtoapp" if not process else ":webtoapp_" + process.lstrip(":"))
            if child.tag == "activity":
                # 上游快捷方式启动器先校验宿主 HMAC，必须保留给桌面重放；普通工作台仍为私有。
                child.set(ANDROID + "exported", "true" if name == ".ui.splash.SplashLauncherActivity" else "false")
                # 取消 Android 14+ 跨 Activity 向内收起的预测性返回动画，统一工作台回退体验。
                child.set(ANDROID + "enableOnBackInvokedCallback", "false")
                if name == ".ui.MainActivity":
                    child.set(ANDROID + "launchMode", "singleTop")
                    child.set(ANDROID + "label", "应用工坊")
                for intent_filter in list(child.findall("intent-filter")):
                    child.remove(intent_filter)
            authority = child.get(ANDROID + "authorities")
            if authority:
                child.set(ANDROID + "authorities", authority.replace("${applicationId}", "${applicationId}.webtoapp"))
    ET.SubElement(app, "service", {ANDROID + "name": "com.webtoapp.embedded.WebToAppBuildService",
        ANDROID + "exported": "false", ANDROID + "process": ":webtoapp"})
    ET.SubElement(app, "service", {ANDROID + "name": "com.webtoapp.embedded.WebToAppAgentService",
        ANDROID + "exported": "false", ANDROID + "process": ":webtoapp"})
    write(output / "AndroidManifest.xml", xml_refs(ET.tostring(manifest, encoding="unicode")))
    write(output / "resource-map.json", json.dumps({f"{k}/{n}": v for (k, n), v in mapping.items()}, indent=2))
    write(output / "assets/licenses/webtoapp.LICENSE.txt", (UPSTREAM / "LICENSE").read_bytes())
    print(f"Staged WebToApp: {len(mapping)} isolated resources; upstream audit passed")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("import", "prepare", "audit"))
    parser.add_argument("--source", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if args.command == "import":
        import_source(args.source)
    elif args.command == "prepare":
        prepare(args.output)
    else:
        print(json.dumps({"revision": audit()["revision"], "status": "passed"}))


if __name__ == "__main__":
    main()
