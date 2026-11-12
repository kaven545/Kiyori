"""Reviewed Kiyori presentation changes over the immutable upstream snapshot.

Execution algorithms, storage formats and model/backend code are intentionally untouched.
Library summaries stay at the existing ViewModel owner and only feed navigation presentation.
Every structural anchor fails closed when the upstream source changes.
"""
from pathlib import Path
import re


def adapt_values(path: Path, text: str) -> str:
    if path.name == "strings.xml":
        # Remove the actual localized entries, not just their now-unreachable navigation.
        text = re.sub(r'\s*<string name="(?:support_[^"]+|drawer_support)">.*?</string>', "", text, flags=re.S)
        # Paths describe existing user files and must remain truthful; legal model notices
        # retain their original terms. Only current-product prose changes its subject.
        text = re.sub(r'(?<!Download/)(?<!Movies/)Nightmare(?: Mobile)?', "Kiyori", text)
    elif path.name == "colors.xml":
        text = text.replace("#0D0914", "#FFFFFF")
    elif path.name == "themes.xml":
        text = text.replace('parent="android:Theme.Material.NoActionBar"',
                            'parent="android:Theme.Material.Light.NoActionBar"')
    return text


def once(text: str, before: str, after: str) -> str:
    if text.count(before) != 1:
        raise ValueError(f"UI adaptation anchor count {text.count(before)}: {before[:90]}")
    return text.replace(before, after)


def adapt(path: Path, text: str) -> str:
    name = path.name
    if name == "MainActivity.kt":
        text = once(text, '    var saveRequest by remember { androidx.compose.runtime.mutableIntStateOf(0) }',
                    '    var saveRequest by remember { androidx.compose.runtime.mutableIntStateOf(0) }\n'
                    '    LaunchedEffect(drawerOpen) { if (drawerOpen) vm.refreshDrawerSummaries() }')
        # A new singleTop intent must refresh presentation without rebuilding the runtime.
        text = once(text, "    private var pendingNonce by mutableIntStateOf(0)",
                    "    private var pendingNonce by mutableIntStateOf(0)\n"
                    "    private var hostIntent by mutableStateOf<Intent?>(null)")
        text = once(text, "        super.onCreate(savedInstanceState)",
                    "        super.onCreate(savedInstanceState)\n        hostIntent = intent")
        text = once(text, "        setIntent(intent)\n", "        setIntent(intent)\n        hostIntent = intent\n")
        start = text.index("        // ⭐ First: a Java crash")
        end = text.index("        setContent {", start)
        initialization = text[start:end]
        initialization = once(initialization, "        enableEdgeToEdge()\n", "")
        initialization = once(initialization, "        if (savedInstanceState == null) takeOp(intent)\n", "")
        initialization = re.sub(r"\bthis\b", "this@MainActivity", initialization)
        text = text[:start] + "        enableEdgeToEdge()\n" + text[end:]
        text = once(text, "        setContent {\n", """        val chrome = com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome()
        setContent {
            // 观察新 Intent，让返回宿主改外观后的再次进入及时应用最新快照。
            chrome.Theme(intent = hostIntent) {
                com.abrah.nightmare.embedded.ImageGenerationStartup(
                    initialize = {
                        prepareImageGeneration()
                        if (savedInstanceState == null) takeOp(intent)
                    },
                ) {
"""
        )
        marker = "    /**\n     * ⚠ Required, not belt-and-braces."
        text = once(text, marker, """    // 先让宿主首帧可见，再按原顺序在 IO 线程准备目录和偏好。
    // NODE_TYPES / ViewModel 必须等待全部初始化完成，不能让异步刷新污染新工作流默认值。
    private suspend fun prepareImageGeneration() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
""" + initialization + "    }\n\n" + marker)
        text = once(text, "            }\n        }\n    }\n\n    // 先让宿主首帧", "            }\n                }\n            }\n        }\n    }\n\n    // 先让宿主首帧")
        dark_start = text.index("            val dark = when (vm.theme)")
        dark_end = text.index("            // ⚠⚠ The bar ICONS", dark_start)
        text = text[:dark_start] + "            val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f\n" + text[dark_end:]
        text = once(text, "import android.content.Intent", "import androidx.compose.ui.graphics.luminance\nimport android.content.Intent")
        text = once(text, '        "Nightmare",\n', '        "图片生成",\n')
        text = once(text, """    ) {
        Text(
            version,
            style = NoteTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
""", "    )\n}\n")
    elif name == "ShellDrawer.kt":
        start = text.index("    BackHandler(enabled = open")
        end = text.index('/** ⭐ A state as an outlined badge', start)
        text = text[:start] + """    com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome().Drawer(
        open, onClose, onModels, onFlows, onResults, flowName, flowDirty,
        onSaveFlow, load, onSettings, onAbout,
    )
}

""" + text[end:]
        text = once(text, "    com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome().Drawer(",
                    "    if (!open && com.abrah.nightmare.embedded.ImageGenerationDesign.chrome == null) return\n"
                    "    com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome().Drawer(")
    elif name == "LibraryScreen.kt":
        start = text.index('    // ⚠⚠⚠ **The wordmark SHRINKS')
        end = text.index('/**\n * ⭐ A **pill**', start)
        text = text[:start] + """    Text("图片生成", modifier = modifier, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

""" + text[end:]
    elif name == "PullDownSheet.kt":
        anchor = "    val scope = rememberCoroutineScope()\n"
        text = once(text, anchor, """    com.abrah.nightmare.embedded.ImageGenerationDesign.chrome?.let { chrome ->
        chrome.Sheet(onDismiss, overlay, onMenu, content)
        return
    }
""" + anchor)
    elif name == "Theme.kt":
        anchor = "    val context = androidx.compose.ui.platform.LocalContext.current\n"
        text = once(text, anchor, """    com.abrah.nightmare.embedded.ImageGenerationDesign.chrome?.let { chrome ->
        chrome.Theme {
            val scheme = MaterialTheme.colorScheme
            val light = scheme.background.luminance() > 0.5f
            com.abrah.nightmare.canvas.CanvasColors.light = light
            com.abrah.nightmare.canvas.CanvasColors.black = false
            com.abrah.nightmare.canvas.CanvasColors.selection = scheme.primary to scheme.primaryContainer
            com.abrah.nightmare.canvas.CanvasColors.hostColors = scheme
            content()
        }
        return
    }
""" + anchor)
        text = once(text, "import android.os.Build", "import androidx.compose.ui.graphics.luminance\nimport android.os.Build")
        start = text.index("val NoteTextStyle: TextStyle by lazy {")
        end = text.index("\n}\n", start) + 3
        text = text[:start] + "val NoteTextStyle: TextStyle\n    @Composable get() = MaterialTheme.typography.bodySmall\n" + text[end:]
        text = once(text, "val sheet = 24.dp", "val sheet = 28.dp")
    elif name == "SettingsScreen.kt":
        start = text.index('                StudioCard {\n                    SectionHeading(stringResource(R.string.theme_title))')
        end = text.index('                // ⭐ The views', start)
        text = text[:start] + """                StudioCard {
                    Text("外观与字体", style = MaterialTheme.typography.titleSmall)
                    Text("跟随 Kiyori 全局设置", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
""" + text[end:]
        text = once(text, 'detail = "Android/data/com.abrah.nightmare/files",',
                    'detail = ctx.getExternalFilesDir(null)?.absolutePath ?: ctx.filesDir.absolutePath,')
    elif name == "GraphCanvas.kt":
        text = once(text, "object CanvasColors {", "object CanvasColors {\n"
                    "    var hostColors by androidx.compose.runtime.mutableStateOf<androidx.compose.material3.ColorScheme?>(null)\n")
        roles = {"background": "background", "grid": "outlineVariant", "nodeBody": "surfaceContainerLow",
                 "nodeStroke": "outlineVariant", "title": "onSurface", "label": "onSurfaceVariant", "edge": "outline"}
        for prop, role in roles.items():
            pattern = rf"(    val {prop} get\(\) = )([^\n]+)"
            text, count = re.subn(pattern, lambda m: m[1] + f"hostColors?.{role} ?: (" + m[2] + ")", text)
            if count != 1:
                raise ValueError(f"Canvas role anchor: {prop}: {count}")
    elif name == "ModelBrowser.kt":
        text = text.replace("Color(0xFF34C38F)", "MaterialTheme.studio.success")
    elif name == "OpService.kt":
        text = once(text, '.setContentTitle("Nightmare harness")', '.setContentTitle("Kiyori 图片生成诊断")')
    elif name == "LlmClient.kt":
        text = once(text, 'setRequestProperty("X-Title", "Nightmare")', 'setRequestProperty("X-Title", "Kiyori")')
    elif name == "StudioControls.kt":
        text = once(text, "private val MainControlHeight = 48.dp", "private val MainControlHeight = 40.dp")
        # Compact visuals retain Material's 48dp minimum interactive target.
        text = text.replace("contentPadding: PaddingValues = ButtonDefaults.ContentPadding", "contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp)")
        text = once(text, ") = OutlinedButton(\n    onClick, modifier, enabled, shape, colors, elevation, border,",
                    ") = androidx.compose.material3.TextButton(\n    onClick, modifier, enabled, shape, colors, elevation, null,")
    elif name == "ScreenHeader.kt":
        text = once(text, "style = MaterialTheme.typography.headlineSmall", "style = MaterialTheme.typography.titleMedium")
    elif name == "Studio.kt":
        text = once(text, "else MaterialTheme.colorScheme.surfaceVariant", "else MaterialTheme.colorScheme.surfaceContainerLow")
        text = once(text, "val border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) MaterialTheme.studio.accentText else MaterialTheme.colorScheme.outline)",
                    "val border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null")
        text = once(text, "val SCREEN_GUTTER = 12.dp", "val SCREEN_GUTTER = 16.dp")
        text = once(text, "style = MaterialTheme.typography.headlineSmall", "style = MaterialTheme.typography.titleMedium")
        text = once(text, 'Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)\n',
                    'Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)\n')
    # Page prose and explicit text sizes inherit host typography/font scaling. Do not touch
    # graph coordinates, image pixels, measured counters or intentional preview overlays.
    if name not in {"Theme.kt", "RunFrame.kt", "CanvasDrawing.kt"} and ("ui" in path.parts or "canvas" in path.parts):
        roles = {10: "labelSmall", 11: "labelSmall", 12: "bodySmall", 13: "labelLarge",
                 14: "bodyMedium", 15: "bodyMedium", 16: "bodyLarge", 18: "titleMedium",
                 20: "titleLarge", 22: "titleLarge", 24: "titleLarge", 28: "headlineSmall"}
        text = re.sub(r"fontSize = (10|11|12|13|14|15|16|18|20|22|24|28)\.sp",
                      lambda m: "fontSize = MaterialTheme.typography." + roles[int(m[1])] + ".fontSize", text)
        text = text.replace("MaterialTheme.typography.bodyLarge", "MaterialTheme.typography.bodyMedium")
        if name in {"AgentScreen.kt", "ReviewSheet.kt", "ModelBrowser.kt"}:
            text = text.replace("MaterialTheme.typography.titleLarge", "MaterialTheme.typography.titleMedium")
        if name == "ResultsScreen.kt":
            text = text.replace("lineHeight = 14.sp", "lineHeight = MaterialTheme.typography.labelSmall.lineHeight")
        if name == "ReviewSheet.kt":
            text = text.replace(".height(56.dp)", ".heightIn(min = 40.dp)")
            text = once(text, "import androidx.compose.foundation.layout.height", "import androidx.compose.foundation.layout.heightIn\nimport androidx.compose.foundation.layout.height")
    return adapt_navigation(path, text)


def adapt_navigation(path: Path, text: str) -> str:
    """Root destinations are pages; transient editors retain the existing sheet contract."""
    chrome = "com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome()"
    name = path.name
    if name == "MainActivity.kt":
        text = once(text, "            onResults = { vm.setResultsVisible(true) },",
                    "            onResults = { vm.setResultsVisible(true) },\n"
                    "            onDeviceInfo = { vm.setDeviceInfoVisible(true) },")
        text = once(text, "DeviceSheet(vm.deviceCaps, onDismiss = { vm.setDeviceInfoVisible(false) })",
                    "DeviceSheet(vm.deviceCaps, onDismiss = { vm.setDeviceInfoVisible(false) },\n"
                    "                load = vm.load?.let { shellLoadOf(it, vm.modelLabel) })")
        text = once(text, "            onSaveFlow = { vm.closeLibrary(); vm.setCanvasVisible(true); saveRequest++ },\n"
                    "            load = vm.load?.let { shellLoadOf(it, vm.modelLabel) },",
                    "            modelCount = vm.modelRows.count { it.installed }.takeIf { vm.modelRows.isNotEmpty() },\n"
                    "            flowCount = vm.savedWorkflows.size.takeIf { vm.drawerSummariesReady },\n"
                    "            resultCount = vm.kept.size.takeIf { vm.drawerSummariesReady },\n"
                    "            workflows = vm.savedWorkflows.map { it.name },\n"
                    "            onOpenWorkflow = { name -> vm.closeLibrary(); vm.setCanvasVisible(true); vm.openSaved(name) },")
        text = once(text, "            onAbout = { vm.setDeviceInfoVisible(true) },\n", "")
        text = once(text, "com.abrah.nightmare.ui.PullDownSheet(onDismiss = vm::closeLibrary, onMenu = { drawerOpen = true }, overlay = sidebar)",
                    chrome + '.Page(title = stringResource(vm.libraryTab.labelRes), onDismiss = vm::closeLibrary, overlay = sidebar)')
        text = once(text, "com.abrah.nightmare.ui.PullDownSheet(onDismiss = { vm.setCanvasVisible(true) }, onMenu = { drawerOpen = true }, overlay = sidebar)",
                    chrome + '.Page(title = stringResource(R.string.settings), onDismiss = { vm.setCanvasVisible(true) }, overlay = sidebar)')
        # Full-page Dialog owns Back. A second activity BackHandler would close settings
        # behind its own category rather than letting the window resolve its focused child.
        text = once(text, "        BackHandler { vm.setCanvasVisible(true) }\n", "")
    elif name == "ShellDrawer.kt":
        text = once(text, "    onSaveFlow: () -> Unit,\n    load: ShellLoad?,", "    modelCount: Int?,\n    flowCount: Int?,\n    resultCount: Int?,\n    workflows: List<String>,\n    onOpenWorkflow: (String) -> Unit,")
        text = once(text, "    onAbout: () -> Unit,\n", "")
        text = once(text, "        onSaveFlow, load, onSettings, onAbout,", "        modelCount, flowCount, resultCount, onSettings, workflows, onOpenWorkflow,")
    elif name == "HarnessViewModel.kt":
        text = once(text, '    fun refreshWorkflows() { savedWorkflows = store.saved() }', '''    private var workflowSummaryRevision = 0L
    private var resultSummaryRevision = 0L
    private var drawerSummaryJob: kotlinx.coroutines.Job? = null
    var drawerSummariesReady by mutableStateOf(false)
        private set

    // 侧栏首次打开也要读取真实数量。IO 列表仍归原 owner；不能让延迟返回的
    // 快照覆盖下载/保存/删除期间已经刷新过的状态，也不能阻塞抽屉首帧。
    fun refreshDrawerSummaries(): kotlinx.coroutines.Job {
        drawerSummaryJob?.cancel()
        val workflowRevision = workflowSummaryRevision
        val resultRevision = resultSummaryRevision
        val job = viewModelScope.launch {
            val (flows, items) = withContext(Dispatchers.IO) { store.saved() to results.all() }
            if (workflowRevision == workflowSummaryRevision) savedWorkflows = flows
            if (resultRevision == resultSummaryRevision) kept = items
            drawerSummariesReady = true
        }
        drawerSummaryJob = job
        return job
    }

    fun refreshWorkflows() { workflowSummaryRevision++; savedWorkflows = store.saved() }''')
        text = once(text, "    fun refreshResults() {\n", "    fun refreshResults() {\n        resultSummaryRevision++\n")
    elif name == "CanvasScreen.kt":
        text = once(text, "import androidx.compose.material.icons.outlined.Info", "import androidx.compose.material.icons.outlined.*\nimport androidx.compose.foundation.layout.heightIn\nimport com.abrah.nightmare.ui.studio")
        # One public callback, passed only to the TopBar (not the RunBar's Results action).
        anchor = "    onResults: () -> Unit = {},"
        at = text.index(anchor)
        text = text[:at] + text[at:].replace(anchor, anchor + "\n    onDeviceInfo: () -> Unit = {},", 1)
        text = once(text, "        TopBar(\n            onMenu = onMenu,", "        TopBar(\n            onDeviceInfo = onDeviceInfo,\n            onMenu = onMenu,")
        text = once(text, "private fun TopBar(\n", "private fun TopBar(\n    onDeviceInfo: () -> Unit,\n")
        text = once(text, "    var explaining by remember { mutableStateOf(false) }\n", "")
        text = once(text, "IconButton(onClick = { explaining = true })", "IconButton(onClick = onDeviceInfo)")
        text = once(text, "Icons.Outlined.Info, contentDescription = stringResource(R.string.views_info_cd)",
                    'Icons.Outlined.Memory, contentDescription = "设备信息"')
        text = once(text, "modifier = Modifier.size(28.dp)", "modifier = Modifier.size(22.dp)")
        text = once(text, "    if (explaining) ViewsInfoDialog { explaining = false }\n", "")
        start = text.index('/** ⭐ The ⓘ beside the views:')
        end = text.index('/**\n * ⭐⭐ The bottom of a page', start)
        text = text[:start] + text[end:]
        text = once(text, "com.abrah.nightmare.ui.SaveIcon,\n                    contentDescription", "Icons.Outlined.Save,\n                    contentDescription")
        text = once(text, "com.abrah.nightmare.ui.ResultsIcon,\n                    contentDescription", "Icons.Outlined.Collections,\n                    contentDescription")
        for icon, tint in (("Save", "success"), ("Collections", "accentText")):
            start = text.index(f"Icons.Outlined.{icon},\n                    contentDescription")
            end = text.index("\n                )", start)
            part = text[start:end].replace("MaterialTheme.colorScheme.onSurfaceVariant", f"MaterialTheme.studio.{tint}")
            text = text[:start] + part + text[end:]
        # Compact 2-row hierarchy also in landscape: do not hide the device action
        # beside a growing brand/model label in a single overloaded row.
        start = text.index("            if (sideways && mainView.isCanvas) {")
        end = text.index("            IconButton(onClick = onSave)", start)
        text = text[:start] + "            com.abrah.nightmare.ui.BrandMark(Modifier.weight(1f), version = version)\n" + text[end:]
        text = once(text, "if (mainView.isCanvas && !sideways) Row(", "if (mainView.isCanvas) Row(")
        text = once(text, "verticalArrangement = Arrangement.spacedBy(12.dp),\n    ) {\n        Row(Modifier.fillMaxWidth()", "verticalArrangement = Arrangement.spacedBy(2.dp),\n    ) {\n        Row(Modifier.fillMaxWidth()")
        text = once(text, "maxLines = if (sideways) 1 else 3,", "maxLines = 2,")
        text = once(text, "style = MaterialTheme.typography.titleSmall,\n                color = MaterialTheme.colorScheme.onSurface,\n                maxLines = 2,", "style = MaterialTheme.typography.labelLarge,\n                color = MaterialTheme.colorScheme.onSurface,\n                maxLines = 2,")
        # 48dp touch target remains; avoid a 2-line label for the already-labelled model.
        start = text.index("            if (modelLabel.isNotBlank()) Text(")
        end = text.index("            Text(\n                modelLabel,", start)
        text = text[:start] + text[end:]
        text = once(text, '.padding(start = 4.dp),\n        ) {\n            Text(\n                modelLabel,', '.heightIn(min = 48.dp).padding(start = 4.dp),\n            verticalArrangement = Arrangement.Center,\n        ) {\n            Text(\n                modelLabel.ifBlank { "选择模型" },')
    elif name == "DeviceSheet.kt":
        text = once(text, "fun DeviceSheet(caps: DeviceProbe.Caps, onDismiss: () -> Unit)",
                    "fun DeviceSheet(caps: DeviceProbe.Caps, onDismiss: () -> Unit, load: ShellLoad? = null)")
        start = text.index("    AlertDialog(")
        body = text.index("            Column(verticalArrangement", start)
        end = text.index("\n        },\n        confirmButton", body)
        text = text[:start] + f"    {chrome}.Device(caps, load, onDismiss) {{\n" + text[body:end] + "\n    }\n}\n" + text[text.index("\n@Composable\nprivate fun Field", end):]
        # Names and long values both wrap in bounded columns rather than overflowing.
        text = text.replace("Text(name, style = NoteTextStyle", "Text(name, modifier = Modifier.weight(1f), style = NoteTextStyle")
        text = text.replace("Text(value, style = NoteTextStyle", "Text(value, modifier = Modifier.weight(1.4f), style = NoteTextStyle")
    elif name == "LibraryScreen.kt":
        start = text.index("            if (tab != LibraryTab.RESULTS) Row(")
        end = text.index("            // ⚠ The list scrolls only", start)
        text = text[:start] + """            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                when (tab) {
                    LibraryTab.MODELS -> modelsAction?.invoke()
                    LibraryTab.FLOWS -> flowsAction?.invoke()
                    LibraryTab.RESULTS -> Unit
                }
            }
""" + text[end:]
        text = text.replace(".keepScrollInside()", "")
    elif name == "SettingsScreen.kt":
        text = once(text, "        ScreenHeader(stringResource(R.string.settings), onClose = null, onMenu = null)\n", "")
        start = text.index("        SwipeTabs(\n            labels = pages.map")
        end = text.index("        ) { index ->", start) + len("        ) { index ->")
        text = text[:start] + f"        {chrome}.SettingsCategories(\n            labels = pages.map {{ stringResource(it.label) }}, initialPage = initialPage,\n        ) {{ index ->" + text[end:]
        text = once(text, "modifier.fillMaxSize().navigationBarsPadding().padding(16.dp),", "modifier.fillMaxSize(),")
        text = once(text, "Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 16.dp)", "Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 16.dp)")
    if name in {"ModelsScreen.kt", "WorkflowsScreen.kt", "ResultsScreen.kt", "SettingsScreen.kt"}:
        text = text.replace("MaterialTheme.typography.titleLarge", "MaterialTheme.typography.titleMedium")
        text = text.replace("MaterialTheme.typography.titleMedium", "MaterialTheme.typography.titleSmall")
        text = text.replace("Arrangement.spacedBy(16.dp)", "Arrangement.spacedBy(12.dp)")
    return text
