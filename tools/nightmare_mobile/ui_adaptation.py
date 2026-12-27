"""Reviewed Kiyori presentation changes over the immutable upstream snapshot.

Execution algorithms and model formats are untouched. Diagnostics observe existing owners
before their UI buffers are trimmed and persist a separate, redacted diagnostic journal.
Library summaries stay at the existing ViewModel owner and only feed navigation presentation.
Every structural anchor fails closed when the upstream source changes.
"""
from pathlib import Path
import re


def adapt_values(path: Path, text: str) -> str:
    if path.name == "strings.xml":
        # 百分比是说明文字而非 Formatter 参数；俄语 one 还匹配 21、31 等，必须显示实际数量。
        for name in ("wan_stream_hint", "dit_spectrum_hint"):
            text = text.replace(f'<string name="{name}">', f'<string name="{name}" formatted="false">')
        if path.parent.name == "values-ru":
            for before, after in (
                ('<item quantity="one">Поделиться</item>', '<item quantity="one">Поделиться (%1$d)</item>'),
                ('<item quantity="one">Поделиться изображением</item>', '<item quantity="one">Поделиться %1$d изображением</item>'),
                ('<item quantity="one">Поделиться процессом</item>', '<item quantity="one">Поделиться %1$d процессом</item>'),
            ):
                text = once(text, before, after)
        # Remove the actual localized entries, not just their now-unreachable navigation.
        text = re.sub(r'\s*<string name="(?:support_[^"]+|drawer_support)">.*?</string>', "", text, flags=re.S)
        # Paths describe existing user files and must remain truthful; legal model notices
        # retain their original terms. Only current-product prose changes its subject.
        text = re.sub(r'(?<!Download/)(?<!Movies/)Nightmare(?: Mobile)?', "Kiyori", text)
        if path.parent.name == "values" and 'name="view_nodes"' in text:
            for before, after in (
                ('name="view_nodes">Default', 'name="view_nodes">Quick'),
                ('name="view_graph">Advanced', 'name="view_graph">Graph'),
                ('name="agent_title">Chat', 'name="agent_title">AI chat'),
                ("Default shows one step", "Quick shows one step"),
                ("Advanced shows the whole flow", "Graph shows the whole flow"),
                ("Open on Default", "Open on Quick"), ("Open on Advanced", "Open on Graph"),
                ("The view button offers Default and Advanced only", "Show only Quick and Graph"),
            ):
                text = once(text, before, after)
            text = text.replace("Default view top to bottom", "Quick view top to bottom").replace(
                "how the Default view lays out", "how the Quick view lays out")
        if path.parent.name == "values-zh":
            text = once(text, "视图按钮只提供默认和高级", "仅显示快捷生成和工作流")
            text = once(text, '<string name="crash_title">上次运行时发生了错误</string>',
                        '<string name="crash_title">图片生成上次异常退出</string>')
            text = once(text, '<string name="view_nodes">默认</string>', '<string name="view_nodes">快捷生成</string>')
            text = once(text, '<string name="view_graph">高级</string>', '<string name="view_graph">工作流</string>')
            text = once(text, '<string name="agent_title">对话</string>', '<string name="agent_title">AI 对话</string>')
            text = text.replace("默认视图", "快捷生成").replace("高级视图", "工作流视图")
            text = once(text, "快捷生成一次显示一步", "初次使用推荐快捷生成。一次显示一步")
            text = once(text, '<string name="nav_flows">流程</string>',
                        '<string name="nav_flows">工作流</string>')
            text = once(text, '<string name="nav_results">结果</string>',
                        '<string name="nav_results">作品</string>')
            text = once(text, '<string name="flows_import">导入流程</string>',
                        '<string name="flows_import">导入工作流</string>')
    elif path.name == "colors.xml":
        text = text.replace("#0D0914", "#FFFFFF")
    elif path.name == "themes.xml":
        text = once(text, "<resources>", '<resources xmlns:tools="http://schemas.android.com/tools">')
        text = text.replace('parent="android:Theme.Material.NoActionBar"',
                            'parent="android:Theme.Material.Light.NoActionBar"')
        text = once(text,
                    '        <item name="android:navigationBarColor">@color/surface</item>',
                    '        <item name="android:navigationBarColor">@color/surface</item>\n'
                    '        <item name="android:windowSplashScreenBackground" tools:targetApi="s">@color/surface</item>')
    return text


def once(text: str, before: str, after: str) -> str:
    if text.count(before) != 1:
        raise ValueError(f"UI adaptation anchor count {text.count(before)}: {before[:90]}")
    return text.replace(before, after)


def adapt(path: Path, text: str) -> str:
    name = path.name
    if name == "TagDictionary.kt":
        # 将源文件中的不可见 BOM 写成等价转义，保留导入 CSV 时剥离前缀的行为。
        text = text.replace('"\ufeff"', '"\\uFEFF"')
    if name == "ModelInstaller.kt":
        text = once(text, '(URL(from_).openConnection() as HttpURLConnection).apply {',
                    'com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(URL(from_), "DOWNLOADS").apply {')
        text = once(text, '(URL(source).openConnection() as HttpURLConnection).apply {',
                    'com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(URL(source), "DOWNLOADS").apply {')
    if name == "Upscalers.kt":
        text = once(text, '(URL(Prefs.apply(url)).openConnection() as HttpURLConnection).apply {',
                    'com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(URL(Prefs.apply(url)), "DOWNLOADS").apply {')
    if name == "LoraSources.kt":
        text = once(text, '(URL(url).openConnection() as HttpURLConnection).apply {',
                    'com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(URL(url), "APP_SERVICES").apply {')
    if name == "LoraBrowser.kt":
        text = once(text, '(java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {',
                    'com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(java.net.URL(url), "APP_SERVICES").apply {')
    if name == "LlmClient.kt":
        text = once(text, '(URL(baseUrl.trimEnd(\'/\') + path).openConnection() as HttpURLConnection)',
                    'com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(URL(baseUrl.trimEnd(\'/\') + path), "AI_SERVICES")')
    if name == "AgentTools.kt":
        text = once(text, 'val c = URL(url).openConnection() as HttpURLConnection',
                    'val c = com.abrah.nightmare.embedded.NightmareProxyBridge.openConnection(URL(url), "APP_SERVICES")')
    if name == "SafetensorsGguf.kt":
        # Half 数值对象负责解码；显式 Short 表达式体保留编码位模式的静态类型。
        # Lint 32.5 会把局部声明或 return 语句的 Unit/Void 误当成位模式扩宽。
        text = once(text, '"F16" -> Half.toFloat(bb.getShort(k * 2))',
                    '"F16" -> Half.valueOf(bb.getShort(k * 2)).toFloat()')
        text = once(text, '            out.putShort(Half.toHalf(d))',
                    '            out.putShort(f16Bits(d))')
        text = once(text, '    private fun pad(n: Long)',
                    '    /** IEEE-754 binary16 的原始位模式，供小端 GGUF 写入，非数值转 Short。 */\n'
                    '    private fun f16Bits(value: Float): Short = Half.toHalf(value)\n\n'
                    '    private fun pad(n: Long)')
    if name in {"LoraPicker.kt", "MaskWindow.kt"}:
        variable = "ctx" if name == "LoraPicker.kt" else "context"
        text = text.replace(f"val {variable} = androidx.compose.ui.platform.LocalContext.current",
                            f"val {variable} = androidx.compose.ui.platform.LocalContext.current\n"
                            "    val resources = androidx.compose.ui.platform.LocalResources.current")
        text = text.replace(f"{variable}.getString(", "resources.getString(")
    if name == "NodeInspector.kt":
        text = once(text, "val ctxRes = LocalContext.current", "val ctxRes = androidx.compose.ui.platform.LocalResources.current")
        before = "if (node.type in com.abrah.nightmare.IMAGE_SAMPLER_TYPES || node.type in com.abrah.nightmare.VIDEO_MODEL_TYPES) Unit else"
        text = once(text, before, "if (node.type !in com.abrah.nightmare.IMAGE_SAMPLER_TYPES && node.type !in com.abrah.nightmare.VIDEO_MODEL_TYPES) {")
        start = text.index("            if (node.type !in com.abrah.nightmare.IMAGE_SAMPLER_TYPES &&")
        end = text.index("\n        }", start)
        body_start = text.index("\n", start) + 1
        text = (text[:body_start] + "\n".join("    " + line if line else line
                for line in text[body_start:end].split("\n")) + "\n            }" + text[end:])
    if name == "MainActivity.kt":
        text = once(text, '    var saveRequest by remember { androidx.compose.runtime.mutableIntStateOf(0) }',
                    '    var saveRequest by remember { androidx.compose.runtime.mutableIntStateOf(0) }\n'
                    '    LaunchedEffect(drawerOpen) { if (drawerOpen) vm.refreshDrawerSummaries() }')
        # A new singleTop intent must refresh presentation without rebuilding the runtime.
        text = once(text,
                    "    private var pending by mutableStateOf<String?>(null)\n"
                    "    private var pendingNonce by mutableIntStateOf(0)",
                    "    private val pendingOps: com.abrah.nightmare.embedded.PendingOpViewModel by lazy(LazyThreadSafetyMode.NONE) {\n"
                    "        androidx.lifecycle.ViewModelProvider(this)[com.abrah.nightmare.embedded.PendingOpViewModel::class.java]\n"
                    "    }\n"
                    "    private var hostIntent by mutableStateOf<Intent?>(null)")
        text = once(text, "        super.onCreate(savedInstanceState)",
                    "        super.onCreate(savedInstanceState)\n        hostIntent = intent")
        text = once(text, "        setIntent(intent)\n", "        setIntent(intent)\n        hostIntent = intent\n")
        start = text.index("        // ⭐ First: a Java crash")
        end = text.index("        setContent {", start)
        initialization = text[start:end]
        initialization = once(initialization, "        enableEdgeToEdge()\n", "")
        initialization = once(initialization, "        if (savedInstanceState == null) takeOp(intent)\n", "")
        initialization = once(initialization, "        val appCtx = applicationContext", "        val appCtx = app.applicationContext")
        initialization = re.sub(r"\bthis\b", "app", initialization)
        initialization += "        com.abrah.nightmare.embedded.NightmareLocales.preload(app)\n"
        text = text[:start] + "        enableEdgeToEdge()\n        if (savedInstanceState == null) takeOp(intent)\n" + text[end:]
        text = once(text, "        setContent {\n", """        val app = application
        val chrome = com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome()
        setContent {
            // 观察新 Intent，让返回宿主改外观后的再次进入及时应用最新快照。
            chrome.Theme(intent = hostIntent) {
                com.abrah.nightmare.embedded.ImageGenerationStartup(
                    initialize = {
                        val prev = com.abrah.nightmare.embedded.GenerationPreparation.currentEpoch()
                        com.abrah.nightmare.embedded.GenerationPreparation.retryFailed(prev)
                        com.abrah.nightmare.embedded.GenerationPreparation.await(app, ::prepareImageGeneration)
                    },
                ) {
"""
        )
        marker = "    /**\n     * ⚠ Required, not belt-and-braces."
        text = once(text, "            }\n        }\n    }\n\n" + marker,
                    "            }\n                }\n            }\n        }\n    }\n\n" + marker)
        text = once(text, "@Composable\nfun HarnessScreen(", """// 先让宿主首帧可见，再按原顺序在 IO 线程准备目录和偏好；顶层函数不持有 MainActivity 引用。
// NODE_TYPES / ViewModel 必须等待全部初始化完成，不能让异步刷新污染新工作流默认值。
private suspend fun prepareImageGeneration(app: android.app.Application) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
""" + initialization + "}\n\n@Composable\nfun HarnessScreen(")
        text = once(text,
                    '        pending = op + (intent.getStringExtra(OpService.EXTRA_ARG)?.let { "\x00$it" } ?: "")\n'
                    '        pendingNonce++',
                    '        pendingOps.enqueue(op + (intent.getStringExtra(OpService.EXTRA_ARG)?.let { "\\u0000$it" } ?: ""))')
        text = once(text,
                    "HarnessScreen(op = pending, nonce = pendingNonce, vm = vm)",
                    "HarnessScreen(op = pendingOps.pending, nonce = pendingOps.nonce, vm = vm, consumeOp = pendingOps::takeIfCurrent)")
        text = once(text,
                    "fun HarnessScreen(\n    op: String? = null,\n    nonce: Int = 0,\n    vm: HarnessViewModel = viewModel(),\n)",
                    "fun HarnessScreen(\n    op: String? = null,\n    nonce: Int = 0,\n    vm: HarnessViewModel = viewModel(),\n    consumeOp: (Int) -> String? = { op },\n)")
        text = once(text,
                    "    LaunchedEffect(nonce) { if (nonce > 0 && op != null) vm.runOp(op) }",
                    "    LaunchedEffect(nonce) { if (nonce > 0) consumeOp(nonce)?.let(vm::runOp) }")
        dark_start = text.index("            val dark = when (vm.theme)")
        dark_end = text.index("            // ⚠⚠ The bar ICONS", dark_start)
        text = text[:dark_start] + "            val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f\n" + text[dark_end:]
        text = once(text, "import android.content.Intent", "import androidx.compose.ui.graphics.luminance\nimport android.content.Intent")
        text = once(text, '        "Nightmare",\n', '        stringResource(R.string.kiyori_gen_title),\n')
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
        text = text[:start] + """    Text(androidx.compose.ui.res.stringResource(R.string.kiyori_gen_title), modifier = modifier, style = MaterialTheme.typography.titleMedium,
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
        # 彻底移除图片生成内与「设置 - 界面定制」冲突的局部主题卡片，全局外观完全由宿主接管。
        text = text[:start] + text[end:]
        text = text.replace("HorizontalDivider(color = MaterialTheme.colorScheme.outline)",
                            "HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))")
        text = once(text, 'detail = "Android/data/com.abrah.nightmare/files",',
                    'detail = ctx.getExternalFilesDir(null)?.absolutePath ?: ctx.filesDir.absolutePath,')
    elif name == "NodePalette.kt":
        anchor = "    ModalBottomSheet(\n        onDismissRequest = onDismiss,\n        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),\n    ) {"
        text = once(text, anchor, """    val hostChrome = com.abrah.nightmare.embedded.ImageGenerationDesign.chrome
    if (hostChrome != null) {
        hostChrome.Sheet(onDismiss = onDismiss, overlay = {}, onMenu = null) {
            val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
            NodePaletteContent(types, onPick, height = (screen * 0.72f).dp)
        }
        return
    }
""" + anchor)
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
    return adapt_reliability(path, adapt_workspace_navigation(path, adapt_diagnostics(path, adapt_refinements(path, adapt_navigation(path, text)))))


def adapt_reliability(path: Path, text: str) -> str:
    """修复内置进程与设置的宿主边界；固定来源不回写。"""
    name = path.name
    if name == "HarnessViewModel.kt":
        # 退出诊断已前移至 IO 启动准备单飞票据，ViewModel 构造只从内存读取，不再阻塞主线程。
        text = once(text,
                    '        crashReport = runCatching { CrashReport.pending(app) }.getOrNull()',
                    '        crashReport = com.abrah.nightmare.embedded.GenerationPreparation.peek()')
    elif name == "CrashReport.kt":
        text = once(text, 'am.getHistoricalProcessExitReasons(context.packageName, 0, 8)',
                    'am.getHistoricalProcessExitReasons(context.packageName, 0, 0)')
        text = once(text, 'it.timestamp > lastShown && worthReporting(it, doing)',
                    '''// 同 UID 的退出历史包含主进程、阅读器等；不能把它们当成图片生成崩溃。
            it.processName == "${context.packageName}:nightmare" &&
                it.timestamp > lastShown && worthReporting(it, doing)''')
        text = once(text, 'headlineFor(exit)', 'com.abrah.nightmare.embedded.imageGenerationExitHeadline(context, exit)')
        # 原英文标题函数不再有消费者，避免维护两份退出原因文案。
        start = text.index('    /** ⚠ Android\'s own words where it has them;')
        text = text[:start] + '}\n'
    elif name == "SettingsScreen.kt":
        text = once(text, 'labels = pages.map { stringResource(it.label) }, initialPage = initialPage,',
                    'labels = pages.map { stringResource(it.label) }, initialPage = initialPage, keys = pages.map { it.name },')
        text = once(text, 'modifier.fillMaxSize(),', 'modifier.fillMaxSize().imePadding(),')
        text = once(text, 'import androidx.compose.foundation.layout.size',
                    'import androidx.compose.foundation.layout.size\nimport androidx.compose.foundation.layout.imePadding')
        anchor = '                // ⭐ The views (2026-10-08):'
        text = once(text, anchor, '                AppLanguageCard()\n' + anchor)
        text = once(text, '    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return\n', '')
        text = once(text,
                    "    val current = remember { manager.applicationLocales.toLanguageTags().substringBefore('-') }",
                    """    val langScope = androidx.compose.runtime.rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val confirmedTags = com.abrah.nightmare.embedded.NightmareLocales.rememberConfirmedTags()
    val current = remember(confirmedTags, manager) { manager.applicationLocales.toLanguageTags().substringBefore('-') }
    var languageSaveError by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(context, lifecycleOwner) {
        val dispose = com.abrah.nightmare.embedded.NightmareLocales.observeOwner(context, lifecycleOwner)
        onDispose { dispose() }
    }""")
        text = once(text,
                    """            val pick = {
                manager.applicationLocales =
                    if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
            }""",
                    """            val pick: () -> Unit = {
                val target = if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
                languageSaveError = false
                langScope.launch {
                    if (manager.save(target).isFailure) {
                        languageSaveError = true
                    }
                }
            }""")
        text = once(text,
                    """                Text(name ?: stringResource(R.string.language_system), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}""",
                    """                Text(name ?: stringResource(R.string.language_system), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (languageSaveError) {
            Text(
                stringResource(R.string.kiyori_gen_language_save_failed),
                style = NoteTextStyle,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}""")
        text = once(text, '            Row(Modifier.fillMaxWidth().clickable(onClick = pick), verticalAlignment = Alignment.CenterVertically) {',
                    '''            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected = current == tag, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = pick),
                verticalAlignment = Alignment.CenterVertically) {''')
        text = once(text, 'RadioButton(selected = current == tag, onClick = pick)', 'RadioButton(selected = current == tag, onClick = null)')
        text = once(text, 'import androidx.compose.foundation.layout.imePadding',
                    'import androidx.compose.foundation.layout.imePadding\nimport androidx.compose.foundation.layout.heightIn\n'
                    'import androidx.compose.foundation.layout.widthIn\nimport androidx.compose.foundation.layout.wrapContentWidth\n'
                    'import androidx.compose.foundation.selection.selectableGroup')
        text = once(text, '        SectionHeading(stringResource(R.string.language_title))',
                    '        SectionHeading(stringResource(R.string.language_title), stringResource(R.string.kiyori_language_scope))')
        text = once(text, '    StudioCard {\n        SectionHeading(stringResource(R.string.language_title)',
                    '    StudioCard(modifier = Modifier.selectableGroup()) {\n        SectionHeading(stringResource(R.string.language_title)')
        text = once(text, '                    Row(Modifier.fillMaxWidth()) {\n                        for (v in',
                    '                    Column(Modifier.fillMaxWidth().selectableGroup()) {\n                        for (v in')
        text = once(text, 'Modifier.weight(1f).clickable { onDefaultView(v) },',
                    'Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = defaultView == v, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = { onDefaultView(v) }),')
        text = once(text, 'RadioButton(selected = defaultView == v, onClick = { onDefaultView(v) })',
                    'RadioButton(selected = defaultView == v, onClick = null)')
        text = once(text, 'Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)',
                    'Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 840.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)')
        text = once(text, '''            Column(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.models_folder)''', '''            StudioCard {
                Text(stringResource(R.string.models_folder)''')
        text = once(text, '''                Column(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(R.string.lb_civitai_title)''', '''                StudioCard(modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.lb_civitai_title)''')
        text = once(text, '    var revealed by remember { mutableStateOf(false) }',
                    '    var revealed by remember(api.token) { mutableStateOf(false) }')
        # 显式保存代替失焦提交，避免切换单选项时旧字段回调覆盖新选择。
        start = text.index('            // ⭐⭐⭐ **Where models are downloaded from.**')
        end = text.index('            // ⭐⭐ **CivitAI**', start)
        text = text[:start] + '''            com.abrah.nightmare.embedded.ModelDownloadSourceSettings(downloadBase, onDownloadBase)
''' + text[end:]
        # 每个设置分类拥有自己的可保存滚动状态，由宿主 SaveableStateHolder 保持。
        text = once(text, '        Column(\n            Modifier.fillMaxSize().wrapContentWidth',
                    '        androidx.compose.runtime.key(pages[index]) {\n        Column(\n            Modifier.fillMaxSize().wrapContentWidth')
        text = once(text, '    // ⚠⚠ Only a REAL delete gets', '    }\n    // ⚠⚠ Only a REAL delete gets')
        # IO 扫描异常必须可见并复位 busy；取消继续交给组合生命周期。
        text = once(text, '    var scanning by remember { mutableStateOf(false) }',
                    '    var scanning by remember { mutableStateOf(false) }\n    var scanError by remember { mutableStateOf<String?>(null) }\n'
                    '    val scanFailureText = stringResource(R.string.kiyori_scan_failed)')
        text = once(text, '                        scanning = true\n                        scope.launch {',
                    '                        scanning = true\n                        scanned = null\n                        scanError = null\n                        scope.launch {\n                            try {')
        text = once(text, '                            scanning = false\n                            scanned = bytes',
                    '''                            scanned = bytes
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (error: Exception) {
                                android.util.Log.e("ImageGenerationSettings", "Temporary file scan failed", error)
                                scanError = scanFailureText
                            } finally { scanning = false }''')
        text = once(text, ') { Text(stringResource(R.string.clean_temp_action)) }',
                    ''') { Text(stringResource(if (scanning) R.string.kiyori_scanning else R.string.clean_temp_action)) }
                scanError?.let { Text(it, style = NoteTextStyle, color = MaterialTheme.colorScheme.error) }''')
    elif name == "ModelsScreen.kt":
        # 专用工具入口必须覆盖实际绘制的全部工具，不能只依赖前三类。
        text = once(text, 'if (segmenter != null || parser != null || describe.isNotEmpty()) add(ModelKind.TOOLS)',
                    'if (listOfNotNull(segmenter, parser, pose, interp, wholeBody, detailer, depth).isNotEmpty() || controlnets.isNotEmpty() || describe.isNotEmpty()) add(ModelKind.TOOLS)')
        text = once(text, 'val listState = remember(kind, fp)', 'val listState = remember(kind, fp, query, sub)')
        # Anima 分为两个运行时分组；空分组不占标题，无匹配仍给出明确反馈。
        text = once(text, '                    if (heading != null) {',
                    '                    if (sec.isEmpty && groups.size > 1) continue\n                    if (heading != null) {')
        text = once(text, '                    if (searchAll) {', '''                    if (groups.size > 1 && groups.all { (_, group) ->
                        sectionsOf(group, ModelKind.ALL, query, fp, sub).isEmpty
                    }) item { com.abrah.nightmare.embedded.ModelSearchEmpty() }
                    if (searchAll) {''')
    return text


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
        # 导入 launcher 保持原 Activity owner；动作直接进入顶栏，不跨组合写入第二份动作状态。
        text = once(text, """        com.abrah.nightmare.ui.PullDownSheet(onDismiss = vm::closeLibrary, onMenu = { drawerOpen = true }, overlay = sidebar) {""",
                    """        val flowPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri -> if (uri != null) vm.importWorkflow(uri) }
        """ + chrome + """.Page(
            title = stringResource(vm.libraryTab.labelRes), onDismiss = vm::closeLibrary,
            overlay = sidebar, fixedHeader = true,
            headerAction = {
                when (vm.libraryTab) {
                    com.abrah.nightmare.ui.LibraryTab.MODELS -> com.abrah.nightmare.ui.ImportButton(enabled = !vm.working) { vm.importOpen = true }
                    com.abrah.nightmare.ui.LibraryTab.FLOWS -> com.abrah.nightmare.ui.ImportButton(enabled = !vm.working,
                        description = stringResource(R.string.flows_import)) {
                        flowPicker.launch(arrayOf("application/json", "application/octet-stream"))
                    }
                    com.abrah.nightmare.ui.LibraryTab.RESULTS -> Unit
                }
            },
        ) {""")
        text = once(text, """            val flowPicker = rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri -> if (uri != null) vm.importWorkflow(uri) }
""", "")
        start = text.index("                modelsAction = {")
        end = text.index("                models = {", start)
        text = text[:start] + text[end:]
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
        # core.image 的类型事实已证明节点存在，Kotlin 2.4 会追踪该布尔关系。
        text = once(text, "onClear = if (viewedIsPhoto && viewedNode != null)", "onClear = if (viewedIsPhoto)")
        # 共用留白/裁切 owner；作品手势放在独立父布局，不能与图片变换共用坐标 coordinator。
        anchor = "    bottom: androidx.compose.ui.unit.Dp = VIEWER_CHROME,\n): Modifier = this\n    .padding("
        text = once(text, anchor, '''    bottom: androidx.compose.ui.unit.Dp = VIEWER_CHROME,
): Modifier = this.viewerViewport(chromeless, top, bottom)
    .graphicsLayer {
        scaleX = scale
        scaleY = scale
        translationX = offset.x
        translationY = offset.y
    }

internal fun Modifier.viewerViewport(
    chromeless: Boolean = false,
    top: androidx.compose.ui.unit.Dp = VIEWER_CHROME,
    bottom: androidx.compose.ui.unit.Dp = VIEWER_CHROME,
): Modifier = this
    .padding(''')
        text = once(text, "    .clipToBounds()\n    .graphicsLayer {\n        scaleX = scale\n        scaleY = scale\n        translationX = offset.x\n        translationY = offset.y\n    }", "    .clipToBounds()")
        # One public callback, passed only to the TopBar (not the RunBar's Results action).
        anchor = "    onResults: () -> Unit = {},"
        at = text.index(anchor)
        text = text[:at] + text[at:].replace(anchor, anchor + "\n    onDeviceInfo: () -> Unit = {},", 1)
        text = once(text, "        TopBar(\n            onMenu = onMenu,", "        TopBar(\n            onDeviceInfo = onDeviceInfo,\n            onMenu = onMenu,")
        text = once(text, "private fun TopBar(\n", "private fun TopBar(\n    onDeviceInfo: () -> Unit,\n")
        text = once(text, "    var explaining by remember { mutableStateOf(false) }\n", "")
        text = once(text, "IconButton(onClick = { explaining = true })", "IconButton(onClick = onDeviceInfo)")
        text = once(text, "Icons.Outlined.Info, contentDescription = stringResource(R.string.views_info_cd)",
                    'Icons.Outlined.Memory, contentDescription = stringResource(R.string.kiyori_gen_device_info)')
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
        text = once(text, '.padding(start = 4.dp),\n        ) {\n            Text(\n                modelLabel,', '.heightIn(min = 48.dp).padding(start = 4.dp),\n            verticalArrangement = Arrangement.Center,\n        ) {\n            Text(\n                modelLabel.ifBlank { stringResource(R.string.kiyori_gen_select_model) },')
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
        text = once(text, "import androidx.compose.foundation.layout.fillMaxWidth\n",
                    "import androidx.compose.foundation.layout.fillMaxWidth\nimport androidx.compose.foundation.layout.height\n")
        text = once(text, 'private fun Spacer() = Text("", style = NoteTextStyle)',
                    'private fun Spacer() = androidx.compose.foundation.layout.Spacer(Modifier.height(androidx.compose.ui.unit.Dp(8f)))')
    elif name == "LibraryScreen.kt":
        start = text.index("    /** ⭐ Drawn at the Models title's end:")
        end = text.index(") {", start)
        text = text[:start] + text[end:]
        start = text.index("    if (!showTabs) {")
        end = text.index("    // ⭐⭐⭐ **BOTH insets", start)
        text = text[:start] + """    if (!showTabs) {
        // 顶栏动作与系统安全区归宿主页；正文只负责紧凑列表，不能再叠加空白动作行。
        Column(modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp)) {
            when (tab) {
                LibraryTab.MODELS -> models()
                LibraryTab.FLOWS -> flows()
                LibraryTab.RESULTS -> results()
            }
        }
        return
    }
""" + text[end:]
        text = text.replace(".keepScrollInside()", "")
        text = once(text, ".padding(horizontal = 18.dp, vertical = 8.dp)",
                    ".padding(horizontal = 12.dp, vertical = 6.dp)")
    elif name == "ImportDialog.kt":
        text = once(text, "fun ImportButton(enabled: Boolean, onClick: () -> Unit)",
                    "fun ImportButton(enabled: Boolean, description: String = stringResource(R.string.import_add_cd), onClick: () -> Unit)")
        text = once(text, "IconButton(onClick = onClick, enabled = enabled)",
                    "IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp))")
        text = once(text, "Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.import_add_cd), tint = MaterialTheme.colorScheme.primary)",
                    "Icon(Icons.Filled.Add, contentDescription = description, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))")
    elif name == "ModelBrowser.kt":
        text = once(text, "Modifier.padding(horizontal = 18.dp, vertical = 9.dp)",
                    "Modifier.padding(horizontal = 12.dp, vertical = 6.dp)")
        text = once(text, "        modifier = modifier.fillMaxWidth(),\n        singleLine = true,",
                    "        modifier = modifier.fillMaxWidth(),\n        textStyle = MaterialTheme.typography.bodyMedium,\n        singleLine = true,")
        text = text.replace("Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)",
                            "Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)")
        text = once(text, ".padding(top = 14.dp, bottom = 4.dp)", ".padding(top = 8.dp, bottom = 4.dp)")
        text = once(text, ".heightIn(min = 64.dp)", ".heightIn(min = 48.dp)")
        text = once(text, "Box(Modifier.size(56.dp)", "Box(Modifier.size(48.dp)")
        text = once(text, "Modifier.padding(start = 16.dp, end = 8.dp, top = 9.dp, bottom = 9.dp)",
                    "Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)")
        text = text.replace("style = MaterialTheme.typography.titleMedium", "style = MaterialTheme.typography.titleSmall")
    elif name == "WorkflowsScreen.kt":
        text = once(text, "modifier = Modifier.padding(top = 8.dp),", "modifier = Modifier,")
        text = once(text, "Modifier.fillMaxWidth().padding(top = 10.dp)", "Modifier.fillMaxWidth().padding(top = 4.dp)")
        text = once(text, "Column(Modifier.padding(PANEL_PAD), verticalArrangement = Arrangement.spacedBy(8.dp))",
                    "Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp))")
        text = once(text, "Modifier.fillMaxWidth().padding(12.dp),", "Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),")
        text = once(text, "Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)",
                    "Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)")
        text = once(text, "Modifier.size(48.dp).clip", "Modifier.size(36.dp).clip")
        text = once(text, "modifier = Modifier.size(24.dp)", "modifier = Modifier.size(20.dp)")
        text = once(text, "border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),", "border = null,")
        # 卡片本身已是完整打开目标，去掉重复 Open 按钮为名称与设备要求留出宽度。
        start = text.index("            if (ok) {\n                com.abrah.nightmare.ui.StudioButton")
        end = text.index("\n        }\n    }\n}", start)
        text = text[:start] + text[end:]
    elif name == "ModelsScreen.kt":
        text = once(text, "Box(Modifier.padding(top = 8.dp)) { PillRow", "Box(Modifier) { PillRow")
        text = text.replace("Modifier.fillMaxWidth().padding(top = 10.dp)", "Modifier.fillMaxWidth().padding(top = 4.dp)")
        text = text.replace("Modifier.fillMaxWidth().padding(top = 8.dp),\n            state = listState,",
                            "Modifier.fillMaxWidth().padding(top = 4.dp),\n            state = listState,")
    elif name == "ResultsScreen.kt":
        text = once(text, "    val clip = androidx.compose.ui.platform.LocalClipboardManager.current",
                    "    val clip = androidx.compose.ui.platform.LocalClipboard.current\n    val copyScope = androidx.compose.runtime.rememberCoroutineScope()")
        text = once(text, "clip.setText(androidx.compose.ui.text.AnnotatedString(all))", '''copyScope.launch {
                    clip.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("Kiyori", all)))
                }''')
        text = once(text, "import com.abrah.nightmare.canvas.viewerPicture", "import com.abrah.nightmare.canvas.viewerPicture\nimport com.abrah.nightmare.canvas.viewerViewport\nimport androidx.compose.ui.graphics.graphicsLayer")
        text = once(text, "padding(top = if (sideways) 0.dp else 8.dp)", "padding(top = 0.dp)")
        text = once(text, "Modifier.padding(horizontal = 18.dp, vertical = 8.dp)",
                    "Modifier.padding(horizontal = 12.dp, vertical = 6.dp)")
        text = once(text, "columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(RESULT_THUMB_MIN)",
                    "columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4)")
        text = once(text, "horizontalArrangement = Arrangement.spacedBy(8.dp),\n            verticalArrangement = Arrangement.spacedBy(8.dp),\n            modifier = gridModifier,",
                    "horizontalArrangement = Arrangement.spacedBy(2.dp),\n            verticalArrangement = Arrangement.spacedBy(2.dp),\n            modifier = gridModifier,")
        text = once(text, "private val RESULT_GRID_GAP = 8.dp", "private val RESULT_GRID_GAP = 2.dp")
        text = once(text, "val cols = ((width + RESULT_GRID_GAP) / (RESULT_THUMB_MIN + RESULT_GRID_GAP)).toInt().coerceAtLeast(1)", "val cols = 4")
        start = text.index("                Image(", text.index("(imageFor(item.id) ?: thumbnailFor(item.id))?.let"))
        end = text.index("            } ?: run", start)
        text = text[:start] + '''                // 父布局保持屏幕坐标，子图片单独缩放；同一 Modifier 链仍可能共享变换坐标。
                Box(
                    Modifier
                        .fillMaxSize()
                        .viewerViewport(top = roomTop, bottom = roomBottom)
                        .onSizeChanged { box = it }
                        .viewerZoom(
                            key = page,
                            scale = scaleState,
                            offset = offsetState,
                            bounds = { box },
                            onDismiss = onDismiss,
                            onEdgeTap = edgeTap,
                        ),
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = item.batchLabel.ifBlank { stringResource(R.string.nightmare_cd_kept_picture) },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                    )
                }
''' + text[end:]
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
    # 将所有业务 AlertDialog 统一路由至 Kiyori 28dp M3 对话框（单测无宿主时自动回退）。
    if name in {
        "ConfirmDelete.kt", "SettingsScreen.kt", "WorkflowsScreen.kt", "ModelsScreen.kt",
        "ResultsScreen.kt", "ImportDialog.kt", "BatchSheet.kt", "ErrorNotice.kt",
        "CrashNotice.kt", "DiagnoseDialog.kt", "InfoTransfer.kt", "SendToDialog.kt",
        "UltraFixDialog.kt", "DrivingVideo.kt", "DrawWindow.kt", "CanvasScreen.kt",
        "LoraPicker.kt", "NodeInspector.kt", "RunLog.kt", "RunFrame.kt",
    }:
        text = re.sub(r"\b(?:androidx\.compose\.material3\.)?AlertDialog\(",
                      "com.abrah.nightmare.embedded.NightmareAlertDialog(", text)
    return text


def adapt_workspace_navigation(path: Path, text: str) -> str:
    """One shared toolbar and drawer, with logs below the existing toolbar rather than another window."""
    name = path.name
    embedded = "com.abrah.nightmare.embedded"
    if name == "MainActivity.kt":
        text = once(text, f"    if (logsVisible) {embedded}.GenerationLogScreen(vm.generationLogs) {{ logsVisible = false }}\n\n", "")
        text = once(text, "            onOpenLogs = { logsVisible = true },", f"""            onOpenLogs = {{ logsVisible = !logsVisible }},
            logContent = if (logsVisible) {{ {{ {embedded}.GenerationLogScreen(vm.generationLogs) }} }} else null,
            onCloseLogs = {{ logsVisible = false }},""")
        text = once(text, "            onDismissWorkflowError = vm::dismissWorkflowError,\n            validateWorkflowName = vm::workflowNameError,", f"""            onDismissWorkflowError = vm::dismissWorkflowError,
            validateWorkflowName = vm::workflowNameError,
            onHome = {{ logsVisible = false; {embedded}.openImageGenerationHome(vm) }},
            currentView = vm.mainView.takeIf {{ vm.showCanvas }},""")
        for target in ("Models", "Workflows", "Results"):
            before = f"vm.setCanvasVisible(true); openLater {{ vm.set{target}Visible(true) }}"
            text = once(text, before, f"logsVisible = false; {before}")
        text = once(text, "onOpenWorkflow = { name -> vm.closeLibrary();", "onOpenWorkflow = { name -> logsVisible = false; vm.closeLibrary();")
        text = once(text, "onSettings = { vm.closeLibrary();", "onSettings = { logsVisible = false; vm.closeLibrary();")
        text = once(text, "            onView = vm::openDestination,", "            onView = { logsVisible = false; vm.openDestination(it) },")
        text = once(text, "overlay = sidebar, fixedHeader = true,", "overlay = sidebar, fixedHeader = true, onMenu = { drawerOpen = true },")
    elif name == "ShellDrawer.kt":
        text = once(text, "    validateWorkflowName: (String) -> String?,", "    validateWorkflowName: (String) -> String?,\n    onHome: () -> Unit, currentView: com.abrah.nightmare.MainView?,")
        text = once(text, "onDismissWorkflowError, validateWorkflowName,\n    )", "onDismissWorkflowError, validateWorkflowName, onHome, currentView,\n    )")
    elif name == "CanvasScreen.kt":
        text = once(text, "    onOpenLogs: () -> Unit = {},", """    onOpenLogs: () -> Unit = {},
    logContent: (@Composable () -> Unit)? = null,
    onCloseLogs: () -> Unit = {},""")
        text = once(text, "    onOpenLogs: () -> Unit,", "    onOpenLogs: () -> Unit,\n    logSelected: Boolean,")
        text = once(text, "            onOpenLogs = onOpenLogs,", "            onOpenLogs = onOpenLogs,\n            logSelected = logContent != null,")
        start = text.index("        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {", text.index("private fun TopBar("))
        end = text.index("        // ⭐ Only on the three views:", start)
        text = text[:start] + f"""        {embedded}.ImageGenerationDesign.requireChrome().TopBar(stringResource(R.string.kiyori_gen_title), onMenu) {{
            IconButton(onClick = onSave) {{
                Icon(Icons.Outlined.Save, stringResource(R.string.canvas_cd_save_flow),
                    tint = MaterialTheme.studio.success, modifier = Modifier.size(22.dp))
            }}
            {embedded}.GenerationLogButton(onOpenLogs, logSelected)
        }}
""" + text[end:]
        text = once(text, '.padding(start = 4.dp, end = 8.dp, top = if (sideways) 0.dp else 4.dp, bottom = if (sideways) 0.dp else 8.dp)', '.padding(bottom = if (logSelected) 0.dp else 4.dp)')
        text = once(text, '        ViewSwitch(picked, go, hideChat)\n', '')
        text = once(text, 'if (mainView.isCanvas) Row(', '''if (mainView.isCanvas && !logSelected) ViewSwitch(picked, go, hideChat)
        if (mainView.isCanvas && !logSelected) Row(''')
        text = once(
            text,
            '''            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = viewsAndModel,
        )
    }''',
            '''            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = viewsAndModel,
        )
        if (mainView.isCanvas && !logSelected) {
            androidx.compose.material3.HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }''',
        )
        text = once(text, "        if (mainView.isCanvas) RunBar(", """        if (graphShown && logContent == null) {
            com.abrah.nightmare.embedded.CanvasViewMenu(
                state, types, Modifier.align(Alignment.BottomEnd).padding(bottom = bottomPad + 6.dp, end = 12.dp),
                onFrame = { id -> onEdit { s ->
                    s.framedIn(types, canvasSize.width.toFloat(), canvasSize.height.toFloat(), chrome.density,
                        topBarPx.toFloat(), runBarPx.toFloat(), focus = id)
                } },
                onZoomLock = { onEdit { s -> s.toggleZoomLock() } },
                onPanLock = { onEdit { s -> s.togglePanLock() } },
            )
        }
        if (mainView.isCanvas) RunBar(""")
        for action, toggle in (("Zoom", "toggleZoomLock"), ("Pan", "togglePanLock")):
            text = once(text, f"            onToggle{action}Lock = {{ onEdit {{ s -> s.{toggle}() }} }},\n", "")
            text = once(text, f"    onToggle{action}Lock: () -> Unit,\n", "")
        start = text.index("            // ⭐ Folded, the run's time takes")
        end = text.index("            // ⭐ The chevron, at the row's end", start)
        text = text[:start] + """                if (folded && !runLog.idle) {
                    Text(formatMs(rememberRunElapsed(runLog)), style = MeasureTextStyle,
                        fontSize = MaterialTheme.typography.labelSmall.fontSize)
                }
            }
""" + text[end:]
        start = text.index("/** Which lock a padlock glyph stands for.")
        end = text.index("/**\n * What the run bar becomes", start)
        text = text[:start] + text[end:]
        # Preserve the canvas identity and execution owner. Surface blocks sibling hit testing.
        # Consuming Final-pass events here would cancel the children's clicks and scrolling.
        end = text.index('\n}\n\n/**\n * ⭐⭐⭐ The shell')
        text = text[:end] + f"""
    if (logContent != null) {{
        androidx.activity.compose.BackHandler(onBack = onCloseLogs)
        androidx.compose.material3.Surface(Modifier.fillMaxSize().padding(top = topPad)
            .navigationBarsPadding().imePadding(), color = MaterialTheme.colorScheme.background) {{ logContent() }}
    }}
""" + text[end:]
        text = once(text, 'import androidx.compose.foundation.layout.heightIn', 'import androidx.compose.foundation.layout.heightIn\nimport androidx.compose.foundation.layout.imePadding')
        text = once(text, 'val animate = (playing.isNotEmpty() || DrivingLoops.frames.isNotEmpty()) && ANIMATED',
                    'val animate = logContent == null && (playing.isNotEmpty() || DrivingLoops.frames.isNotEmpty()) && ANIMATED')
    return text


def adapt_refinements(path: Path, text: str) -> str:
    """Quick controls, pinned filters and saved-flow management over the same owners."""
    name = path.name
    if name == "CanvasState.kt":
        text = once(text, "topPx: Float = 0f, bottomPx: Float = 0f,", "topPx: Float = 0f, bottomPx: Float = 0f, focus: String? = null,")
        text = once(text, "val b = boxes(types)", "val b = boxes(types).filter { focus == null || it.id == focus }")
        text = once(text, "framePending = true,", "framePending = view == null,")
    elif name == "CanvasModel.kt":
        text = once(text, "if (n.primary == node.id) n.primary else n.primary.localizedTitle(context),", """when {
            node.id == "prompt" && node.type.endsWith(".clip_encode") -> context.getString(com.abrah.nightmare.R.string.palette_node_prompt)
            node.id == "output" && node.type.nodeLabel == "output" -> context.getString(com.abrah.nightmare.R.string.palette_node_output)
            n.primary == node.id -> n.primary
            else -> n.primary.localizedTitle(context)
        },""")
    chrome = "com.abrah.nightmare.embedded.ImageGenerationDesign.requireChrome()"
    if name == "MainActivity.kt":
        text = once(text, "            modelLabel = vm.modelLabel,", """            modelLabel = vm.modelLabel,
            modelPicker = { com.abrah.nightmare.embedded.InstalledModelPicker(
                vm.modelLabel, vm.quickModelRows, vm.working, vm::switchInstalledModel) },""")
        text = once(text, "            onOpenWorkflow = { name -> vm.closeLibrary(); vm.setCanvasVisible(true); vm.openSaved(name) },", """            onOpenWorkflow = { name -> vm.closeLibrary(); vm.setCanvasVisible(true); vm.openSaved(name) },
            onRenameWorkflow = { from, to -> vm.renameWorkflow(from, to); vm.workflowError == null },
            onDeleteWorkflow = { name -> vm.deleteSaved(name); vm.workflowError == null },
            onMoveWorkflow = vm::moveSavedWorkflow,
            workflowError = vm.workflowError,
            onDismissWorkflowError = vm::dismissWorkflowError,
            validateWorkflowName = vm::workflowNameError,""")
        text = once(text, """                if (vm.viewingSet.isNotEmpty()) androidx.compose.ui.window.Dialog(
                    onDismissRequest = { vm.closeResult() },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                ) {""", "                if (vm.viewingSet.isNotEmpty()) " + chrome + ".Preview(onDismiss = vm::closeResult) {")
        text = once(text, """                    val viewerHeight = com.abrah.nightmare.canvas.rememberDialogHeight()
                    Box(Modifier.fillMaxWidth().height(viewerHeight)) { com.abrah.nightmare.ui.ResultViewer(""",
                    "                    Box(Modifier.fillMaxSize()) { com.abrah.nightmare.ui.ResultViewer(")
    elif name == "ShellDrawer.kt":
        text = once(text, "    onOpenWorkflow: (String) -> Unit,", """    onOpenWorkflow: (String) -> Unit,
    onRenameWorkflow: (String, String) -> Boolean,
    onDeleteWorkflow: (String) -> Boolean,
    onMoveWorkflow: (String, Int) -> Unit,
    workflowError: String?, onDismissWorkflowError: () -> Unit,
    validateWorkflowName: (String) -> String?,""")
        text = once(text, "        modelCount, flowCount, resultCount, onSettings, workflows, onOpenWorkflow,", """        modelCount, flowCount, resultCount, onSettings, workflows, onOpenWorkflow,
        onRenameWorkflow, onDeleteWorkflow, onMoveWorkflow, workflowError, onDismissWorkflowError, validateWorkflowName,""")
    elif name == "CanvasScreen.kt":
        text = once(text, '    modelLabel: String = "",', '    modelLabel: String = "",\n    modelPicker: (@Composable () -> Unit)? = null,')
        text = once(text, '    modelLabel: String,', '    modelLabel: String,\n    modelPicker: (@Composable () -> Unit)?,')
        text = once(text, "        TopBar(\n", "        TopBar(\n            modelPicker = modelPicker,\n")
        start = text.index("        Column(\n            Modifier.weight(1f).clip(RoundedCornerShape(8.dp))")
        end = text.index("        IconButton(onClick = onDeviceInfo)", start)
        text = text[:start] + """        Box(Modifier.weight(1f)) {
            if (modelPicker != null) modelPicker() else TextButton(onClick = onModels) {
                Text(modelLabel.ifBlank { stringResource(R.string.kiyori_gen_select_model) }, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
""" + text[end:]
        start = text.index("    val views = com.abrah.nightmare.MainView.entries.filter", text.index("private fun ViewSwitch("))
        end = text.index("\n/**\n * Name it,", start)
        text = text[:start] + "    com.abrah.nightmare.embedded.ImageGenerationViewPicker(selected, onPick, hideChat)\n}\n" + text[end:]
    elif name == "ModelsScreen.kt":
        notices_start = text.index("        if (error != null) {", text.index("    Column(modifier.fillMaxSize())"))
        notices_end = text.index('        // ⭐⭐⭐ **The Models BROWSER', notices_start)
        notices = text[notices_start:notices_end]
        text = text[:notices_start] + text[notices_end:]
        start = text.index("        if (fp == null) {\n            androidx.compose.foundation.layout.Box")
        end = text.index("        if (fp == null && kind == ModelKind.VIDEO", start)
        text = text[:start] + """        com.abrah.nightmare.embedded.ModelBrowserHeader(
            query, { query = it }, kinds, kind, { kind = it; familyPage = null; sub = SubKind.ALL },
            families, fp, { familyPage = it; kind = ModelKind.ALL; sub = SubKind.ALL },
        )
""" + notices + text[end:]
        start = text.index("                    if (fp == null) {\n                        item { SearchBox(query")
        end = text.index("                        // ⚠ Sub-chips", start)
        text = text[:start] + """                    if (fp != null) {
                        item { FamilyHeader(fp, if (fp == Family.WAN) wans.size else rows.count { it.spec.family.page() == fp }, familyNote(fp)) { familyPage = null } }
""" + text[end:]
        # The query remains truthful on family and specialist categories too.
        text = once(text, '                        if (fp == null) query else "",', '                        query,')
        text = once(text, '                    toolItems { true }', '''                    var matched = false
                    toolItems { words -> matchesWords(words, query).also { if (it) matched = true } }
                    if (!matched) item { com.abrah.nightmare.embedded.ModelSearchEmpty() }''')
        text = once(text, '                    upscalerItems(upscalers)', '''                    val shown = upscalers.filter { matchesWords(it.spec.label + " upscale upscaler", query) }
                    upscalerItems(shown)
                    if (shown.isEmpty()) item { com.abrah.nightmare.embedded.ModelSearchEmpty() }''')
        text = once(text, '                    faceItems()\n                }\n                else -> {',
                    '                    if (livePortraitWords != null && matchesWords(livePortraitWords, query)) faceItems()\n'
                    '                    else item { com.abrah.nightmare.embedded.ModelSearchEmpty() }\n                }\n                else -> {')
        text = once(text, '                video, busy, onInstallVideo, onCancel,', '                video?.takeIf { matchesWords("neodragon video text image", query) }, busy, onInstallVideo, onCancel,')
        text = once(text, '                wans = wans,', '                wans = wans.filter { matchesQuery(it.spec, query) || matchesWords("video wan motion", query) },')
        text = once(text, '                            wans, onInstall, { deleting = it }, onUseWan, showNote = false,',
                    '                            wans.filter { matchesQuery(it.spec, query) }, onInstall, { deleting = it }, onUseWan, showNote = false,')
        text = once(text, '                        return@LazyColumn\n                    }',
                    '                        if (wans.none { matchesQuery(it.spec, query) }) item { com.abrah.nightmare.embedded.ModelSearchEmpty() }\n'
                    '                        return@LazyColumn\n                    }')
        text = once(text, '        videoModelItems(row, busy, onInstall, onCancel, onConfirmDelete, onUse, wans, onInstallWan, onDeleteWan, onUseWan)',
                    '        videoModelItems(row, busy, onInstall, onCancel, onConfirmDelete, onUse, wans, onInstallWan, onDeleteWan, onUseWan)\n'
                    '        if (row == null && wans.isEmpty()) item { com.abrah.nightmare.embedded.ModelSearchEmpty() }')
    elif name == "HarnessViewModel.kt":
        at = text.index("    fun refreshWorkflows()")
        text = once(text, '            val (flows, items) = withContext(Dispatchers.IO) { store.saved() to results.all() }', '''            val snapshot = try {
                withContext(Dispatchers.IO) { store.saved() to results.all() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) {
                ErrorReport.record(error)
                workflowError = error.message ?: error.javaClass.simpleName
                return@launch
            }
            val (flows, items) = snapshot''')
        at = text.index("    fun refreshWorkflows()")
        text = text[:at] + """    fun moveSavedWorkflow(name: String, target: Int) {
        try {
            store.move(name, target)
            workflowError = null
            refreshWorkflows()
        } catch (error: Exception) {
            ErrorReport.record(error)
            workflowError = error.message ?: error.javaClass.simpleName
        }
    }

    // 切换当前图的模型，不创建新流程；只能使用原 owner 的完整安装快照。
    val quickModelRows: List<com.abrah.nightmare.ui.ModelRow>
        get() {
            val graph = canvas.workflow.graph
            val ids = contextKeyModels(graph, typesFor(graph)).toSet()
            return modelRows.map { it.copy(selected = if (ids.isEmpty()) it.selected else it.spec.id in ids) }
        }

    fun switchInstalledModel(spec: ModelSpec) {
        if (working || pendingUse != null || modelRows.none { it.installed && it.spec.id == spec.id }) return
        if (refuseWhileRendering(spec.label)) return
        // confirmUse 的 null recipe 只重定向当前画布，保留全部节点和草稿。
        confirmUse(spec, null)
    }

""" + text[at:]
        text = once(text, '        if (spec.id == SelectedModel.id) return',
                    '        if (spec.id == SelectedModel.id && quickModelRows.any { it.selected && it.spec.id == spec.id }) return')
        text = once(text, '        store.delete(name)\n        dropDraft("saved:$name")', '''        try {
            if (!store.delete(name)) { workflowError = "无法删除工作流，请重试"; return }
        } catch (error: Exception) {
            ErrorReport.record(error)
            workflowError = error.message ?: error.javaClass.simpleName
            return
        }
        workflowError = null
        dropDraft("saved:$name")''')
    elif name == "WorkflowIo.kt":
        text = once(text, "class WorkflowStore(private val dir: File) {", "class WorkflowStore(private val dir: File) {\n    private val order = com.abrah.nightmare.embedded.WorkflowOrder(dir)")
        text = once(text, "            .map { (name, f) -> SavedWorkflow(name, f.lastModified()) }", """            .map { (name, f) -> SavedWorkflow(name, f.lastModified()) }
            .let { rows -> val byName = rows.associateBy { it.name }; order.ordered(rows.map { it.name }).mapNotNull(byName::get) }

    fun move(name: String, target: Int) {
        val names = saved().map { it.name }.toMutableList()
        val from = names.indexOf(name)
        require(from >= 0) { "工作流已不存在" }
        require(target in names.indices) { "无效的排序位置" }
        if (from == target) return
        names.removeAt(from)
        names.add(target, name)
        order.write(names)
    }""")
        text = once(text, "    fun delete(name: String): Boolean = file(name).delete()", """    fun delete(name: String): Boolean {
        val f = file(name)
        if (!f.exists()) return true
        if (!f.isFile) return false
        val before = order.read()
        if (name in before) order.write(before.filterNot { it == name })
        if (f.delete()) return true
        if (name in before) order.write(before)
        return false
    }""")
        # Use the exact Kotlin text (quotes are escaped in its error string).
        before = r'''        return if (src.renameTo(file(target))) null else "could not rename \"$from\""'''
        text = once(text, before, r'''        if (!src.renameTo(file(target))) return "could not rename \"$from\""
        return try {
            val before = order.read()
            if (from in before) order.write(before.map { if (it == from) target else it })
            null
        } catch (error: Exception) {
            // 排序提交失败要撤回文件改名，避免画布身份与落盘名称分裂。
            if (!file(target).renameTo(src)) throw java.io.IOException("工作流改名回滚失败", error)
            error.message ?: error.javaClass.simpleName
        }''')
    return text


def adapt_diagnostics(path: Path, text: str) -> str:
    """Observe original task events without replacing the executor or changing generation sizes."""
    name = path.name
    embedded = "com.abrah.nightmare.embedded"
    if name == "MainActivity.kt":
        text = once(text, "    var drawerOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }",
                    "    var logsVisible by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }\n"
                    "    var drawerOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }")
        text = once(text, "            onDeviceInfo = { vm.setDeviceInfoVisible(true) },",
                    "            onDeviceInfo = { vm.setDeviceInfoVisible(true) },\n"
                    "            onOpenLogs = { logsVisible = true },")
        text = once(text, "    // One probe on open.",
                    f"    if (logsVisible) {embedded}.GenerationLogScreen(vm.generationLogs) {{ logsVisible = false }}\n\n    // One probe on open.")
    elif name == "CanvasScreen.kt":
        text = once(text, "    onDeviceInfo: () -> Unit = {},", "    onDeviceInfo: () -> Unit = {},\n    onOpenLogs: () -> Unit = {},")
        text = once(text, "            onDeviceInfo = onDeviceInfo,", "            onDeviceInfo = onDeviceInfo,\n            onOpenLogs = onOpenLogs,")
        text = once(text, "    onDeviceInfo: () -> Unit,", "    onDeviceInfo: () -> Unit,\n    onOpenLogs: () -> Unit,")
        anchor = """                    Icons.Outlined.Collections,
                    contentDescription = stringResource(R.string.nav_results),
                    tint = MaterialTheme.studio.accentText,
                )
            }"""
        text = once(text, anchor, anchor + f"\n            {embedded}.GenerationLogButton(onOpenLogs)")
    elif name == "ModelBrowser.kt":
        text = once(text, 'Badge("${spec.native.width}×${spec.native.height}")',
                    f"Badge({embedded}.modelResolutionLabel(spec))")
    elif name == "HarnessViewModel.kt":
        text = once(text, "    private val clock = SimpleDateFormat", f"    val generationLogs = {embedded}.GenerationLogStore.get(app)\n\n    private val clock = SimpleDateFormat")
        text = once(text, """    var runLog by mutableStateOf(com.abrah.nightmare.canvas.RunLogState())
        private set""", """    private var observedRunLog by mutableStateOf(com.abrah.nightmare.canvas.RunLogState())
    var runLog: com.abrah.nightmare.canvas.RunLogState
        get() = observedRunLog
        private set(value) {
            observedRunLog = value
            generationLogs.recordState(value)
        }""")
        text = once(text, '        android.util.Log.i("Harness", text)',
                    '        generationLogs.append("应用", text, error = bad)\n        android.util.Log.i("Harness", text)')
        text = once(text, "        var cancelled = false\n        runJob = viewModelScope.launch {", """        var cancelled = false
        var diagnosticFailure: String? = null
        val diagnosticId = if (label == "health") null else generationLogs.openRecord(label)
        if (diagnosticId != null) generationLogs.attachSnapshot(diagnosticId) {
            com.abrah.nightmare.embedded.GenerationLogStore.Snapshot(
                workflow = canvas.workflow.toJson(nodeTypes),
                modelSummary = quickModelRows.filter { it.selected }.joinToString("\\n") {
                    "${it.spec.id} · ${it.spec.label} · " + com.abrah.nightmare.embedded.installedModelDetails(it)
                },
                environment = com.abrah.nightmare.embedded.GenerationLogStore.environment(getApplication()),
            )
        }
        runJob = viewModelScope.launch {
            val resourceSampling = if (diagnosticId != null) launch(Dispatchers.IO) {
                com.abrah.nightmare.embedded.sampleGenerationResources(getApplication(), generationLogs)
            } else null""")
        text = once(text, '                say("$label threw ${e.javaClass.simpleName}: ${e.message}", bad = true)',
                    '                diagnosticFailure = e.stackTraceToString()\n                say("$label threw ${e.javaClass.simpleName}: ${e.message}", bad = true)')
        text = once(text, '                busy = false\n                runJob = null', """                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    resourceSampling?.cancel()
                    resourceSampling?.join()
                }
                if (diagnosticId != null) generationLogs.finishRecord(diagnosticId,
                    if (cancelled || (label == "batch" && cancelBatch)) "已取消"
                    else if (diagnosticFailure != null || runError != null) "失败" else "完成",
                    diagnosticFailure ?: runError)
                busy = false
                runJob = null""")
    elif name == "BackendProcess.kt":
        text = once(text, '    private fun say(line: String) {\n        Log.i(TAG, line)',
                    f'    private fun say(line: String) {{\n        appContext?.let {{ {embedded}.GenerationLogStore.get(it).append("后端", line) }}\n        Log.i(TAG, line)')
        text = once(text, '                say(EXEC_PREFIX + cmd.joinToString(" "))', '''                say(EXEC_PREFIX + cmd.joinToString(" "))
                // 只记录明确允许的性能开关，绝不导出环境全集或启动令牌。
                for (key in listOf("NM_KEEP_RUNNERS", "NM_SPECTRUM", "DIT_MAX_VRAM",
                    "NM_DIT_BACKEND", "GGML_HEXAGON_NHMX", "GGML_HEXAGON_NHVX")) {
                    say("performance: $key=${env[key] ?: "未显式设置（引擎默认）"}")
                }''')
    elif name == "HarnessOps.kt":
        text = once(text, "package com.abrah.nightmare\n", "package com.abrah.nightmare\n\nimport com.abrah.nightmare.canvas.toJson\n")
        text = once(text, "        if (resumable) com.abrah.nightmare.npu.RunResume.save(ctx, resumeKey, rolled)",
                    """        try {
            // 记录尺寸派生、空输入裁决和随机种子解析后的真实执行图，不能只导出用户草稿。
            com.abrah.nightmare.embedded.GenerationLogStore.get(ctx).append("参数",
                "实际执行工作流（已解析尺寸与随机种子）\\n" + workflow.copy(graph = Graph(nodes)).toJson(nodeTypes()))
        } catch (error: Exception) { com.abrah.nightmare.embedded.GenerationLogStore.get(ctx).reportFailure(error) }
        if (resumable) com.abrah.nightmare.npu.RunResume.save(ctx, resumeKey, rolled)""")
    return text
