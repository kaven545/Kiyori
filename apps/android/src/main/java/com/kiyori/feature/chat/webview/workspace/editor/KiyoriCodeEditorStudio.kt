package com.kiyori.feature.chat.webview.workspace.editor

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.outlined.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.FormatClear
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/** 全局共享的代码编辑器偏好（全仓所有代码编辑与审阅入口同步生效）。 */
data class KiyoriCodeEditorPrefs(
    val softWrap: Boolean = true,
    val showLineNumbers: Boolean = true,
    val enableCompletion: Boolean = true,
    val smoothMode: Boolean = false,
    val fontSizeSp: Int = 14,
    val indentSpaces: Int = 4,
    val showSymbolBar: Boolean = true,
)

internal object KiyoriCodeEditorPrefsStore {
    private const val PREF_FILE_NAME = "kiyori_code_editor_prefs.json"

    private fun prefFile(context: Context): File =
        File(context.applicationContext.filesDir, PREF_FILE_NAME)

    fun load(context: Context): KiyoriCodeEditorPrefs {
        val file = prefFile(context)
        if (!file.isFile) return KiyoriCodeEditorPrefs()
        return runCatching {
            val obj = JSONObject(file.readText())
            KiyoriCodeEditorPrefs(
                softWrap = obj.optBoolean("soft_wrap", true),
                showLineNumbers = obj.optBoolean("line_numbers", true),
                enableCompletion = obj.optBoolean("completion", true),
                smoothMode = obj.optBoolean("smooth_mode", false),
                fontSizeSp = obj.optInt("font_size_sp", 14).coerceIn(10, 24),
                indentSpaces = obj.optInt("indent_spaces", 4).coerceIn(2, 8),
                showSymbolBar = obj.optBoolean("symbol_bar", true),
            )
        }.getOrDefault(KiyoriCodeEditorPrefs())
    }

    fun save(context: Context, value: KiyoriCodeEditorPrefs) {
        runCatching {
            val obj = JSONObject().apply {
                put("soft_wrap", value.softWrap)
                put("line_numbers", value.showLineNumbers)
                put("completion", value.enableCompletion)
                put("smooth_mode", value.smoothMode)
                put("font_size_sp", value.fontSizeSp.coerceIn(10, 24))
                put("indent_spaces", value.indentSpaces.coerceIn(2, 8))
                put("symbol_bar", value.showSymbolBar)
            }
            val file = prefFile(context)
            file.parentFile?.mkdirs()
            file.writeText(obj.toString())
        }
    }
}

private val SUPPORTED_SYNTAX_LANGUAGES = listOf(
    "auto" to "自动识别",
    "kotlin" to "Kotlin",
    "java" to "Java",
    "javascript" to "JavaScript",
    "typescript" to "TypeScript",
    "html" to "HTML",
    "css" to "CSS",
    "json" to "JSON",
    "xml" to "XML",
    "python" to "Python",
    "markdown" to "Markdown",
    "sql" to "SQL",
    "sh" to "Shell",
    "yaml" to "YAML",
    "cpp" to "C / C++",
    "rust" to "Rust",
    "go" to "Go",
    "dart" to "Dart",
    "text" to "纯文本",
)

/**
 * Kiyori 统一专业代码编辑器套件（融合 MT 管理器高效率交互与 VS Code 专业能力）。
 * 同时驱动「代码编辑」与「差异审阅（同引擎 Canvas 渲染 + 语法高亮 + 双指缩放 + 右侧拉链 + 概览标尺）」。
 */
@Composable
fun KiyoriCodeEditorStudio(
    code: String,
    fileName: String,
    onCodeChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    diffLineMetadata: List<EditorDiffLineMeta>? = null,
    onPreview: (() -> Unit)? = null,
    externalEditorRef: ((NativeCodeEditor?) -> Unit)? = null,
    onInteractionChanged: ((EditorInteractionState) -> Unit)? = null,
    initialCursorAtStart: Boolean = false,
    showActionStrip: Boolean = true,
) {
    val context = LocalContext.current
    var prefs by remember(context) { mutableStateOf(KiyoriCodeEditorPrefsStore.load(context)) }
    fun updatePrefs(transform: (KiyoriCodeEditorPrefs) -> KiyoriCodeEditorPrefs) {
        val next = transform(prefs)
        prefs = next
        KiyoriCodeEditorPrefsStore.save(context, next)
    }

    val isDiffMode = diffLineMetadata != null
    var localReadOnly by remember(readOnly, isDiffMode) { mutableStateOf(readOnly || isDiffMode) }
    var languageOverride by remember(fileName) { mutableStateOf<String?>(null) }
    val detectedLanguage = remember(fileName) { LanguageDetector.detectLanguage(fileName) }
    val effectiveLanguage = languageOverride ?: detectedLanguage

    var nativeEditor by remember { mutableStateOf<NativeCodeEditor?>(null) }
    var interaction by remember { mutableStateOf(EditorInteractionState()) }

    var showEditMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showReplaceRow by remember { mutableStateOf(false) }
    var showGoToLineDialog by remember { mutableStateOf(false) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var searchIgnoreCase by remember { mutableStateOf(true) }
    var searchRegex by remember { mutableStateOf(false) }
    var searchWholeWord by remember { mutableStateOf(false) }
    var activeMatchIndex by remember { mutableIntStateOf(-1) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val searchMatches = remember(code, searchQuery, searchIgnoreCase, searchRegex, searchWholeWord, showSearchBar) {
        if (!showSearchBar || searchQuery.isEmpty()) emptyList()
        else EditorCodeOperations.findAllMatches(
            text = code,
            query = searchQuery,
            ignoreCase = searchIgnoreCase,
            useRegex = searchRegex,
            wholeWord = searchWholeWord,
        )
    }

    LaunchedEffect(searchMatches) {
        activeMatchIndex = if (searchMatches.isEmpty()) -1 else activeMatchIndex.coerceIn(0, searchMatches.lastIndex)
        if (activeMatchIndex in searchMatches.indices) {
            val m = searchMatches[activeMatchIndex]
            nativeEditor?.selectRange(m.start, m.end)
        }
    }

    val hunkLineIndices = remember(diffLineMetadata) {
        if (diffLineMetadata == null) emptyList()
        else diffLineMetadata.mapIndexedNotNull { idx, meta ->
            if (meta.kind == EditorDiffLineKind.HUNK) idx else null
        }.ifEmpty {
            diffLineMetadata.mapIndexedNotNull { idx, meta ->
                if (meta.kind == EditorDiffLineKind.ADDED || meta.kind == EditorDiffLineKind.REMOVED) idx else null
            }.take(1)
        }
    }
    var activeHunkCursor by remember(diffLineMetadata) { mutableIntStateOf(0) }
    val diffCounts = remember(diffLineMetadata) {
        if (diffLineMetadata == null) 0 to 0
        else {
            val added = diffLineMetadata.count { it.kind == EditorDiffLineKind.ADDED }
            val removed = diffLineMetadata.count { it.kind == EditorDiffLineKind.REMOVED }
            added to removed
        }
    }
    val lineEndingLabel = remember(code) { if (code.contains("\r\n")) "CRLF" else "LF" }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Column(modifier = modifier.fillMaxSize()) {
        if (showActionStrip) {
            // MT 管理器风格高效单行工具条 + 状态信息栏
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (isDiffMode) {
                            val addColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
                            val delColor = if (isDark) Color(0xFFF87171) else Color(0xFFB91C1C)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = "+${diffCounts.first}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = addColor,
                                )
                                Text(
                                    text = "-${diffCounts.second}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = delColor,
                                )
                            }
                            if (hunkLineIndices.isNotEmpty()) {
                                Surface(
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                val prev = (activeHunkCursor - 1).coerceAtLeast(0)
                                                activeHunkCursor = prev
                                                nativeEditor?.scrollToLogicalLine(hunkLineIndices[prev])
                                            },
                                            enabled = activeHunkCursor > 0,
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Outlined.KeyboardArrowUp, "上一变更块", modifier = Modifier.size(18.dp))
                                        }
                                        Text(
                                            text = "${activeHunkCursor + 1}/${hunkLineIndices.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        IconButton(
                                            onClick = {
                                                val next = (activeHunkCursor + 1).coerceAtMost(hunkLineIndices.lastIndex)
                                                activeHunkCursor = next
                                                nativeEditor?.scrollToLogicalLine(hunkLineIndices[next])
                                            },
                                            enabled = activeHunkCursor < hunkLineIndices.lastIndex,
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Outlined.KeyboardArrowDown, "下一变更块", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        } else {
                            IconButton(
                                onClick = { nativeEditor?.undo() },
                                enabled = !localReadOnly && interaction.canUndo,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, "撤销", modifier = Modifier.size(19.dp))
                            }
                            IconButton(
                                onClick = { nativeEditor?.redo() },
                                enabled = !localReadOnly && interaction.canRedo,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Redo, "重做", modifier = Modifier.size(19.dp))
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        // 快捷搜索按钮
                        IconButton(
                            onClick = {
                                showSearchBar = !showSearchBar
                                if (!showSearchBar) showReplaceRow = false
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = "搜索",
                                tint = if (showSearchBar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }

                        // MT 管理器同款 ✏️ 编辑快捷菜单（编辑模式下显示）
                        if (!isDiffMode) {
                            Box {
                                IconButton(
                                    onClick = { showEditMenu = true },
                                    enabled = !localReadOnly,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.Outlined.Edit, "编辑菜单", modifier = Modifier.size(19.dp))
                                }
                                DropdownMenu(
                                    expanded = showEditMenu,
                                    onDismissRequest = { showEditMenu = false },
                                    shape = KiyoriUiShapes.card,
                                ) {
                                    EditorMenuAction("复制行", Icons.Outlined.ContentCopy) {
                                        showEditMenu = false
                                        nativeEditor?.copyCurrentLineToClipboard()
                                        statusMessage = "已复制当前行"
                                    }
                                    EditorMenuAction("剪切行", Icons.Outlined.ContentCut) {
                                        showEditMenu = false
                                        nativeEditor?.cutCurrentLineToClipboard()
                                    }
                                    EditorMenuAction("删除行", Icons.Outlined.DeleteOutline) {
                                        showEditMenu = false
                                        nativeEditor?.deleteCurrentLine()
                                    }
                                    EditorMenuAction("清空行", Icons.Outlined.FormatClear) {
                                        showEditMenu = false
                                        nativeEditor?.clearCurrentLine()
                                    }
                                    EditorMenuAction("替换行（剪贴板）", Icons.Outlined.ContentPaste) {
                                        showEditMenu = false
                                        nativeEditor?.replaceCurrentLineWithClipboard()
                                    }
                                    EditorMenuAction("重复行", Icons.Outlined.FileCopy) {
                                        showEditMenu = false
                                        nativeEditor?.duplicateCurrentLine()
                                    }
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                    EditorMenuAction("上移当前行", Icons.Outlined.KeyboardArrowUp) {
                                        showEditMenu = false
                                        nativeEditor?.moveCurrentLine(up = true)
                                    }
                                    EditorMenuAction("下移当前行", Icons.Outlined.KeyboardArrowDown) {
                                        showEditMenu = false
                                        nativeEditor?.moveCurrentLine(up = false)
                                    }
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                    EditorMenuAction("转为大写", Icons.Outlined.TextFields) {
                                        showEditMenu = false
                                        nativeEditor?.transformSelectionOrLineCase(uppercase = true)
                                    }
                                    EditorMenuAction("转为小写", Icons.Outlined.TextFields) {
                                        showEditMenu = false
                                        nativeEditor?.transformSelectionOrLineCase(uppercase = false)
                                    }
                                    EditorMenuAction("增加缩进", Icons.AutoMirrored.Outlined.FormatIndentIncrease) {
                                        showEditMenu = false
                                        nativeEditor?.adjustIndent(increase = true, indentSpaces = prefs.indentSpaces)
                                    }
                                    EditorMenuAction("减小缩进", Icons.AutoMirrored.Outlined.FormatIndentDecrease) {
                                        showEditMenu = false
                                        nativeEditor?.adjustIndent(increase = false, indentSpaces = prefs.indentSpaces)
                                    }
                                    EditorMenuAction("切换注释", Icons.Outlined.Tag) {
                                        showEditMenu = false
                                        nativeEditor?.toggleLineComment()
                                    }
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                    EditorMenuAction("格式化代码", Icons.Outlined.AutoFixHigh) {
                                        showEditMenu = false
                                        val ok = nativeEditor?.formatDocument() == true
                                        statusMessage = if (ok) "已格式化代码" else "代码已是规范格式或当前语言暂不支持"
                                    }
                                    EditorMenuAction("压缩代码", Icons.Outlined.Compress) {
                                        showEditMenu = false
                                        val ok = nativeEditor?.minifyDocument() == true
                                        statusMessage = if (ok) "已压缩代码" else "无可压缩内容"
                                    }
                                }
                            }
                        }

                        // MT 管理器同款 ⋮ 更多菜单
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(Icons.Outlined.MoreVert, "更多选项", modifier = Modifier.size(19.dp))
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                                shape = KiyoriUiShapes.card,
                            ) {
                                EditorMenuAction("搜索与替换", Icons.Outlined.FindReplace) {
                                    showOverflowMenu = false
                                    showSearchBar = true
                                    if (!isDiffMode) showReplaceRow = true
                                }
                                if (onPreview != null) {
                                    EditorMenuAction("预览", Icons.Outlined.Preview) {
                                        showOverflowMenu = false
                                        onPreview()
                                    }
                                }
                                EditorMenuAction("语法 · ${effectiveLanguage.uppercase()}", Icons.Outlined.Code) {
                                    showOverflowMenu = false
                                    showLanguagePicker = true
                                }
                                EditorMenuAction("上个位置", Icons.AutoMirrored.Outlined.Undo, enabled = interaction.canJumpBack) {
                                    showOverflowMenu = false
                                    nativeEditor?.jumpBack()
                                }
                                EditorMenuAction("下个位置", Icons.AutoMirrored.Outlined.Redo, enabled = interaction.canJumpForward) {
                                    showOverflowMenu = false
                                    nativeEditor?.jumpForward()
                                }
                                EditorMenuAction("转到指定行", Icons.Outlined.Numbers) {
                                    showOverflowMenu = false
                                    showGoToLineDialog = true
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                EditorMenuToggle("自动换行", Icons.AutoMirrored.Outlined.WrapText, prefs.softWrap) {
                                    updatePrefs { it.copy(softWrap = !it.softWrap) }
                                }
                                if (!isDiffMode && !readOnly) {
                                    EditorMenuToggle("只读模式", Icons.Outlined.Visibility, localReadOnly) {
                                        localReadOnly = !localReadOnly
                                    }
                                }
                                EditorMenuToggle("流畅模式", Icons.Outlined.Speed, prefs.smoothMode) {
                                    updatePrefs { it.copy(smoothMode = !it.smoothMode) }
                                }
                                if (!isDiffMode) {
                                    EditorMenuToggle("代码补全", Icons.Outlined.Code, prefs.enableCompletion) {
                                        updatePrefs { it.copy(enableCompletion = !it.enableCompletion) }
                                    }
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                EditorMenuAction("编辑器设置", Icons.Outlined.Settings) {
                                    showOverflowMenu = false
                                    showSettingsSheet = true
                                }
                            }
                        }
                    }

                    // 次级状态信息栏（参考 MT 管理器 `index.html | 1:1 UTF-8`）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = statusMessage ?: fileName.substringAfterLast('/'),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (statusMessage != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (interaction.selectionCharacters > 0) {
                            Text(
                                text = "已选 ${interaction.selectionCharacters}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = "${interaction.cursorLine}:${interaction.cursorColumn}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(KiyoriUiShapes.small)
                                .clickable { showGoToLineDialog = true }
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(
                            text = effectiveLanguage.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(KiyoriUiShapes.small)
                                .clickable { showLanguagePicker = true }
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(
                            text = "UTF-8 · $lineEndingLabel",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }

        // 可收起查找与正则替换栏
        AnimatedVisibility(visible = showSearchBar) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KiyoriOutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("查找内容…", style = MaterialTheme.typography.bodySmall) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                if (searchMatches.isNotEmpty()) {
                                    val next = (activeMatchIndex + 1) % searchMatches.size
                                    activeMatchIndex = next
                                    val m = searchMatches[next]
                                    nativeEditor?.selectRange(m.start, m.end)
                                }
                            }),
                        )
                        Text(
                            text = if (searchMatches.isEmpty()) "0/0" else "${activeMatchIndex + 1}/${searchMatches.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = {
                                if (searchMatches.isNotEmpty()) {
                                    val prev = if (activeMatchIndex <= 0) searchMatches.lastIndex else activeMatchIndex - 1
                                    activeMatchIndex = prev
                                    val m = searchMatches[prev]
                                    nativeEditor?.selectRange(m.start, m.end)
                                }
                            },
                            enabled = searchMatches.isNotEmpty(),
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowUp, "上一个匹配", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                if (searchMatches.isNotEmpty()) {
                                    val next = (activeMatchIndex + 1) % searchMatches.size
                                    activeMatchIndex = next
                                    val m = searchMatches[next]
                                    nativeEditor?.selectRange(m.start, m.end)
                                }
                            },
                            enabled = searchMatches.isNotEmpty(),
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowDown, "下一个匹配", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { showSearchBar = false; showReplaceRow = false },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Outlined.Close, "关闭查找", modifier = Modifier.size(18.dp))
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SearchOptionChip("Aa", !searchIgnoreCase) { searchIgnoreCase = !searchIgnoreCase }
                        SearchOptionChip(".*", searchRegex) { searchRegex = !searchRegex }
                        SearchOptionChip("全词", searchWholeWord) { searchWholeWord = !searchWholeWord }
                        Spacer(modifier = Modifier.weight(1f))
                        if (!localReadOnly && !isDiffMode) {
                            SearchOptionChip("替换", showReplaceRow) { showReplaceRow = !showReplaceRow }
                        }
                    }

                    if (showReplaceRow && !localReadOnly && !isDiffMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            KiyoriOutlinedTextField(
                                value = replaceQuery,
                                onValueChange = { replaceQuery = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("替换为…", style = MaterialTheme.typography.bodySmall) },
                            )
                            TextButton(
                                enabled = activeMatchIndex in searchMatches.indices,
                                onClick = {
                                    val m = searchMatches.getOrNull(activeMatchIndex) ?: return@TextButton
                                    nativeEditor?.replaceRange(m.start, m.end, replaceQuery)
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) { Text("替换") }
                            TextButton(
                                enabled = searchMatches.isNotEmpty(),
                                onClick = {
                                    val (replaced, count) = EditorCodeOperations.replaceAllMatches(
                                        text = code,
                                        query = searchQuery,
                                        replacement = replaceQuery,
                                        ignoreCase = searchIgnoreCase,
                                        useRegex = searchRegex,
                                        wholeWord = searchWholeWord,
                                    )
                                    if (count > 0) {
                                        nativeEditor?.replaceAllText(replaced)
                                        statusMessage = "已替换 $count 处"
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) { Text("全部") }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }

        // 统一底层 Canvas 代码编辑器（编辑与差异 100% 同引擎 + 右侧拉链常驻）
        CodeEditor(
            code = code,
            language = effectiveLanguage,
            onCodeChange = { updated ->
                statusMessage = null
                onCodeChange(updated)
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            readOnly = localReadOnly,
            showLineNumbers = prefs.showLineNumbers,
            softWrap = prefs.softWrap,
            enableCompletion = prefs.enableCompletion && !localReadOnly && !isDiffMode,
            showSymbolBar = prefs.showSymbolBar && !localReadOnly && !isDiffMode,
            fontSizeSp = prefs.fontSizeSp,
            initialCursorAtStart = initialCursorAtStart || isDiffMode,
            showScrollHandle = true,
            diffLineMetadata = diffLineMetadata,
            searchMatches = searchMatches,
            activeSearchMatchIndex = activeMatchIndex,
            smoothMode = prefs.smoothMode,
            editorRef = { editor ->
                nativeEditor = editor
                externalEditorRef?.invoke(editor)
            },
            onInteractionStateChanged = { state ->
                interaction = state
                onInteractionChanged?.invoke(state)
            },
        )
    }

    // 转到指定行弹窗
    if (showGoToLineDialog) {
        var lineInput by remember { mutableStateOf(interaction.cursorLine.toString()) }
        val maxLine = interaction.lineCount.coerceAtLeast(1)
        KiyoriAlertDialog(
            onDismissRequest = { showGoToLineDialog = false },
            title = { Text("转到指定行") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "当前共 $maxLine 行（支持输入 行 或 行:列）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KiyoriOutlinedTextField(
                        value = lineInput,
                        onValueChange = { lineInput = it },
                        singleLine = true,
                        label = { Text("行号（1..$maxLine）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Go),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parts = lineInput.trim().split(':')
                        val targetLine = parts.getOrNull(0)?.toIntOrNull()
                        val targetCol = parts.getOrNull(1)?.toIntOrNull() ?: 1
                        if (targetLine != null) {
                            nativeEditor?.goToLine(targetLine.coerceIn(1, maxLine), targetCol.coerceAtLeast(1))
                        }
                        showGoToLineDialog = false
                    },
                ) { Text("跳转") }
            },
            dismissButton = {
                TextButton(onClick = { showGoToLineDialog = false }) { Text("取消") }
            },
        )
    }

    // 语法语言切换底抽屉
    if (showLanguagePicker) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { showLanguagePicker = false },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "语法高亮",
                onClose = dismissDrawer,
                compact = true,
                showScrollHandle = true,
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(SUPPORTED_SYNTAX_LANGUAGES) { (langId, label) ->
                        val selected = (langId == "auto" && languageOverride == null) ||
                            (langId != "auto" && effectiveLanguage.equals(langId, ignoreCase = true) && languageOverride != null)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .clickable {
                                    languageOverride = if (langId == "auto") null else langId
                                    showLanguagePicker = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (langId == "auto") "$label（当前：$detectedLanguage）" else label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // 编辑器全局设置底抽屉
    if (showSettingsSheet) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { showSettingsSheet = false },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "代码编辑器设置",
                onClose = dismissDrawer,
                compact = true,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("字体大小", style = MaterialTheme.typography.bodyMedium)
                            Text("${prefs.fontSizeSp} sp", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = prefs.fontSizeSp.toFloat(),
                            onValueChange = { updatePrefs { p -> p.copy(fontSizeSp = it.roundToInt()) } },
                            valueRange = 10f..24f,
                            steps = 13,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("缩进空格数", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 4).forEach { spaces ->
                                SearchOptionChip("$spaces 空格", prefs.indentSpaces == spaces) {
                                    updatePrefs { it.copy(indentSpaces = spaces) }
                                }
                            }
                        }
                    }

                    EditorSettingSwitchRow("显示行号", prefs.showLineNumbers) {
                        updatePrefs { it.copy(showLineNumbers = !it.showLineNumbers) }
                    }
                    EditorSettingSwitchRow("自动换行", prefs.softWrap) {
                        updatePrefs { it.copy(softWrap = !it.softWrap) }
                    }
                    EditorSettingSwitchRow("底部快捷符号栏", prefs.showSymbolBar) {
                        updatePrefs { it.copy(showSymbolBar = !it.showSymbolBar) }
                    }
                    EditorSettingSwitchRow("代码补全提示", prefs.enableCompletion) {
                        updatePrefs { it.copy(enableCompletion = !it.enableCompletion) }
                    }
                    EditorSettingSwitchRow("大文件流畅模式", prefs.smoothMode) {
                        updatePrefs { it.copy(smoothMode = !it.smoothMode) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorMenuAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(icon, null, modifier = Modifier.size(18.dp)) },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun EditorMenuToggle(
    label: String,
    icon: ImageVector,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(icon, null, modifier = Modifier.size(18.dp)) },
        trailingIcon = {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.size(20.dp),
            )
        },
        onClick = onToggle,
    )
}

@Composable
private fun SearchOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun EditorSettingSwitchRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}
