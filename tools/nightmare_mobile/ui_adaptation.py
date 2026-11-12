"""Reviewed Kiyori presentation changes over the immutable upstream snapshot.

Business algorithms, storage formats and model/backend code are intentionally untouched.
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
    return text
