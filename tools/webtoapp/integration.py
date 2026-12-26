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
    rel = relative.as_posix()
    if rel == "java/com/webtoapp/WebToAppApplication.kt":
        text = replace_once(
            text,
            "    override fun attachBaseContext(base: Context) {",
            "    private var isStudioProcess = false\n\n"
            "    fun initializeEmbedded(host: Application, isStudioProcess: Boolean = false) {\n"
            "        this.isStudioProcess = isStudioProcess\n"
            "        attachBaseContext(com.webtoapp.embedded.WebToAppContext.wrap(host))\n"
            "        onCreate()\n    }\n\n    override fun attachBaseContext(base: Context) {",
            "application-delegate",
        )
        text = replace_once(
            text,
            "        com.webtoapp.core.i18n.HostLanguage.applyBlocking(this)",
            "        if (isStudioProcess && previewTrust == PreviewTrust.HOST) {\n"
            "            com.webtoapp.embedded.StudioStartupLanguage.begin(this)\n"
            "        } else {\n"
            "            com.webtoapp.core.i18n.HostLanguage.applyBlocking(this)\n"
            "        }",
            "studio-startup-language-begin",
        )
    if rel == "java/com/webtoapp/core/startup/AppStartupManager.kt":
        text = replace_once(
            text,
            "        appScope.launch(Dispatchers.Default) {\n"
            "            securityStartup.initialize()\n"
            "        }\n"
            "        legacyHttpUrlMigrationStartup.initialize(appScope)\n"
            "        runtimeWarmupStartup.initialize(appScope)\n"
            "        backgroundServicesStartup.initialize(appScope)\n"
            "        AppLogger.system(\"Application\", \"onCreate completed\")",
            "        com.webtoapp.embedded.StudioStartupLanguage.whenLanguageReady(appScope) {\n"
            "            appScope.launch(Dispatchers.Default) {\n"
            "                securityStartup.initialize()\n"
            "            }\n"
            "            legacyHttpUrlMigrationStartup.initialize(appScope)\n"
            "            runtimeWarmupStartup.initialize(appScope)\n"
            "            backgroundServicesStartup.initialize(appScope)\n"
            "            AppLogger.system(\"Application\", \"onCreate completed\")\n"
            "        }",
            "studio-startup-language-gate",
        )
    if rel == "java/com/webtoapp/core/i18n/Strings.kt":
        text = replace_once(
            text,
            "        localizedContext = try {\n"
            "            LanguageManager.getInstance(baseContext).applyLanguage(baseContext, language)\n"
            "        } catch (_: Exception) {",
            "        localizedContext = try {\n"
            "            LanguageManager.getInstance(appContext).applyLanguage(appContext, language)\n"
            "        } catch (_: Exception) {",
            "studio-strings-app-context",
        )
    if rel == "java/com/webtoapp/ui/viewmodel/MainViewModel.kt":
        text = replace_once(
            text,
            "    val webAppSummaries: StateFlow<List<WebAppSummary>> = repository.allWebAppSummaries\n"
            "        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())\n\n"
            "    val categories: StateFlow<List<AppCategory>> = categoryRepository.allCategories\n"
            "        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())\n\n"
            "    private val categoryFilterStore = com.webtoapp.core.category.CategoryFilterStore(application)\n"
            "    private val appListSortStore = AppListSortStore(application)\n\n"
            "    private val _selectedCategoryId = MutableStateFlow<Long?>(null)\n"
            "    val selectedCategoryId: StateFlow<Long?> = _selectedCategoryId.asStateFlow()\n\n"
            "    init {\n"
            "        viewModelScope.launch {\n"
            "            if (!categoryFilterStore.rememberEnabled) return@launch\n"
            "            val saved = categoryFilterStore.loadSelection() ?: return@launch\n"
            "            _selectedCategoryId.value = when {\n"
            "                saved == -1L -> saved\n"
            "                saved > 0L -> {\n"
            "                    val existing = categoryRepository.allCategories.first()\n"
            "                    saved.takeIf { id -> existing.any { it.id == id } }\n"
            "                }\n"
            "                else -> null\n"
            "            }\n"
            "        }\n"
            "    }",
            "    val categories: StateFlow<List<AppCategory>> = categoryRepository.allCategories\n"
            "        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())\n\n"
            "    private val categoryFilterStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
            "        com.webtoapp.core.category.CategoryFilterStore(application)\n"
            "    }\n"
            "    private val appListSortStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
            "        AppListSortStore(application)\n"
            "    }",
            "studio-home-lazy-stores",
        )
        text = replace_once(
            text,
            "    private val _searchQuery = MutableStateFlow(\"\")\n"
            "    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()\n\n"
            "    private val _appListSort = MutableStateFlow(appListSortStore.load())\n"
            "    val appListSort: StateFlow<AppListSort> = _appListSort.asStateFlow()\n\n"
            "    fun setAppListSort(sort: AppListSort) {\n"
            "        if (_appListSort.value == sort) return\n"
            "        _appListSort.value = sort\n"
            "        appListSortStore.save(sort)\n"
            "    }\n\n"
            "    fun switchToCustomOrder(visibleIds: List<Long>) {\n"
            "        if (visibleIds.isEmpty()) return\n"
            "        if (_appListSort.value != AppListSort.CUSTOM) {\n"
            "            _appListSort.value = AppListSort.CUSTOM\n"
            "            appListSortStore.save(AppListSort.CUSTOM)\n"
            "        }\n"
            "        saveVisibleHomeOrder(visibleIds)\n"
            "    }\n\n"
            "    fun saveVisibleHomeOrder(visibleIdsInOrder: List<Long>) {\n"
            "        if (visibleIdsInOrder.isEmpty()) return\n"
            "        viewModelScope.launch {\n"
            "            try {\n"
            "                val fullIds = webAppSummaries.value\n"
            "                    .sortedForHome(AppListSort.CUSTOM)\n"
            "                    .map { it.id }\n"
            "                repository.setHomeSortOrder(mergeVisibleOrder(fullIds, visibleIdsInOrder))\n"
            "            } catch (e: Exception) {\n"
            "                _uiState.value = UiState.Error(e.message ?: Strings.saveFailed)\n"
            "            }\n"
            "        }\n"
            "    }",
            "    private val _searchQuery = MutableStateFlow(\"\")\n"
            "    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()\n\n"
            "    private val homeProjection = com.webtoapp.embedded.StudioHomeProjectionController(\n"
            "        scope = viewModelScope,\n"
            "        allSummariesFlow = repository.allWebAppSummaries,\n"
            "        categoriesFlow = categoryRepository.allCategories,\n"
            "        searchQuery = searchQuery,\n"
            "        loadCategoryPreference = { categoryFilterStore.rememberEnabled to categoryFilterStore.loadSelection() },\n"
            "        saveCategoryPreference = { categoryFilterStore.saveSelection(it) },\n"
            "        loadSortPreference = { appListSortStore.load() },\n"
            "        saveSortPreference = { appListSortStore.save(it) },\n"
            "        persistHomeOrder = { repository.setHomeSortOrder(it) },\n"
            "    )\n\n"
            "    internal val home: StateFlow<com.webtoapp.embedded.HomeBatch> = homeProjection.home\n"
            "    val selectedCategoryId: StateFlow<Long?> = homeProjection.selectedCategoryId\n"
            "    val appListSort: StateFlow<AppListSort> = homeProjection.appListSort\n\n"
            "    fun retryHome() {\n"
            "        homeProjection.retry()\n"
            "    }\n\n"
            "    fun setAppListSort(sort: AppListSort) {\n"
            "        homeProjection.setAppListSort(sort)\n"
            "    }\n\n"
            "    fun switchToCustomOrder(visibleIds: List<Long>) {\n"
            "        if (visibleIds.isEmpty()) return\n"
            "        homeProjection.setAppListSort(AppListSort.CUSTOM)\n"
            "        saveVisibleHomeOrder(visibleIds)\n"
            "    }\n\n"
            "    fun saveVisibleHomeOrder(visibleIdsInOrder: List<Long>) {\n"
            "        homeProjection.saveVisibleHomeOrder(\n"
            "            visibleIdsInOrder = visibleIdsInOrder,\n"
            "            onConflict = {\n"
            "                _uiState.value = UiState.Error(\n"
            "                    com.webtoapp.embedded.StudioStartupLanguage.studioString(\n"
            "                        getApplication(),\n"
            "                        com.webtoapp.R.string.wta_studio_reorder_conflict,\n"
            "                    )\n"
            "                )\n"
            "            },\n"
            "            onError = { e ->\n"
            "                _uiState.value = UiState.Error(e.message ?: Strings.saveFailed)\n"
            "            },\n"
            "        )\n"
            "    }",
            "studio-home-projection-wiring",
        )
        text = replace_once(
            text,
            "    val filteredApps: StateFlow<List<WebApp>> = combine(\n"
            "        webApps,\n"
            "        searchQuery.debounce(300),\n"
            "        selectedCategoryId,\n"
            "        appListSort\n"
            "    ) { apps, query, categoryId, sort ->\n"
            "        var filtered = apps\n\n"
            "        filtered = when (categoryId) {\n"
            "            null -> filtered\n"
            "            -1L -> filtered.filter { it.categoryId == null }\n"
            "            else -> filtered.filter { it.categoryId == categoryId }\n"
            "        }\n\n"
            "        if (query.isNotBlank()) {\n"
            "            filtered = filtered.filter {\n"
            "                it.name.contains(query, ignoreCase = true) ||\n"
            "                it.url.contains(query, ignoreCase = true)\n"
            "            }\n"
            "        }\n\n"
            "        filtered.sortedForHome(sort)\n"
            "    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())\n\n"
            "    val filteredSummaries: StateFlow<List<WebAppSummary>> = combine(\n"
            "        webAppSummaries,\n"
            "        searchQuery.debounce(300),\n"
            "        selectedCategoryId,\n"
            "        appListSort\n"
            "    ) { summaries, query, categoryId, sort ->\n"
            "        var filtered = summaries\n\n"
            "        filtered = when (categoryId) {\n"
            "            null -> filtered\n"
            "            -1L -> filtered.filter { it.categoryId == null }\n"
            "            else -> filtered.filter { it.categoryId == categoryId }\n"
            "        }\n\n"
            "        if (query.isNotBlank()) {\n"
            "            filtered = filtered.filter {\n"
            "                it.name.contains(query, ignoreCase = true) ||\n"
            "                it.url.contains(query, ignoreCase = true)\n"
            "            }\n"
            "        }\n\n"
            "        filtered.sortedForHome(sort)\n"
            "    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())",
            "    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)\n"
            "    val filteredApps: StateFlow<List<WebApp>> = combine(\n"
            "        webApps,\n"
            "        com.webtoapp.embedded.queries(searchQuery),\n"
            "        selectedCategoryId,\n"
            "        appListSort\n"
            "    ) { apps, query, categoryId, sort ->\n"
            "        Pair(apps, Triple(query, categoryId, sort))\n"
            "    }.mapLatest { (apps, criteria) ->\n"
            "        withContext(Dispatchers.Default) {\n"
            "            val (query, categoryId, sort) = criteria\n"
            "            var filtered = when (categoryId) {\n"
            "                null -> apps\n"
            "                -1L -> apps.filter { it.categoryId == null }\n"
            "                else -> apps.filter { it.categoryId == categoryId }\n"
            "            }\n"
            "            if (query.isNotBlank()) {\n"
            "                filtered = filtered.filter {\n"
            "                    it.name.contains(query, ignoreCase = true) ||\n"
            "                    it.url.contains(query, ignoreCase = true)\n"
            "                }\n"
            "            }\n"
            "            filtered.sortedForHome(sort)\n"
            "        }\n"
            "    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())",
            "studio-home-filtered-apps",
        )
        text = replace_once(
            text,
            "    fun selectCategory(categoryId: Long?) {\n"
            "        _selectedCategoryId.value = categoryId\n"
            "        categoryFilterStore.saveSelection(categoryId)\n"
            "    }",
            "    fun selectCategory(categoryId: Long?) {\n"
            "        homeProjection.selectCategory(categoryId)\n"
            "    }",
            "studio-home-select-category",
        )
        text = text.replace("_selectedCategoryId.value", "selectedCategoryId.value")
    if rel == "java/com/webtoapp/core/logging/AppLogger.kt":
        text = replace_once(
            text,
            "import java.io.File\n"
            "import java.io.FileWriter\n"
            "import java.io.PrintWriter\n"
            "import java.io.StringWriter",
            "import java.io.File\n"
            "import java.io.FileWriter\n"
            "import java.io.PrintWriter\n"
            "import java.io.RandomAccessFile\n"
            "import java.io.StringWriter\n"
            "import java.nio.ByteBuffer\n"
            "import java.nio.channels.FileChannel\n"
            "import java.nio.channels.FileLock\n"
            "import java.nio.charset.StandardCharsets\n"
            "import java.nio.file.Files\n"
            "import java.util.concurrent.ScheduledExecutorService",
            "studio-logger-imports",
        )
        text = replace_once(
            text,
            "    private val logBuffer = ConcurrentLinkedQueue<String>()\n"
            "    private val executor = Executors.newSingleThreadScheduledExecutor { r ->\n"
            "        Thread(r, \"AppLogger-Writer\").apply { isDaemon = true }\n"
            "    }",
            "    private val logBuffer = ConcurrentLinkedQueue<String>()\n"
            "    private val fileReady = AtomicBoolean(false)\n"
            "    private val lifecycleLock = Any()\n"
            "    private val fileIoLock = Any()\n"
            "    @Volatile private var logChannel: FileChannel? = null\n"
            "    @Volatile private var logLock: FileLock? = null\n"
            "    @Volatile private var writerThreadId: Long = -1L\n"
            "    private fun createExecutor(): ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->\n"
            "        Thread(r, \"AppLogger-Writer\").apply { isDaemon = true }\n"
            "    }\n"
            "    @Volatile private var executor: ScheduledExecutorService = createExecutor()",
            "studio-logger-state",
        )
        text = replace_once(
            text,
            "    @Synchronized\n"
            "    fun init(context: Context, fileLoggingEnabled: Boolean = true) {\n"
            "        if (isInitialized.get()) {\n"
            "            Log.w(TAG, \"AppLogger already initialized\")\n"
            "            return\n"
            "        }\n\n"
            "        try {\n"
            "            this.context = context.applicationContext\n"
            "            this.startTime = System.currentTimeMillis()\n"
            "            this.sessionId = generateSessionId()\n"
            "            this.fileLoggingEnabled = fileLoggingEnabled\n\n"
            "            if (!fileLoggingEnabled) {\n"
            "                isInitialized.set(true)\n"
            "                Log.d(TAG, \"AppLogger initialized (file logging disabled)\")\n"
            "                return\n"
            "            }\n\n"
            "            logDir = File(context.filesDir, LOG_DIR_NAME).apply {\n"
            "                if (!exists()) mkdirs()\n"
            "            }\n\n"
            "            val timestamp = fileNameFormat.get()!!.format(Date(startTime))\n"
            "            logFile = File(logDir, \"$LOG_FILE_PREFIX$timestamp$LOG_FILE_EXTENSION\")\n\n"
            "            cleanOldLogs()\n\n"
            "            setupCrashHandler()\n\n"
            "            startFlushTask()\n\n"
            "            isInitialized.set(true)\n\n"
            "            writeStartupInfo()\n\n"
            "            Log.d(TAG, \"AppLogger initialized, log file: ${logFile?.absolutePath}\")\n\n"
            "        } catch (e: Exception) {\n"
            "            Log.e(TAG, \"Failed to initialize AppLogger\", e)\n"
            "        }\n"
            "    }\n\n"
            "    @Synchronized\n"
            "    fun shutdown() {\n"
            "        if (!isInitialized.get() || isShutdown.get()) return\n\n"
            "        try {\n"
            "            isShutdown.set(true)\n\n"
            "            writeShutdownInfo()\n\n"
            "            flushBuffer()\n\n"
            "            executor.shutdown()\n"
            "            executor.awaitTermination(5, TimeUnit.SECONDS)\n\n"
            "            Log.d(TAG, \"AppLogger shutdown completed\")\n\n"
            "        } catch (e: Exception) {\n"
            "            Log.e(TAG, \"Error during AppLogger shutdown\", e)\n"
            "        }\n"
            "    }",
            "    fun init(context: Context, fileLoggingEnabled: Boolean = true) {\n"
            "        synchronized(lifecycleLock) {\n"
            "            if (isInitialized.get()) {\n"
            "                Log.w(TAG, \"AppLogger already initialized\")\n"
            "                return\n"
            "            }\n\n"
            "            try {\n"
            "                val appCtx = context.applicationContext ?: context\n"
            "                this.context = appCtx\n"
            "                this.startTime = System.currentTimeMillis()\n"
            "                this.sessionId = generateSessionId()\n"
            "                this.fileLoggingEnabled = fileLoggingEnabled\n"
            "                this.isShutdown.set(false)\n"
            "                this.fileReady.set(false)\n\n"
            "                if (!fileLoggingEnabled) {\n"
            "                    logDir = null\n"
            "                    logFile = null\n"
            "                    isInitialized.set(true)\n"
            "                    Log.d(TAG, \"AppLogger initialized (file logging disabled)\")\n"
            "                    return\n"
            "                }\n\n"
            "                val targetDir = File(appCtx.filesDir, LOG_DIR_NAME)\n"
            "                logDir = targetDir\n"
            "                val timestamp = fileNameFormat.get()!!.format(Date(startTime))\n"
            "                val candidateFile = File(targetDir, \"${LOG_FILE_PREFIX}${timestamp}_${sessionId}${LOG_FILE_EXTENSION}\")\n"
            "                logFile = candidateFile\n\n"
            "                setupCrashHandler()\n"
            "                isInitialized.set(true)\n\n"
            "                val writerExec = executor\n"
            "                writerExec.execute {\n"
            "                    writerThreadId = Thread.currentThread().id\n"
            "                    openSessionFileLocked(targetDir, candidateFile)\n"
            "                    if (fileReady.get()) {\n"
            "                        writeStartupInfo()\n"
            "                        flushBufferOnWriter()\n"
            "                        cleanOldLogs()\n"
            "                    }\n"
            "                }\n"
            "                startFlushTask()\n"
            "            } catch (e: Exception) {\n"
            "                Log.w(TAG, \"AppLogger init failed: type=${e.javaClass.simpleName}\")\n"
            "            }\n"
            "        }\n"
            "    }\n\n"
            "    fun shutdown() {\n"
            "        val execToAwait: ScheduledExecutorService? = synchronized(lifecycleLock) {\n"
            "            if (!isInitialized.get() || isShutdown.get()) return\n"
            "            isShutdown.set(true)\n"
            "            if (!fileLoggingEnabled) return\n"
            "            if (Thread.currentThread().id == writerThreadId) {\n"
            "                if (fileReady.get()) {\n"
            "                    writeShutdownInfo()\n"
            "                    flushBufferOnWriter()\n"
            "                }\n"
            "                closeActiveChannelLocked()\n"
            "                return\n"
            "            }\n"
            "            val exec = executor\n"
            "            runCatching {\n"
            "                exec.execute {\n"
            "                    if (fileReady.get()) {\n"
            "                        writeShutdownInfo()\n"
            "                        flushBufferOnWriter()\n"
            "                    }\n"
            "                    closeActiveChannelLocked()\n"
            "                }\n"
            "            }\n"
            "            exec.shutdown()\n"
            "            exec\n"
            "        }\n"
            "        try {\n"
            "            execToAwait?.awaitTermination(5, TimeUnit.SECONDS)\n"
            "        } catch (e: Exception) {\n"
            "            Log.w(TAG, \"AppLogger shutdown error: type=${e.javaClass.simpleName}\")\n"
            "        }\n"
            "    }\n\n"
            "    internal fun resetForTest() {\n"
            "        if (isInitialized.get() && !isShutdown.get()) {\n"
            "            shutdown()\n"
            "        }\n"
            "        synchronized(lifecycleLock) {\n"
            "            closeActiveChannelLocked()\n"
            "            logBuffer.clear()\n"
            "            fileReady.set(false)\n"
            "            isInitialized.set(false)\n"
            "            isShutdown.set(false)\n"
            "            logFile = null\n"
            "            logDir = null\n"
            "            context = null\n"
            "            writerThreadId = -1L\n"
            "            if (executor.isShutdown) {\n"
            "                executor = createExecutor()\n"
            "            }\n"
            "        }\n"
            "    }",
            "studio-logger-async-init-shutdown",
        )
        text = replace_once(
            text,
            "            if (fileLoggingEnabled) {\n"
            "                logBuffer.offer(logLine)\n\n"
            "                if (level.value >= Level.ERROR.value || logBuffer.size >= MAX_BUFFER_SIZE) {\n"
            "                    flushBuffer()\n"
            "                }\n"
            "            }",
            "            if (fileLoggingEnabled) {\n"
            "                logBuffer.offer(logLine)\n\n"
            "                if (level.value >= Level.ERROR.value || logBuffer.size >= MAX_BUFFER_SIZE) {\n"
            "                    scheduleFlush()\n"
            "                }\n"
            "            }",
            "studio-logger-async-error-flush",
        )
        text = replace_once(
            text,
            "    private fun startFlushTask() {\n"
            "        executor.scheduleWithFixedDelay({\n"
            "            try {\n"
            "                flushBuffer()\n"
            "                checkLogFileSize()\n"
            "            } catch (e: Exception) {\n"
            "                Log.e(TAG, \"Error in flush task\", e)\n"
            "            }\n"
            "        }, FLUSH_INTERVAL_MS, FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS)\n"
            "    }\n\n"
            "    @Synchronized\n"
            "    private fun flushBuffer() {\n"
            "        if (logBuffer.isEmpty()) return\n\n"
            "        try {\n"
            "            val file = logFile ?: return\n\n"
            "            FileWriter(file, true).use { writer ->\n"
            "                var line = logBuffer.poll()\n"
            "                while (line != null) {\n"
            "                    writer.append(line)\n"
            "                    writer.append(\"\\n\")\n"
            "                    line = logBuffer.poll()\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            Log.e(TAG, \"Failed to flush buffer\", e)\n"
            "        }\n"
            "    }\n\n"
            "    @Synchronized\n"
            "    private fun writeDirectly(content: String) {\n"
            "        try {\n"
            "            val file = logFile ?: return\n"
            "            FileWriter(file, true).use { writer ->\n"
            "                writer.append(content)\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            Log.e(TAG, \"Failed to write directly\", e)\n"
            "        }\n"
            "    }\n\n"
            "    private fun checkLogFileSize() {\n"
            "        try {\n"
            "            logFile?.let { file ->\n"
            "                if (file.exists() && file.length() > MAX_LOG_SIZE) {\n\n"
            "                    val timestamp = fileNameFormat.get()!!.format(Date())\n"
            "                    val newFile = File(logDir, \"${LOG_FILE_PREFIX}${timestamp}_cont$LOG_FILE_EXTENSION\")\n"
            "                    logFile = newFile\n\n"
            "                    writeDirectly(\"\\n[日志续写] 原文件: ${file.name} -> 新文件: ${newFile.name}\\n\")\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            Log.e(TAG, \"Failed to check log file size\", e)\n"
            "        }\n"
            "    }\n\n"
            "    private fun cleanOldLogs() {\n"
            "        try {\n"
            "            val logFiles = logDir?.listFiles()\n"
            "                ?.filter { it.name.startsWith(LOG_FILE_PREFIX) && it.name.endsWith(LOG_FILE_EXTENSION) }\n"
            "                ?.sortedByDescending { it.lastModified() }\n"
            "                ?: return\n\n"
            "            if (logFiles.size > MAX_LOG_FILES) {\n"
            "                logFiles.drop(MAX_LOG_FILES).forEach { file ->\n"
            "                    if (file.delete()) {\n"
            "                        Log.d(TAG, \"Deleted old log: ${file.name}\")\n"
            "                    }\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            Log.e(TAG, \"Failed to clean old logs\", e)\n"
            "        }\n"
            "    }",
            "    private fun startFlushTask() {\n"
            "        executor.scheduleWithFixedDelay({\n"
            "            try {\n"
            "                if (fileReady.get()) {\n"
            "                    flushBufferOnWriter()\n"
            "                    checkLogFileSize()\n"
            "                }\n"
            "            } catch (e: Exception) {\n"
            "                Log.w(TAG, \"Flush task error: type=${e.javaClass.simpleName}\")\n"
            "            }\n"
            "        }, FLUSH_INTERVAL_MS, FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS)\n"
            "    }\n\n"
            "    private fun scheduleFlush() {\n"
            "        if (!fileLoggingEnabled || isShutdown.get()) return\n"
            "        if (Thread.currentThread().id == writerThreadId) {\n"
            "            if (fileReady.get()) flushBufferOnWriter()\n"
            "            return\n"
            "        }\n"
            "        runCatching { executor.execute { if (fileReady.get()) flushBufferOnWriter() } }\n"
            "    }\n\n"
            "    private fun openSessionFileLocked(targetDir: File, primary: File) {\n"
            "        try {\n"
            "            if (!targetDir.exists()) targetDir.mkdirs()\n"
            "            var candidate = primary\n"
            "            for (attempt in 0..3) {\n"
            "                if (attempt > 0) {\n"
            "                    candidate = File(targetDir, \"${primary.nameWithoutExtension}_$attempt$LOG_FILE_EXTENSION\")\n"
            "                }\n"
            "                if (isSymbolicLinkSafe(candidate)) continue\n"
            "                val raf = RandomAccessFile(candidate, \"rw\")\n"
            "                val channel = raf.channel\n"
            "                val lock = runCatching { channel.tryLock() }.getOrNull()\n"
            "                if (lock != null) {\n"
            "                    channel.position(channel.size())\n"
            "                    logFile = candidate\n"
            "                    logChannel = channel\n"
            "                    logLock = lock\n"
            "                    fileReady.set(true)\n"
            "                    return\n"
            "                } else {\n"
            "                    runCatching { channel.close() }\n"
            "                }\n"
            "            }\n"
            "            Log.w(TAG, \"Unable to acquire exclusive lock for log file\")\n"
            "        } catch (e: Exception) {\n"
            "            Log.w(TAG, \"Open log file failed: type=${e.javaClass.simpleName}\")\n"
            "        }\n"
            "    }\n\n"
            "    private fun closeActiveChannelLocked() {\n"
            "        fileReady.set(false)\n"
            "        runCatching { logLock?.release() }\n"
            "        logLock = null\n"
            "        runCatching { logChannel?.close() }\n"
            "        logChannel = null\n"
            "    }\n\n"
            "    private fun flushBuffer() {\n"
            "        if (!fileLoggingEnabled) return\n"
            "        if (Thread.currentThread().id == writerThreadId) {\n"
            "            if (fileReady.get()) flushBufferOnWriter()\n"
            "            return\n"
            "        }\n"
            "        runCatching {\n"
            "            executor.submit { if (fileReady.get()) flushBufferOnWriter() }.get(2, TimeUnit.SECONDS)\n"
            "        }\n"
            "    }\n\n"
            "    private fun flushBufferOnWriter() {\n"
            "        synchronized(fileIoLock) {\n"
            "            if (!fileReady.get() || logBuffer.isEmpty()) return\n"
            "            val channel = logChannel ?: return\n"
            "            try {\n"
            "                val batch = StringBuilder()\n"
            "                var line = logBuffer.poll()\n"
            "                while (line != null) {\n"
            "                    batch.append(line).append('\\n')\n"
            "                    line = logBuffer.poll()\n"
            "                }\n"
            "                if (batch.isNotEmpty()) {\n"
            "                    val bytes = batch.toString().toByteArray(StandardCharsets.UTF_8)\n"
            "                    channel.write(ByteBuffer.wrap(bytes))\n"
            "                    channel.force(false)\n"
            "                }\n"
            "            } catch (e: Exception) {\n"
            "                Log.w(TAG, \"Flush buffer failed: type=${e.javaClass.simpleName}\")\n"
            "            }\n"
            "        }\n"
            "    }\n\n"
            "    private fun writeDirectly(content: String) {\n"
            "        synchronized(fileIoLock) {\n"
            "            try {\n"
            "                val channel = logChannel\n"
            "                if (channel != null && channel.isOpen) {\n"
            "                    channel.write(ByteBuffer.wrap(content.toByteArray(StandardCharsets.UTF_8)))\n"
            "                    channel.force(false)\n"
            "                    return\n"
            "                }\n"
            "                val file = logFile ?: return\n"
            "                if (isSymbolicLinkSafe(file)) return\n"
            "                FileWriter(file, true).use { writer -> writer.append(content) }\n"
            "            } catch (e: Exception) {\n"
            "                Log.w(TAG, \"Direct log write failed: type=${e.javaClass.simpleName}\")\n"
            "            }\n"
            "        }\n"
            "    }\n\n"
            "    private fun checkLogFileSize() {\n"
            "        try {\n"
            "            val currentFile = logFile ?: return\n"
            "            val dir = logDir ?: return\n"
            "            if (currentFile.exists() && currentFile.length() > MAX_LOG_SIZE) {\n"
            "                val timestamp = fileNameFormat.get()!!.format(Date())\n"
            "                val newFile = File(dir, \"${LOG_FILE_PREFIX}${timestamp}_${sessionId}_cont$LOG_FILE_EXTENSION\")\n"
            "                closeActiveChannelLocked()\n"
            "                openSessionFileLocked(dir, newFile)\n"
            "                if (fileReady.get()) {\n"
            "                    writeDirectly(\"\\n[日志续写] 原文件: ${currentFile.name} -> 新文件: ${logFile?.name}\\n\")\n"
            "                    cleanOldLogs()\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            Log.w(TAG, \"Log rotation check failed: type=${e.javaClass.simpleName}\")\n"
            "        }\n"
            "    }\n\n"
            "    private fun cleanOldLogs() {\n"
            "        try {\n"
            "            val activePath = logFile?.canonicalPath\n"
            "            val logFiles = logDir?.listFiles()\n"
            "                ?.filter { it.isFile && it.name.startsWith(LOG_FILE_PREFIX) && it.name.endsWith(LOG_FILE_EXTENSION) }\n"
            "                ?.sortedByDescending { it.lastModified() }\n"
            "                ?: return\n\n"
            "            if (logFiles.size > MAX_LOG_FILES) {\n"
            "                logFiles.drop(MAX_LOG_FILES).forEach { file ->\n"
            "                    if (isSymbolicLinkSafe(file)) return@forEach\n"
            "                    if (activePath != null && runCatching { file.canonicalPath }.getOrNull() == activePath) return@forEach\n"
            "                    if (isFileLockedByAnotherSession(file)) return@forEach\n"
            "                    file.delete()\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            Log.w(TAG, \"Clean old logs failed: type=${e.javaClass.simpleName}\")\n"
            "        }\n"
            "    }\n\n"
            "    private fun isSymbolicLinkSafe(file: File): Boolean =\n"
            "        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)\n\n"
            "    private fun isFileLockedByAnotherSession(file: File): Boolean {\n"
            "        return try {\n"
            "            RandomAccessFile(file, \"rw\").channel.use { ch ->\n"
            "                val probe = ch.tryLock()\n"
            "                if (probe == null) {\n"
            "                    true\n"
            "                } else {\n"
            "                    runCatching { probe.release() }\n"
            "                    false\n"
            "                }\n"
            "            }\n"
            "        } catch (_: Exception) {\n"
            "            true\n"
            "        }\n"
            "    }",
            "studio-logger-locked-rotation",
        )
    if rel == "java/com/webtoapp/core/nodejs/NodeServiceClient.kt":
        text = replace_once(
            text,
            "    private val pendingStartRequests = ConcurrentHashMap<String, CompletableDeferred<StartResult>>()\n\n"
            "    @Volatile private var lastServerUrl: String? = null",
            "    private val pendingStartRequests = ConcurrentHashMap<String, CompletableDeferred<StartResult>>()\n"
            "    private val pendingStopRequests = ConcurrentHashMap<Long, CompletableDeferred<com.webtoapp.embedded.StudioNodeSession.StopResult>>()\n"
            "    private val connectionEpochCounter = java.util.concurrent.atomic.AtomicLong(0L)\n"
            "    private val stopTokenCounter = java.util.concurrent.atomic.AtomicLong(0L)\n\n"
            "    internal fun currentConnectionEpoch(): Long = connectionEpochCounter.get()\n\n"
            "    @Volatile private var lastServerUrl: String? = null",
            "studio-node-client-epoch",
        )
        text = replace_once(
            text,
            "        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {\n"
            "            AppLogger.i(TAG, \"已连接 :webtoapp_nodejs NodeService binding=$name\")\n"
            "            ShellLogger.i(TAG, \"已连接 :webtoapp_nodejs NodeService binding=$name\")\n"
            "            serviceMessenger = Messenger(service)",
            "        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {\n"
            "            AppLogger.i(TAG, \"已连接 :webtoapp_nodejs NodeService binding=$name\")\n"
            "            ShellLogger.i(TAG, \"已连接 :webtoapp_nodejs NodeService binding=$name\")\n"
            "            connectionEpochCounter.incrementAndGet()\n"
            "            serviceMessenger = Messenger(service)",
            "studio-node-client-connected",
        )
        text = replace_once(
            text,
            "            pendingStartRequests.values.forEach { def ->\n"
            "                if (!def.isCompleted) {\n"
            "                    def.complete(StartResult.Failure(\":webtoapp_nodejs 进程已断开\", v8Exhausted = false))\n"
            "                }\n"
            "            }\n"
            "            pendingStartRequests.clear()",
            "            connectionEpochCounter.incrementAndGet()\n"
            "            pendingStartRequests.values.forEach { def ->\n"
            "                if (!def.isCompleted) {\n"
            "                    def.complete(StartResult.Failure(\":webtoapp_nodejs 进程已断开\", v8Exhausted = false))\n"
            "                }\n"
            "            }\n"
            "            pendingStartRequests.clear()\n"
            "            pendingStopRequests.values.forEach { def ->\n"
            "                if (!def.isCompleted) {\n"
            "                    def.complete(com.webtoapp.embedded.StudioNodeSession.StopResult.NotConnected)\n"
            "                }\n"
            "            }\n"
            "            pendingStopRequests.clear()",
            "studio-node-client-disconnected",
        )
        text = replace_once(
            text,
            "    suspend fun startServer(\n"
            "        context: Context,\n"
            "        projectDir: String,\n"
            "        entryFile: String,\n"
            "        portPref: Int,\n"
            "        portConflictMode: String = \"AUTO_KILL\",\n"
            "        envVars: Map<String, String>\n"
            "    ): StartResult = withContext(Dispatchers.IO) {\n"
            "        ensureBound(context)\n\n"
            "        val connected = withTimeoutOrNull(5_000L) { connectDeferred.await() }\n"
            "        if (connected == null || serviceMessenger == null) {\n"
            "            return@withContext StartResult.Failure(\"无法连接 :webtoapp_nodejs 子进程 (bindService 超时)\", v8Exhausted = false)\n"
            "        }\n\n"
            "        val requestId = UUID.randomUUID().toString()",
            "    suspend fun startServer(\n"
            "        context: Context,\n"
            "        projectDir: String,\n"
            "        entryFile: String,\n"
            "        portPref: Int,\n"
            "        portConflictMode: String = \"AUTO_KILL\",\n"
            "        envVars: Map<String, String>,\n"
            "        requestId: String = UUID.randomUUID().toString(),\n"
            "    ): StartResult = withContext(Dispatchers.IO) {\n"
            "        ensureBound(context)\n\n"
            "        val connected = withTimeoutOrNull(5_000L) { connectDeferred.await() }\n"
            "        if (connected == null || serviceMessenger == null) {\n"
            "            return@withContext StartResult.Failure(\"无法连接 :webtoapp_nodejs 子进程 (bindService 超时)\", v8Exhausted = false)\n"
            "        }",
            "studio-node-client-request-id",
        )
        text = replace_once(
            text,
            "    suspend fun stopServer(context: Context) = withContext(Dispatchers.IO) {",
            "    internal suspend fun sendTargetedStop(\n"
            "        requestId: String,\n"
            "        connection: Long,\n"
            "    ): com.webtoapp.embedded.StudioNodeSession.StopResult = withContext(Dispatchers.IO) {\n"
            "        if (connection != currentConnectionEpoch()) {\n"
            "            return@withContext com.webtoapp.embedded.StudioNodeSession.StopResult.NotConnected\n"
            "        }\n"
            "        val messenger = serviceMessenger\n"
            "            ?: return@withContext com.webtoapp.embedded.StudioNodeSession.StopResult.NotConnected\n"
            "        val token = stopTokenCounter.incrementAndGet()\n"
            "        val deferred = CompletableDeferred<com.webtoapp.embedded.StudioNodeSession.StopResult>()\n"
            "        pendingStopRequests[token] = deferred\n"
            "        val perStopReply = Messenger(object : Handler(callbackThread.looper) {\n"
            "            override fun handleMessage(msg: Message) {\n"
            "                if (msg.what == NodeServiceProtocol.MSG_SERVER_STOPPED) {\n"
            "                    val applied = msg.data?.getBoolean(NodeServiceProtocol.Keys.STOP_APPLIED, false) == true\n"
            "                    pendingStopRequests.remove(token)?.complete(\n"
            "                        if (applied) {\n"
            "                            com.webtoapp.embedded.StudioNodeSession.StopResult.Confirmed\n"
            "                        } else {\n"
            "                            com.webtoapp.embedded.StudioNodeSession.StopResult.Ignored\n"
            "                        }\n"
            "                    )\n"
            "                }\n"
            "            }\n"
            "        })\n"
            "        val msg = Message.obtain().apply {\n"
            "            what = NodeServiceProtocol.MSG_STOP_SERVER\n"
            "            data = Bundle().apply {\n"
            "                putString(NodeServiceProtocol.Keys.REQUEST_ID, requestId)\n"
            "            }\n"
            "            replyTo = perStopReply\n"
            "        }\n"
            "        try {\n"
            "            messenger.send(msg)\n"
            "        } catch (e: RemoteException) {\n"
            "            pendingStopRequests.remove(token)\n"
            "            AppLogger.w(TAG, \"targeted stop IPC failed: type=${e.javaClass.simpleName}\")\n"
            "            return@withContext com.webtoapp.embedded.StudioNodeSession.StopResult.SendFailed\n"
            "        }\n"
            "        lastServerUrl = null\n"
            "        val result = withTimeoutOrNull(3_000L) { deferred.await() }\n"
            "        pendingStopRequests.remove(token)\n"
            "        result ?: com.webtoapp.embedded.StudioNodeSession.StopResult.TimedOut\n"
            "    }\n\n"
            "    suspend fun stopServer(context: Context) = withContext(Dispatchers.IO) {",
            "studio-node-client-targeted-stop",
        )
    if rel == "java/com/webtoapp/core/nodejs/NodeRuntime.kt":
        text = replace_once(
            text,
            "import kotlinx.coroutines.Dispatchers\n"
            "import kotlinx.coroutines.GlobalScope\n"
            "import kotlinx.coroutines.flow.MutableStateFlow\n"
            "import kotlinx.coroutines.flow.StateFlow\n"
            "import kotlinx.coroutines.launch\n"
            "import kotlinx.coroutines.withContext",
            "import kotlinx.coroutines.CancellationException\n"
            "import kotlinx.coroutines.Dispatchers\n"
            "import kotlinx.coroutines.flow.MutableStateFlow\n"
            "import kotlinx.coroutines.flow.StateFlow\n"
            "import kotlinx.coroutines.withContext",
            "studio-node-runtime-imports",
        )
        text = replace_once(
            text,
            "class NodeRuntime(private val context: Context) {",
            "class NodeRuntime(context: Context) {\n"
            "    private val context: Context = context.applicationContext ?: context",
            "studio-node-runtime-app-context",
        )
        text = replace_once(
            text,
            "    @Volatile private var currentPort: Int = 0\n"
            "    @Volatile private var isRunning = false\n\n"
            "    private val serviceDeathListener: () -> Unit = {\n"
            "        if (isRunning) {\n"
            "            AppLogger.w(TAG, \":webtoapp_nodejs 子进程已死亡，重置 Node 运行状态\")\n"
            "            ShellLogger.w(TAG, \":webtoapp_nodejs 子进程已死亡，重置 Node 运行状态\")\n"
            "            val port = currentPort\n"
            "            currentPort = 0\n"
            "            isRunning = false\n"
            "            _serverState.value = ServerState.Stopped\n"
            "            if (port > 0) {\n"
            "                runCatching { PortManager.release(port) }\n"
            "            }\n"
            "        }\n"
            "    }\n\n"
            "    init {\n"
            "        NodeServiceClient.addServiceDeathListener(serviceDeathListener)\n"
            "    }",
            "    @Volatile private var currentPort: Int = 0\n"
            "    @Volatile private var isRunning = false\n"
            "    @Volatile private var activeLease: com.webtoapp.embedded.StudioNodeSession.Lease? = null\n"
            "    private val deathListenerRegistered = java.util.concurrent.atomic.AtomicBoolean(false)\n\n"
            "    private fun registerDeathListenerOnce() {\n"
            "        if (deathListenerRegistered.compareAndSet(false, true)) {\n"
            "            NodeServiceClient.addServiceDeathListener(serviceDeathListener)\n"
            "        }\n"
            "    }\n\n"
            "    private fun unregisterDeathListener() {\n"
            "        if (deathListenerRegistered.compareAndSet(true, false)) {\n"
            "            NodeServiceClient.removeServiceDeathListener(serviceDeathListener)\n"
            "        }\n"
            "    }\n\n"
            "    private val serviceDeathListener: () -> Unit = {\n"
            "        val deadLease = activeLease\n"
            "        activeLease = null\n"
            "        currentPort = 0\n"
            "        isRunning = false\n"
            "        _serverState.value = ServerState.Stopped\n"
            "        unregisterDeathListener()\n"
            "        if (deadLease != null) {\n"
            "            AppLogger.w(TAG, \":webtoapp_nodejs 子进程已死亡，重置 Node 运行状态\")\n"
            "            ShellLogger.w(TAG, \":webtoapp_nodejs 子进程已死亡，重置 Node 运行状态\")\n"
            "            com.webtoapp.embedded.StudioNodeSession.get(context).onServiceDied(deadLease.connection)\n"
            "        }\n"
            "    }",
            "studio-node-runtime-death-listener",
        )
        text = replace_once(
            text,
            "            _serverState.value = ServerState.Starting\n"
            "            NodeServiceClient.addServiceDeathListener(serviceDeathListener)\n\n"
            "            val customExtDir = prepareCustomNodeExtensionsDir(projectDir, customNodeExtensions)\n"
            "            val effectiveEnvVars = if (customExtDir != null) {\n"
            "                val mutableEnv = envVars.toMutableMap()\n"
            "                val baseNodePath = envVars[\"NODE_PATH\"] ?: File(projectDir, \"node_modules\").absolutePath\n"
            "                mutableEnv[\"NODE_PATH\"] = \"$baseNodePath:${customExtDir.absolutePath}\"\n"
            "                mutableEnv[\"LD_LIBRARY_PATH\"] = customExtDir.absolutePath\n"
            "                mutableEnv\n"
            "            } else {\n"
            "                envVars\n"
            "            }\n\n"
            "            val attempt1 = NodeServiceClient.startServer(\n"
            "                context = context,\n"
            "                projectDir = projectDir,\n"
            "                entryFile = entryFile,\n"
            "                portPref = port,\n"
            "                portConflictMode = portConflictMode.name,\n"
            "                envVars = effectiveEnvVars\n"
            "            )\n\n"
            "            val result = if (attempt1 is NodeServiceClient.StartResult.Failure && attempt1.v8Exhausted) {\n\n"
            "                AppLogger.w(TAG, \"V8 已耗尽（上次脚本崩了），重启 :webtoapp_nodejs 子进程后重试\")\n"
            "                ShellLogger.w(TAG, \"V8 已耗尽，重启 :webtoapp_nodejs 子进程后重试\")\n"
            "                NodeServiceClient.restartEngine(context)\n"
            "                NodeServiceClient.startServer(\n"
            "                    context = context,\n"
            "                    projectDir = projectDir,\n"
            "                    entryFile = entryFile,\n"
            "                    portPref = port,\n"
            "                    portConflictMode = portConflictMode.name,\n"
            "                    envVars = effectiveEnvVars\n"
            "                )\n"
            "            } else {\n"
            "                attempt1\n"
            "            }\n\n"
            "            when (result) {\n"
            "                is NodeServiceClient.StartResult.Success -> {\n"
            "                    currentPort = result.port\n"
            "                    isRunning = true\n"
            "                    _serverState.value = ServerState.Running(result.port)\n"
            "                    val projectId = File(projectDir).name\n"
            "                    PortManager.trackExternal(\n"
            "                        port = result.port,\n"
            "                        owner = \"nodejs:$projectId\",\n"
            "                        range = PortManager.PortRange.NODEJS\n"
            "                    )\n"
            "                    PortManager.registerStopHandler(result.port) {\n"
            "                        isRunning = false\n"
            "                        currentPort = 0\n"
            "                        _serverState.value = ServerState.Stopped\n"
            "                        val stopper = Thread({\n"
            "                            try {\n"
            "                                kotlinx.coroutines.runBlocking(Dispatchers.IO) {\n"
            "                                    NodeServiceClient.stopServer(context)\n"
            "                                }\n"
            "                            } catch (e: Exception) {\n"
            "                                AppLogger.w(TAG, \"stop handler 停止 Node 失败: ${e.message}\")\n"
            "                            }\n"
            "                        }, \"NodePortStop\")\n"
            "                        stopper.isDaemon = true\n"
            "                        stopper.start()\n"
            "                        // This stop handler runs on PortManager.release() from the UI's\n"
            "                        // onDispose — i.e. the main thread. The IPC stop can stall while\n"
            "                        // the :webtoapp_nodejs process is mid-restart; a 5s join would drop frames\n"
            "                        // or ANR. The handler thread finishes on its own either way.\n"
            "                        try {\n"
            "                            stopper.join(500L)\n"
            "                        } catch (_: InterruptedException) {\n"
            "                            Thread.currentThread().interrupt()\n"
            "                        }\n"
            "                    }\n"
            "                    AppLogger.i(TAG, \"Node.js 服务器已启动 (子进程): ${result.url}\")\n"
            "                    ShellLogger.i(TAG, \"Node.js 服务器已启动 (子进程): ${result.url}\")\n"
            "                    result.port\n"
            "                }\n"
            "                is NodeServiceClient.StartResult.Failure -> {\n"
            "                    AppLogger.e(TAG, \"Node.js 启动失败: ${result.message}\")\n"
            "                    ShellLogger.e(TAG, \"Node.js 启动失败: ${result.message}\")\n"
            "                    _serverState.value = ServerState.Error(result.message)\n"
            "                    isRunning = false\n"
            "                    currentPort = 0\n"
            "                    -1\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            AppLogger.e(TAG, \"启动 Node.js 服务器失败\", e)\n"
            "            ShellLogger.e(TAG, \"启动 Node.js 服务器失败: ${e.message}\")\n"
            "            _serverState.value = ServerState.Error(Strings.runtimeStartFailed(e.message ?: \"\"))\n"
            "            isRunning = false\n"
            "            currentPort = 0\n"
            "            -1\n"
            "        }\n"
            "    }\n\n"
            "    fun stopServer() {\n"
            "        val port = currentPort\n"
            "        try {\n"
            "            if (port > 0) {\n"
            "                PortManager.release(port)\n"
            "            } else {\n"
            "                @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)\n"
            "                GlobalScope.launch(Dispatchers.IO) {\n"
            "                    NodeServiceClient.stopServer(context)\n"
            "                }\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            AppLogger.w(TAG, \"停止 Node.js 服务器异常: ${e.message}\")\n"
            "        } finally {\n"
            "            NodeServiceClient.removeServiceDeathListener(serviceDeathListener)\n"
            "            currentPort = 0\n"
            "            isRunning = false\n"
            "            _serverState.value = ServerState.Stopped\n"
            "        }\n"
            "    }",
            "            _serverState.value = ServerState.Starting\n"
            "            registerDeathListenerOnce()\n\n"
            "            val session = com.webtoapp.embedded.StudioNodeSession.get(context)\n"
            "            val projectId = File(projectDir).name\n"
            "            val ownerTag = \"nodejs:$projectId\"\n"
            "            var lease = session.beginStart(ownerTag)\n"
            "            if (lease == null) {\n"
            "                val msg = Strings.runtimeStartFailed(\"previous stop state unconfirmed\")\n"
            "                _serverState.value = ServerState.Error(msg)\n"
            "                unregisterDeathListener()\n"
            "                isRunning = false\n"
            "                currentPort = 0\n"
            "                return@withContext -1\n"
            "            }\n"
            "            activeLease = lease\n"
            "            var sentToService = false\n\n"
            "            try {\n"
            "                val customExtDir = prepareCustomNodeExtensionsDir(projectDir, customNodeExtensions)\n"
            "                val effectiveEnvVars = if (customExtDir != null) {\n"
            "                    val mutableEnv = envVars.toMutableMap()\n"
            "                    val baseNodePath = envVars[\"NODE_PATH\"] ?: File(projectDir, \"node_modules\").absolutePath\n"
            "                    mutableEnv[\"NODE_PATH\"] = \"$baseNodePath:${customExtDir.absolutePath}\"\n"
            "                    mutableEnv[\"LD_LIBRARY_PATH\"] = customExtDir.absolutePath\n"
            "                    mutableEnv\n"
            "                } else {\n"
            "                    envVars\n"
            "                }\n\n"
            "                sentToService = true\n"
            "                val attempt1 = NodeServiceClient.startServer(\n"
            "                    context = context,\n"
            "                    projectDir = projectDir,\n"
            "                    entryFile = entryFile,\n"
            "                    portPref = port,\n"
            "                    portConflictMode = portConflictMode.name,\n"
            "                    envVars = effectiveEnvVars,\n"
            "                    requestId = lease.requestId,\n"
            "                )\n\n"
            "                val result = if (attempt1 is NodeServiceClient.StartResult.Failure && attempt1.v8Exhausted) {\n"
            "                    AppLogger.w(TAG, \"V8 已耗尽（上次脚本崩了），重启 :webtoapp_nodejs 子进程后重试\")\n"
            "                    ShellLogger.w(TAG, \"V8 已耗尽，重启 :webtoapp_nodejs 子进程后重试\")\n"
            "                    session.cancelStart(lease, sentToService = false)\n"
            "                    NodeServiceClient.restartEngine(context)\n"
            "                    val retryLease = session.beginStart(ownerTag)\n"
            "                    if (retryLease == null) {\n"
            "                        NodeServiceClient.StartResult.Failure(\"previous stop state unconfirmed\", v8Exhausted = false)\n"
            "                    } else {\n"
            "                        lease = retryLease\n"
            "                        activeLease = retryLease\n"
            "                        sentToService = true\n"
            "                        NodeServiceClient.startServer(\n"
            "                            context = context,\n"
            "                            projectDir = projectDir,\n"
            "                            entryFile = entryFile,\n"
            "                            portPref = port,\n"
            "                            portConflictMode = portConflictMode.name,\n"
            "                            envVars = effectiveEnvVars,\n"
            "                            requestId = retryLease.requestId,\n"
            "                        )\n"
            "                    }\n"
            "                } else {\n"
            "                    attempt1\n"
            "                }\n\n"
            "                when (result) {\n"
            "                    is NodeServiceClient.StartResult.Success -> {\n"
            "                        val bound = session.bindPort(lease, result.port, ownerTag)\n"
            "                        if (bound == null) {\n"
            "                            activeLease = null\n"
            "                            isRunning = false\n"
            "                            currentPort = 0\n"
            "                            _serverState.value = ServerState.Stopped\n"
            "                            unregisterDeathListener()\n"
            "                            -1\n"
            "                        } else {\n"
            "                            activeLease = bound\n"
            "                            currentPort = bound.port\n"
            "                            isRunning = true\n"
            "                            _serverState.value = ServerState.Running(bound.port)\n"
            "                            AppLogger.i(TAG, \"Node.js 服务器已启动 (子进程): ${result.url}\")\n"
            "                            ShellLogger.i(TAG, \"Node.js 服务器已启动 (子进程): ${result.url}\")\n"
            "                            bound.port\n"
            "                        }\n"
            "                    }\n"
            "                    is NodeServiceClient.StartResult.Failure -> {\n"
            "                        session.cancelStart(lease, sentToService = false)\n"
            "                        activeLease = null\n"
            "                        AppLogger.e(TAG, \"Node.js 启动失败: ${result.message}\")\n"
            "                        ShellLogger.e(TAG, \"Node.js 启动失败: ${result.message}\")\n"
            "                        _serverState.value = ServerState.Error(result.message)\n"
            "                        isRunning = false\n"
            "                        currentPort = 0\n"
            "                        unregisterDeathListener()\n"
            "                        -1\n"
            "                    }\n"
            "                }\n"
            "            } catch (c: CancellationException) {\n"
            "                session.cancelStart(lease, sentToService)\n"
            "                activeLease = null\n"
            "                isRunning = false\n"
            "                currentPort = 0\n"
            "                _serverState.value = ServerState.Stopped\n"
            "                unregisterDeathListener()\n"
            "                throw c\n"
            "            }\n"
            "        } catch (c: CancellationException) {\n"
            "            throw c\n"
            "        } catch (e: Exception) {\n"
            "            activeLease?.let { com.webtoapp.embedded.StudioNodeSession.get(context).cancelStart(it, sentToService = false) }\n"
            "            activeLease = null\n"
            "            AppLogger.e(TAG, \"启动 Node.js 服务器失败\", e)\n"
            "            ShellLogger.e(TAG, \"启动 Node.js 服务器失败: ${e.message}\")\n"
            "            _serverState.value = ServerState.Error(Strings.runtimeStartFailed(e.message ?: \"\"))\n"
            "            isRunning = false\n"
            "            currentPort = 0\n"
            "            unregisterDeathListener()\n"
            "            -1\n"
            "        }\n"
            "    }\n\n"
            "    fun stopServer() {\n"
            "        val lease = activeLease\n"
            "        val port = currentPort\n"
            "        try {\n"
            "            if (lease != null) {\n"
            "                com.webtoapp.embedded.StudioNodeSession.get(context).stop(lease)\n"
            "            } else if (port > 0) {\n"
            "                PortManager.release(port)\n"
            "            }\n"
            "        } catch (e: Exception) {\n"
            "            AppLogger.w(TAG, \"停止 Node.js 服务器异常: type=${e.javaClass.simpleName}\")\n"
            "        } finally {\n"
            "            unregisterDeathListener()\n"
            "            activeLease = null\n"
            "            currentPort = 0\n"
            "            isRunning = false\n"
            "            _serverState.value = ServerState.Stopped\n"
            "        }\n"
            "    }",
            "studio-node-runtime-session",
        )
    if rel == "java/com/webtoapp/ui/design/WtaControls.kt":
        text = replace_once(
            text,
            "    val onChange: (Boolean) -> Unit = { next ->\n"
            "        if (enabled && animSettings.hapticsEnabled) performHaptic(view)\n"
            "        onCheckedChange(next)\n"
            "    }\n\n"
            "    Switch(",
            "    val onChange: (Boolean) -> Unit = { next ->\n"
            "        if (enabled && animSettings.hapticsEnabled) performHaptic(view)\n"
            "        onCheckedChange(next)\n"
            "    }\n\n"
            "    if (com.webtoapp.embedded.WebToAppDesign.isInstalled) {\n"
            "        com.webtoapp.embedded.StudioSwitchControl(\n"
            "            checked = checked,\n"
            "            onCheckedChange = onChange,\n"
            "            modifier = modifier,\n"
            "            enabled = enabled,\n"
            "            thumbContent = thumbContent,\n"
            "            interactionSource = interactionSource,\n"
            "        )\n"
            "        return\n"
            "    }\n\n"
            "    Switch(",
            "studio-switch-dispatch",
        )
    if rel == "java/com/webtoapp/ui/screens/CreateAppApkSection.kt":
        text = replace_once(
            text,
            "    var keyPasswordInput by remember { mutableStateOf(\"\") }\n"
            "    var passwordVisible by remember { mutableStateOf(false) }\n"
            "    var importError by remember { mutableStateOf<String?>(null) }",
            "    var keyPasswordInput by remember { mutableStateOf(\"\") }\n"
            "    var importError by remember { mutableStateOf<String?>(null) }",
            "studio-signing-remove-shared-visibility",
        )
        text = replace_once(
            text,
            "                        text = Strings.keystorePasswordHint,\n"
            "                        style = MaterialTheme.typography.bodySmall,\n"
            "                        color = MaterialTheme.colorScheme.onSurfaceVariant\n"
            "                    )\n"
            "                    OutlinedTextField(\n"
            "                        value = passwordInput,\n"
            "                        onValueChange = {\n"
            "                            passwordInput = it\n"
            "                            importError = null\n"
            "                        },\n"
            "                        label = { Text(Strings.keystorePassword) },\n"
            "                        singleLine = true,\n"
            "                        visualTransformation = if (passwordVisible)\n"
            "                            androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                        else\n"
            "                            androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                        trailingIcon = {\n"
            "                            IconButton(onClick = { passwordVisible = !passwordVisible }) {\n"
            "                                Icon(\n"
            "                                    if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                    null\n"
            "                                )\n"
            "                            }\n"
            "                        },\n"
            "                        modifier = Modifier.fillMaxWidth(),\n"
            "                        isError = importError != null,\n"
            "                        supportingText = importError?.let { error ->\n"
            "                            { Text(error, color = MaterialTheme.colorScheme.error) }\n"
            "                        }\n"
            "                    )\n\n"
            "                    OutlinedTextField(\n"
            "                        value = keyPasswordInput,\n"
            "                        onValueChange = {\n"
            "                            keyPasswordInput = it\n"
            "                            importError = null\n"
            "                        },\n"
            "                        label = { Text(Strings.keyPasswordOptional) },\n"
            "                        singleLine = true,\n"
            "                        visualTransformation = if (passwordVisible)\n"
            "                            androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                        else\n"
            "                            androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                        modifier = Modifier.fillMaxWidth(),",
            "                        text = Strings.keystorePasswordHint,\n"
            "                        style = MaterialTheme.typography.bodySmall,\n"
            "                        color = MaterialTheme.colorScheme.onSurfaceVariant\n"
            "                    )\n"
            "                    var importStorePasswordVisible by remember(showImportPasswordDialog) { mutableStateOf(false) }\n"
            "                    var importKeyPasswordVisible by remember(showImportPasswordDialog) { mutableStateOf(false) }\n"
            "                    OutlinedTextField(\n"
            "                        value = passwordInput,\n"
            "                        onValueChange = {\n"
            "                            passwordInput = it\n"
            "                            importError = null\n"
            "                        },\n"
            "                        label = { Text(Strings.keystorePassword) },\n"
            "                        singleLine = true,\n"
            "                        visualTransformation = if (importStorePasswordVisible)\n"
            "                            androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                        else\n"
            "                            androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                        trailingIcon = {\n"
            "                            IconButton(onClick = { importStorePasswordVisible = !importStorePasswordVisible }) {\n"
            "                                Icon(\n"
            "                                    if (importStorePasswordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                    contentDescription = com.webtoapp.embedded.studioString(\n"
            "                                        if (importStorePasswordVisible) com.webtoapp.R.string.wta_studio_hide_field else com.webtoapp.R.string.wta_studio_show_field,\n"
            "                                        Strings.keystorePassword,\n"
            "                                    ),\n"
            "                                )\n"
            "                            }\n"
            "                        },\n"
            "                        modifier = Modifier.fillMaxWidth(),\n"
            "                        isError = importError != null,\n"
            "                        supportingText = importError?.let { error ->\n"
            "                            { Text(error, color = MaterialTheme.colorScheme.error) }\n"
            "                        }\n"
            "                    )\n\n"
            "                    OutlinedTextField(\n"
            "                        value = keyPasswordInput,\n"
            "                        onValueChange = {\n"
            "                            keyPasswordInput = it\n"
            "                            importError = null\n"
            "                        },\n"
            "                        label = { Text(Strings.keyPasswordOptional) },\n"
            "                        singleLine = true,\n"
            "                        visualTransformation = if (importKeyPasswordVisible)\n"
            "                            androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                        else\n"
            "                            androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                        trailingIcon = {\n"
            "                            IconButton(onClick = { importKeyPasswordVisible = !importKeyPasswordVisible }) {\n"
            "                                Icon(\n"
            "                                    if (importKeyPasswordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                    contentDescription = com.webtoapp.embedded.studioString(\n"
            "                                        if (importKeyPasswordVisible) com.webtoapp.R.string.wta_studio_hide_field else com.webtoapp.R.string.wta_studio_show_field,\n"
            "                                        Strings.keyPasswordOptional,\n"
            "                                    ),\n"
            "                                )\n"
            "                            }\n"
            "                        },\n"
            "                        modifier = Modifier.fillMaxWidth(),",
            "studio-signing-import-fields",
        )
        text = replace_once(
            text,
            "                    OutlinedTextField(\n"
            "                        value = passwordInput,\n"
            "                        onValueChange = { passwordInput = it },\n"
            "                        label = { Text(Strings.exportPassword) },\n"
            "                        singleLine = true,\n"
            "                        visualTransformation = if (passwordVisible)\n"
            "                            androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                        else\n"
            "                            androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                        trailingIcon = {\n"
            "                            IconButton(onClick = { passwordVisible = !passwordVisible }) {\n"
            "                                Icon(\n"
            "                                    if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                    null\n"
            "                                )\n"
            "                            }\n"
            "                        },\n"
            "                        modifier = Modifier.fillMaxWidth()\n"
            "                    )",
            "                    var exportPasswordVisible by remember(showExportPasswordDialog) { mutableStateOf(false) }\n"
            "                    OutlinedTextField(\n"
            "                        value = passwordInput,\n"
            "                        onValueChange = { passwordInput = it },\n"
            "                        label = { Text(Strings.exportPassword) },\n"
            "                        singleLine = true,\n"
            "                        visualTransformation = if (exportPasswordVisible)\n"
            "                            androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                        else\n"
            "                            androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                        trailingIcon = {\n"
            "                            IconButton(onClick = { exportPasswordVisible = !exportPasswordVisible }) {\n"
            "                                Icon(\n"
            "                                    if (exportPasswordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                    contentDescription = com.webtoapp.embedded.studioString(\n"
            "                                        if (exportPasswordVisible) com.webtoapp.R.string.wta_studio_hide_field else com.webtoapp.R.string.wta_studio_show_field,\n"
            "                                        Strings.exportPassword,\n"
            "                                    ),\n"
            "                                )\n"
            "                            }\n"
            "                        },\n"
            "                        modifier = Modifier.fillMaxWidth()\n"
            "                    )",
            "studio-signing-export-field",
        )
        text = replace_once(
            text,
            "    var passwordVisible by remember { mutableStateOf(false) }\n"
            "    var error by remember { mutableStateOf<String?>(null) }",
            "    var createPasswordVisible by remember { mutableStateOf(false) }\n"
            "    var error by remember { mutableStateOf<String?>(null) }",
            "studio-signing-create-state",
        )
        text = replace_once(
            text,
            "                    visualTransformation = if (passwordVisible)\n"
            "                        androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                    else\n"
            "                        androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                    trailingIcon = {\n"
            "                        IconButton(onClick = { passwordVisible = !passwordVisible }) {\n"
            "                            Icon(\n"
            "                                if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                null\n"
            "                            )\n"
            "                        }\n"
            "                    },",
            "                    visualTransformation = if (createPasswordVisible)\n"
            "                        androidx.compose.ui.text.input.VisualTransformation.None\n"
            "                    else\n"
            "                        androidx.compose.ui.text.input.PasswordVisualTransformation(),\n"
            "                    trailingIcon = {\n"
            "                        IconButton(onClick = { createPasswordVisible = !createPasswordVisible }) {\n"
            "                            Icon(\n"
            "                                if (createPasswordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,\n"
            "                                contentDescription = com.webtoapp.embedded.studioString(\n"
            "                                    if (createPasswordVisible) com.webtoapp.R.string.wta_studio_hide_field else com.webtoapp.R.string.wta_studio_show_field,\n"
            "                                    Strings.keystorePassword,\n"
            "                                ),\n"
            "                            )\n"
            "                        }\n"
            "                    },",
            "studio-signing-create-field",
        )
    if rel == "java/com/webtoapp/ui/screens/CreateAppScreen.kt":
        text = replace_once(
            text,
            "    Surface(\n"
            "        tonalElevation = 3.dp,\n"
            "        shadowElevation = 6.dp\n"
            "    ) {\n"
            "        Row(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .navigationBarsPadding()\n"
            "                .padding(horizontal = 16.dp, vertical = 12.dp),\n"
            "            horizontalArrangement = Arrangement.spacedBy(12.dp)\n"
            "        ) {\n"
            "            OutlinedButton(\n"
            "                onClick = onPreview,\n"
            "                enabled = canPreview,\n"
            "                modifier = Modifier.weight(1f)\n"
            "            ) {\n"
            "                if (isPreviewSaving) {\n"
            "                    WtaLoadingIndicator(size = 18.dp)\n"
            "                } else {\n"
            "                    Icon(Icons.Filled.PlayArrow, contentDescription = null)\n"
            "                }\n"
            "                Spacer(modifier = Modifier.width(8.dp))\n"
            "                Text(Strings.btnPreview)\n"
            "            }\n\n"
            "            Button(\n"
            "                onClick = onSave,\n"
            "                enabled = !isSaving,\n"
            "                modifier = Modifier.weight(1f)\n"
            "            ) {\n"
            "                if (isSaving) {\n"
            "                    WtaLoadingIndicator(size = 18.dp)\n"
            "                } else {\n"
            "                    Icon(Icons.Outlined.Save, contentDescription = null)\n"
            "                }\n"
            "                Spacer(modifier = Modifier.width(8.dp))\n"
            "                Text(Strings.btnSave)\n"
            "            }\n"
            "        }\n"
            "    }",
            "    com.webtoapp.embedded.StudioCreateAppBottomBar(\n"
            "        canPreview = canPreview,\n"
            "        isPreviewSaving = isPreviewSaving,\n"
            "        isSaving = isSaving,\n"
            "        onPreview = onPreview,\n"
            "        onSave = onSave,\n"
            "    )",
            "studio-create-app-bottom-bar",
        )
    if rel == "java/com/webtoapp/ui/screens/OfflinePackPreviewScreen.kt":
        text = replace_once(
            text,
            "        topBar = {\n"
            "            TopAppBar(\n"
            "                title = { Text(Strings.offlinePackPreviewTitle) },\n"
            "                navigationIcon = {\n"
            "                    IconButton(onClick = back) {\n"
            "                        Icon(Icons.AutoMirrored.Filled.ArrowBack, Strings.back)\n"
            "                    }\n"
            "                },\n"
            "                actions = {\n"
            "                    TextButton(onClick = onSave) { Text(Strings.btnSave) }\n"
            "                }\n"
            "            )\n"
            "        }",
            "        topBar = {\n"
            "            com.webtoapp.ui.design.WtaTopBar(\n"
            "                title = Strings.offlinePackPreviewTitle,\n"
            "                onBack = back,\n"
            "                actions = {\n"
            "                    TextButton(onClick = onSave) { Text(Strings.btnSave) }\n"
            "                },\n"
            "            )\n"
            "        }",
            "studio-offline-preview-topbar",
        )
    if rel == "java/com/webtoapp/ui/codepreview/HtmlPreviewActivity.kt":
        text = replace_once(
            text,
            "        topBar = {\n"
            "            TopAppBar(\n"
            "                title = {\n"
            "                    Column {\n"
            "                        Text(title, style = MaterialTheme.typography.titleMedium)\n"
            "                        if (currentUrl.isNotEmpty()) {\n"
            "                            Text(\n"
            "                                currentUrl,\n"
            "                                style = MaterialTheme.typography.labelSmall,\n"
            "                                color = MaterialTheme.colorScheme.outline,\n"
            "                                maxLines = 1\n"
            "                            )\n"
            "                        }\n"
            "                    }\n"
            "                },\n"
            "                navigationIcon = {\n"
            "                    IconButton(onClick = onBack) {\n"
            "                        Icon(Icons.Default.Close, Strings.close)\n"
            "                    }\n"
            "                },\n"
            "                actions = {",
            "        topBar = {\n"
            "            com.webtoapp.ui.design.WtaTopBar(\n"
            "                title = title,\n"
            "                subtitle = currentUrl.takeIf { it.isNotEmpty() },\n"
            "                onBack = onBack,\n"
            "                actions = {",
            "studio-html-preview-topbar",
        )
    if rel == "java/com/webtoapp/ui/agent/components/AgentPanel.kt":
        text = replace_once(
            text,
            "    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)\n"
            "    val scope = rememberCoroutineScope()\n"
            "    ModalBottomSheet(\n"
            "        onDismissRequest = { if (dismissEnabled) onDismiss() },\n"
            "        sheetGesturesEnabled = dismissEnabled,\n"
            "        properties = ModalBottomSheetProperties(\n"
            "            shouldDismissOnBackPress = dismissEnabled,\n"
            "            shouldDismissOnClickOutside = dismissEnabled\n"
            "        ),\n"
            "        sheetState = sheetState,\n"
            "        containerColor = MaterialTheme.colorScheme.surface,\n"
            "        shape = RoundedCornerShape(topStart = WtaRadius.Dialog, topEnd = WtaRadius.Dialog)\n"
            "    ) {",
            "    com.webtoapp.embedded.StudioGuardedDrawer(\n"
            "        onDismiss = onDismiss,\n"
            "        dismissEnabled = dismissEnabled,\n"
            "    ) { dismiss ->",
            "studio-agent-panel-drawer",
        )
        text = replace_once(
            text,
            "                WtaIconButton(\n"
            "                    icon = Icons.Outlined.Close,\n"
            "                    contentDescription = closeLabel,\n"
            "                    enabled = dismissEnabled,\n"
            "                    onClick = {\n"
            "                        scope.launch {\n"
            "                            sheetState.hide()\n"
            "                            if (!sheetState.isVisible) onDismiss()\n"
            "                        }\n"
            "                    }\n"
            "                )",
            "                WtaIconButton(\n"
            "                    icon = Icons.Outlined.Close,\n"
            "                    contentDescription = closeLabel,\n"
            "                    enabled = dismissEnabled,\n"
            "                    onClick = dismiss\n"
            "                )",
            "studio-agent-panel-close",
        )
    if rel == "java/com/webtoapp/ui/screens/CreateGalleryAppScreen.kt":
        text = replace_once(
            text,
            "    if (showSettingsSheet) {\n"
            "        ModalBottomSheet(\n"
            "            onDismissRequest = { showSettingsSheet = false },\n"
            "            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)\n"
            "        ) {\n"
            "            GallerySettingsSheet(\n"
            "                loop = loop, onLoopChange = { loop = it },\n"
            "                autoPlay = autoPlay, onAutoPlayChange = { autoPlay = it },\n"
            "                imageInterval = imageInterval, onImageIntervalChange = { imageInterval = it },\n"
            "                enableAudio = enableAudio, onEnableAudioChange = { enableAudio = it },\n"
            "                videoAutoNext = videoAutoNext, onVideoAutoNextChange = { videoAutoNext = it },\n"
            "                onDismiss = { showSettingsSheet = false }\n"
            "            )\n"
            "        }\n"
            "    }",
            "    if (showSettingsSheet) {\n"
            "        com.webtoapp.embedded.StudioModalDrawer(\n"
            "            onDismiss = { showSettingsSheet = false },\n"
            "        ) { dismiss ->\n"
            "            GallerySettingsSheet(\n"
            "                loop = loop, onLoopChange = { loop = it },\n"
            "                autoPlay = autoPlay, onAutoPlayChange = { autoPlay = it },\n"
            "                imageInterval = imageInterval, onImageIntervalChange = { imageInterval = it },\n"
            "                enableAudio = enableAudio, onEnableAudioChange = { enableAudio = it },\n"
            "                videoAutoNext = videoAutoNext, onVideoAutoNextChange = { videoAutoNext = it },\n"
            "                onDismiss = dismiss\n"
            "            )\n"
            "        }\n"
            "    }",
            "studio-gallery-drawer",
        )
    if rel == "java/com/webtoapp/ui/plugin/PluginSurface.kt":
        text = replace_once(
            text,
            "    ModalBottomSheet(onDismissRequest = onDismiss) {\n"
            "        Column(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .padding(bottom = 24.dp)\n"
            "        ) {",
            "    com.webtoapp.embedded.StudioModalDrawer(onDismiss = onDismiss) { _ ->\n"
            "        Column(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .padding(bottom = 24.dp)\n"
            "        ) {",
            "studio-plugin-picker-drawer",
        )
        text = replace_once(
            text,
            "    ModalBottomSheet(onDismissRequest = onDismiss) {\n"
            "        Column(Modifier.fillMaxWidth().height(480.dp)) {\n"
            "            PluginPanelTitle(request, onDismiss)\n"
            "            PluginPanelWebView(request, Modifier.fillMaxSize())\n"
            "        }\n"
            "    }",
            "    com.webtoapp.embedded.StudioModalDrawer(onDismiss = onDismiss) { dismiss ->\n"
            "        val panelMaxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.72f)\n"
            "            .coerceIn(280.dp, 480.dp)\n"
            "        Column(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = panelMaxHeight)) {\n"
            "            PluginPanelTitle(request, dismiss)\n"
            "            PluginPanelWebView(request, Modifier.fillMaxWidth().weight(1f))\n"
            "        }\n"
            "    }",
            "studio-plugin-panel-drawer",
        )
    if rel == "java/com/webtoapp/ui/components/LongPressMenu.kt":
        text = replace_once(
            text,
            "    val sheetState = rememberModalBottomSheetState()\n\n"
            "    ModalBottomSheet(\n"
            "        onDismissRequest = onDismiss,\n"
            "        sheetState = sheetState,\n"
            "        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)\n"
            "    ) {\n"
            "        Column(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .padding(bottom = 32.dp)\n"
            "        ) {\n"
            "            when (result) {\n"
            "                is LongPressHandler.LongPressResult.Image -> {\n"
            "                    ImageMenuContent(",
            "    com.webtoapp.embedded.StudioModalDrawer(onDismiss = onDismiss) { _ ->\n"
            "        Column(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .padding(bottom = 32.dp)\n"
            "        ) {\n"
            "            when (result) {\n"
            "                is LongPressHandler.LongPressResult.Image -> {\n"
            "                    ImageMenuContent(",
            "studio-longpress-drawer-main",
        )
        text = replace_once(
            text,
            "    val sheetState = rememberModalBottomSheetState()\n\n"
            "    ModalBottomSheet(\n"
            "        onDismissRequest = onDismiss,\n"
            "        sheetState = sheetState,\n"
            "        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)\n"
            "    ) {\n"
            "        Column(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .padding(bottom = 32.dp)\n"
            "        ) {\n"
            "            when (result) {\n"
            "                is LongPressHandler.LongPressResult.Image -> {\n"
            "                    SimpleImageMenuContent(",
            "    com.webtoapp.embedded.StudioModalDrawer(onDismiss = onDismiss) { _ ->\n"
            "        Column(\n"
            "            modifier = Modifier\n"
            "                .fillMaxWidth()\n"
            "                .padding(bottom = 32.dp)\n"
            "        ) {\n"
            "            when (result) {\n"
            "                is LongPressHandler.LongPressResult.Image -> {\n"
            "                    SimpleImageMenuContent(",
            "studio-longpress-drawer-simple",
        )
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
