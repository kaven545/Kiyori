package com.kiyori.app.ai.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.toolbox.ToolboxAiDrawerShortcutsEditor
import com.kiyori.feature.toolbox.ToolboxFavoritesEditor
import com.kiyori.feature.toolbox.ToolboxGroupManager
import com.kiyori.feature.toolbox.ToolboxPreferenceNotice
import com.kiyori.feature.toolbox.aiDrawerShortcutTools
import com.kiyori.feature.toolbox.orderedToolboxFavorites
import com.kiyori.feature.toolbox.rememberToolboxCatalog
import com.kiyori.feature.toolbox.rememberToolboxPreferences
import com.kiyori.integration.imagegeneration.NightmareLauncher
import com.kiyori.integration.reading.ReaderLauncher
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

@Composable
internal fun KiyoriToolboxSettingsPage(
    onBack: () -> Unit,
    onOpenDetail: (KiyoriSettingsDetail) -> Unit,
    onOpenAnimaModels: () -> Unit,
    onOpenMusicSettings: () -> Unit = {},
    onOpenToolboxEntry: (NavigationEntrySpec) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferences = rememberToolboxPreferences()
    val tools = rememberToolboxCatalog()
    val toolsById = tools.associateBy { it.id }
    var editingFavorites by rememberSaveable { mutableStateOf(false) }
    var editingAiShortcuts by rememberSaveable { mutableStateOf(false) }
    var clearColors by rememberSaveable { mutableStateOf(false) }
    var resetLayout by rememberSaveable { mutableStateOf(false) }
    var groups by rememberSaveable { mutableStateOf(false) }
    var choosingLayout by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val display = preferences.value
    val favoritesCount = orderedToolboxFavorites(tools, display?.favorites.orEmpty()).size
    val drawerShortcutsCount = aiDrawerShortcutTools(tools, display?.aiDrawerShortcuts.orEmpty()).size
    val customGroupCount = display?.layout?.groups?.size ?: 0
    val customColorCount = display?.colors?.size ?: 0
    val nightmareSupported = NightmareLauncher.supported(context)

    fun openToolById(id: String) {
        toolsById[id]?.entry?.let(onOpenToolboxEntry)
    }

    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "工具箱", onBack = onBack, modifier = modifier) {
        item { ToolboxPreferenceNotice(preferences) }

        item {
            KiyoriSettingsGroupSection("布局与快捷入口", "工具箱展示方式、分组与侧边抽屉管理") {
                KiyoriSettingsRow(
                    title = stringResource(R.string.toolbox_layout_title),
                    description = "胶囊和列表共用分组、常用工具与自定义颜色",
                    value = stringResource(
                        if (display?.viewMode == ToolboxViewMode.CAPSULES) R.string.toolbox_layout_capsules
                        else R.string.toolbox_layout_list,
                    ),
                    icon = Icons.Outlined.ViewAgenda,
                    iconTone = KiyoriSemanticTone.BLUE,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = display != null && !preferences.saving,
                    onClick = { choosingLayout = true },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "常用工具",
                    description = "添加、移除与拖动调整常用置顶顺序",
                    value = if (display != null) "已选 $favoritesCount 项" else null,
                    icon = Icons.Outlined.StarOutline,
                    iconTone = KiyoriSemanticTone.ORANGE,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = display != null && !preferences.saving,
                    onClick = { editingFavorites = true },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "AI 抽屉快捷工具",
                    description = "管理 AI 左侧抽屉中的工具快捷入口与顺序",
                    value = if (display != null) "已选 $drawerShortcutsCount 项" else null,
                    icon = Icons.Outlined.Widgets,
                    iconTone = KiyoriSemanticTone.CYAN,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = display != null && !preferences.saving,
                    onClick = { editingAiShortcuts = true },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "管理分组",
                    description = "新建、重命名、排序与批量移动工具",
                    value = if (customGroupCount > 0) "$customGroupCount 个自定义" else null,
                    icon = Icons.Outlined.FolderCopy,
                    iconTone = KiyoriSemanticTone.PURPLE,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = display != null && !preferences.saving,
                    onClick = { groups = true },
                )
            }
        }

        item {
            KiyoriSettingsGroupSection("本地生图与创作", "图片生成、修图超分与音视频剪辑") {
                KiyoriSettingsRow(
                    title = "图片生成设置",
                    description = "硬件加速后端、网络代理、默认采样与缓存选项",
                    value = if (nightmareSupported) null else "需 Android 12+",
                    icon = Icons.Outlined.Tune,
                    iconTone = KiyoriSemanticTone.PURPLE,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = nightmareSupported,
                    onClick = { NightmareLauncher.openSettings(context) },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "图片生成模型管理",
                    description = "下载源、模型安装与删除、档位适配状态",
                    icon = Icons.Outlined.Downloading,
                    iconTone = KiyoriSemanticTone.BLUE,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    onClick = {
                        if (nightmareSupported) NightmareLauncher.openModels(context)
                        else onOpenAnimaModels()
                    },
                )
                if (toolsById["toolbox.image_editor"]?.entry != null) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "图片编辑工作台",
                        description = "裁剪、调色、涂鸦、批处理与本地 AI 超分模型",
                        icon = Icons.Outlined.PhotoFilter,
                        iconTone = KiyoriSemanticTone.GREEN,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { openToolById("toolbox.image_editor") },
                    )
                }
                if (toolsById["toolbox.ffmpeg_toolbox"]?.entry != null) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "音视频剪辑工作台",
                        description = "多轨时间轴剪辑、滤镜字幕与 FFmpeg 工具",
                        icon = Icons.Outlined.ContentCut,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { openToolById("toolbox.ffmpeg_toolbox") },
                    )
                }
            }
        }

        item {
            KiyoriSettingsGroupSection("影音与阅读", "阅读器、音乐与视频内容工具") {
                KiyoriSettingsRow(
                    title = "阅读设置",
                    description = "排版、翻页手势、缓存代理、AI 翻译与备份恢复",
                    icon = Icons.Outlined.MenuBook,
                    iconTone = KiyoriSemanticTone.GREEN,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    onClick = { ReaderLauncher.openSettings(context) },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "阅读书源管理",
                    description = "导入、分组、校验与管理本地书源",
                    icon = Icons.Outlined.BookmarkBorder,
                    iconTone = KiyoriSemanticTone.BLUE,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    onClick = { ReaderLauncher.openBookSources(context) },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "音乐播放器设置",
                    description = "音质、歌词样式、在线匹配与播放历史",
                    icon = Icons.Outlined.MusicNote,
                    iconTone = KiyoriSemanticTone.PINK,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    onClick = onOpenMusicSettings,
                )
                if (toolsById["toolbox.anime"]?.entry != null) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "番剧",
                        description = "追番时间表、搜索与播放源管理",
                        icon = Icons.Outlined.LiveTv,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { openToolById("toolbox.anime") },
                    )
                }
                if (toolsById["toolbox.bilibili"]?.entry != null) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "哔哩哔哩",
                        description = "推荐、番剧、收藏与缓存下载",
                        icon = Icons.Outlined.PlayCircle,
                        iconTone = KiyoriSemanticTone.PINK,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { openToolById("toolbox.bilibili") },
                    )
                }
            }
        }

        item {
            KiyoriSettingsGroupSection("语音转换", "离线与在线语音合成和语音识别引擎") {
                kiyoriToolboxSpeechSettings.forEachIndexed { index, entry ->
                    val isTts = entry.detail == KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS
                    KiyoriSettingsRow(
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes),
                        icon = if (isTts) Icons.Outlined.RecordVoiceOver else Icons.Outlined.GraphicEq,
                        iconTone = if (isTts) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.CYAN,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { onOpenDetail(entry.detail) },
                    )
                    if (index != kiyoriToolboxSpeechSettings.lastIndex) KiyoriSettingsDivider()
                }
            }
        }

        val devAndDeviceEntries = listOfNotNull(
            toolsById["toolbox.auto_glm_one_click"]?.entry?.let {
                Triple("手机自动化设置", "配置操作模型与自动化执行通道", Icons.Outlined.SmartToy to KiyoriSemanticTone.PURPLE) to "toolbox.auto_glm_one_click"
            },
            toolsById["toolbox.token_config"]?.entry?.let {
                Triple("模型服务商", "获取 API 密钥、管理额度与服务商页面", Icons.Outlined.Key to KiyoriSemanticTone.ORANGE) to "toolbox.token_config"
            },
            toolsById["toolbox.app_permissions"]?.entry?.let {
                Triple("应用权限管理", "查看设备应用权限与 Shizuku / Root 授权", Icons.Outlined.AdminPanelSettings to KiyoriSemanticTone.GREEN) to "toolbox.app_permissions"
            },
            toolsById["toolbox.terminal"]?.entry?.let {
                Triple("命令终端", "Linux 终端会话与开发环境", Icons.Outlined.Terminal to KiyoriSemanticTone.BLUE) to "toolbox.terminal"
            },
            toolsById["toolbox.logcat"]?.entry?.let {
                Triple("日志控制台", "实时查看、筛选与导出应用诊断日志", Icons.Outlined.BugReport to KiyoriSemanticTone.CYAN) to "toolbox.logcat"
            },
        )
        if (devAndDeviceEntries.isNotEmpty()) {
            item {
                KiyoriSettingsGroupSection("AI、开发与设备工具", "直达常用高级配置与系统诊断工具") {
                    devAndDeviceEntries.forEachIndexed { index, (meta, toolId) ->
                        val (title, desc, iconPair) = meta
                        KiyoriSettingsRow(
                            title = title,
                            description = desc,
                            icon = iconPair.first,
                            iconTone = iconPair.second,
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            onClick = { openToolById(toolId) },
                        )
                        if (index != devAndDeviceEntries.lastIndex) KiyoriSettingsDivider()
                    }
                }
            }
        }

        item {
            KiyoriSettingsGroupSection("外观与重置", "自定义工具配色与默认布局恢复") {
                KiyoriSettingsRow(
                    title = "恢复工具颜色",
                    description = "恢复默认功能配色；可长按单个工具设置颜色",
                    value = if (customColorCount > 0) "已自定义 $customColorCount 项" else "默认",
                    icon = Icons.Outlined.Palette,
                    iconTone = KiyoriSemanticTone.PINK,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = customColorCount > 0 && !preferences.saving,
                    onClick = { clearColors = true },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "恢复默认分组与排序",
                    description = "重置自定义分组、工具排序与折叠状态，保留常用与颜色",
                    icon = Icons.Outlined.RestartAlt,
                    iconTone = KiyoriSemanticTone.CYAN,
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = display != null && !preferences.saving,
                    onClick = { resetLayout = true },
                )
            }
        }
    }

    if (editingFavorites) ToolboxFavoritesEditor(tools, preferences, onDismiss = { editingFavorites = false })
    if (editingAiShortcuts) ToolboxAiDrawerShortcutsEditor(tools, preferences, onDismiss = { editingAiShortcuts = false })
    if (groups) ToolboxGroupManager(tools, preferences, onDismiss = { groups = false })
    if (choosingLayout) KiyoriSettingsSelectionSheet(
        selection = KiyoriSettingsSelection(
            title = stringResource(R.string.toolbox_layout_title),
            currentValue = stringResource(
                if (display?.viewMode == ToolboxViewMode.CAPSULES) R.string.toolbox_layout_capsules
                else R.string.toolbox_layout_list,
            ),
            options = ToolboxViewMode.entries.map { mode ->
                KiyoriSettingsSelectionOption(
                    label = stringResource(
                        if (mode == ToolboxViewMode.CAPSULES) R.string.toolbox_layout_capsules
                        else R.string.toolbox_layout_list,
                    ),
                    selected = display?.viewMode == mode,
                    onSelect = { scope.launch { preferences.save { setViewMode(mode) } } },
                )
            },
        ),
        onDismiss = { choosingLayout = false },
        onSelect = { it.onSelect() },
    )
    if (clearColors) KiyoriAlertDialog(
        onDismissRequest = { if (!preferences.saving) clearColors = false },
        title = { Text("清除所有自定义颜色？") },
        text = {
            Column {
                Text("所有工具恢复默认功能配色，常用、分组和顺序保持不变。")
                preferences.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !preferences.saving,
                onClick = {
                    scope.launch {
                        if (preferences.save { clearToolColors() }) clearColors = false
                    }
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("清除颜色") }
        },
        dismissButton = {
            TextButton(enabled = !preferences.saving, onClick = { clearColors = false }) { Text("取消") }
        },
    )
    if (resetLayout) KiyoriAlertDialog(
        onDismissRequest = { if (!preferences.saving) resetLayout = false },
        title = { Text("恢复默认分组与排序？") },
        text = {
            Column {
                Text("自定义分组、分类顺序、折叠状态和视图模式将恢复默认；常用工具、AI 抽屉快捷入口和自定义配色不受影响。")
                preferences.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !preferences.saving,
                onClick = {
                    scope.launch {
                        if (preferences.save { resetLayout() }) resetLayout = false
                    }
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("恢复默认") }
        },
        dismissButton = {
            TextButton(enabled = !preferences.saving, onClick = { resetLayout = false }) { Text("取消") }
        },
    )
}

/** 页面和设置搜索共用目录，导航仍复用原 SpeechServicesSettingsScreen 与设置会话。 */
internal data class KiyoriToolboxSpeechSetting(
    val titleRes: Int,
    val descriptionRes: Int,
    val detail: KiyoriSettingsDetail,
    val keywords: String,
)

internal val kiyoriToolboxSpeechSettings = listOf(
    KiyoriToolboxSpeechSetting(
        R.string.kiyori_ai_settings_tts,
        R.string.kiyori_ai_settings_tts_desc,
        KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS,
        "TTS 朗读 语音合成",
    ),
    KiyoriToolboxSpeechSetting(
        R.string.kiyori_ai_settings_stt,
        R.string.kiyori_ai_settings_stt_desc,
        KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS,
        "STT ASR 语音识别",
    ),
)
