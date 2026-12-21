package com.kiyori.app.ai.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.AssistantStatusPill
import com.kiyori.feature.toolbox.ToolboxAiDrawerShortcutsEditor
import com.kiyori.feature.toolbox.ToolboxFavoritesEditor
import com.kiyori.feature.toolbox.ToolboxGroupManager
import com.kiyori.feature.toolbox.ToolboxLayoutPreview
import com.kiyori.feature.toolbox.ToolboxLibrary
import com.kiyori.feature.toolbox.ToolboxPreferenceNotice
import com.kiyori.feature.toolbox.aiDrawerShortcutTools
import com.kiyori.feature.toolbox.orderedToolboxFavorites
import com.kiyori.feature.toolbox.rememberToolboxCatalog
import com.kiyori.feature.toolbox.rememberToolboxPreferences
import com.kiyori.integration.imagegeneration.NightmareLauncher
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlinx.coroutines.launch

internal enum class ToolboxPanel(
    val title: Int,
    val description: Int,
    val icon: ImageVector,
    val tone: KiyoriSemanticTone,
    val route: KiyoriSettingsRoute,
    val aliases: String,
) {
    LIBRARY(R.string.ktm_library, R.string.ktm_library_ex, Icons.Outlined.Widgets, KiyoriSemanticTone.GREEN,
        KiyoriSettingsRoute.TOOLBOX_LIBRARY, "管理工具 全部工具 显示 隐藏 批量 筛选 颜色 恢复 搜索 移动 撤销 undo manage tools hide show visibility color"),
    LAYOUT(R.string.toolbox_layout_title, R.string.ks_layout_ex, Icons.Outlined.ViewAgenda, KiyoriSemanticTone.BLUE,
        KiyoriSettingsRoute.TOOLBOX_LAYOUT, "布局 胶囊 列表 网格 grid capsule list"),
    FAVORITES(R.string.ks_favorite, R.string.ks_fav_ex, Icons.Outlined.StarOutline, KiyoriSemanticTone.ORANGE,
        KiyoriSettingsRoute.TOOLBOX_FAVORITES, "常用工具 置顶 排序 favorites"),
    SHORTCUTS(R.string.ks_drawer, R.string.ks_draw_ex, Icons.Outlined.Widgets, KiyoriSemanticTone.CYAN,
        KiyoriSettingsRoute.TOOLBOX_SHORTCUTS, "快捷工具 抽屉 侧边栏 shortcuts"),
    GROUPS(R.string.ks_groups, R.string.ks_groups_ex, Icons.Outlined.FolderCopy, KiyoriSemanticTone.PURPLE,
        KiyoriSettingsRoute.TOOLBOX_GROUPS, "管理分组 移动 分类 批量 排序 groups"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriToolboxSettingsPage(
    onBack: () -> Unit,
    onOpenDetail: (KiyoriSettingsDetail) -> Unit,
    onRoute: (KiyoriSettingsRoute) -> Unit,
    route: KiyoriSettingsRoute,
    onOpenMusicSettings: () -> Unit = {},
    onOpenToolboxEntry: (NavigationEntrySpec) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val preferences = rememberToolboxPreferences()
    val tools = rememberToolboxCatalog()
    val display = preferences.value
    val enabled = display != null && !preferences.saving
    val scope = rememberCoroutineScope()
    val panel = ToolboxPanel.entries.firstOrNull { it.route == route }
    var readingExpanded by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var resetColors by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val extras = remember(tools) {
        val byId = tools.associateBy { it.id }
        listOf("image_editor", "ffmpeg_toolbox", "anime", "bilibili", "token_config",
            "app_permissions", "terminal", "logcat").mapNotNull { id ->
            byId["toolbox.$id"]?.takeIf { it.entry != null }
        }
    }
    BackHandler(onBack = onBack)
    if (panel == ToolboxPanel.LIBRARY) {
        ToolboxLibrary(tools, preferences, onBack, modifier)
        return
    }
    if (panel == ToolboxPanel.LAYOUT && display != null) {
        var draft by rememberSaveable(display.viewMode) { mutableStateOf(display.viewMode) }
        val dirty = draft != display.viewMode
        KiyoriCollapsingSettingsPage(
            title = stringResource(R.string.toolbox_layout_title), onBack = onBack, modifier = modifier,
        ) {
            item("layout-choice") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.toolbox_layout_title),
                    description = stringResource(R.string.ks_layout_ex),
                ) {
                    Column(Modifier.selectableGroup()) {
                        ToolboxViewMode.entries.forEachIndexed { index, mode ->
                            if (index > 0) KiyoriSettingsDivider()
                            val selected = draft == mode
                            val isActivePersisted = display.viewMode == mode
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .selectable(
                                        selected = selected,
                                        enabled = !preferences.saving,
                                        role = Role.RadioButton,
                                        onClick = { draft = mode },
                                    )
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KiyoriSemanticIconBadge(
                                    imageVector = mode.icon(),
                                    tone = if (selected) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.CYAN,
                                    contentDescription = null,
                                    containerSize = 36.dp,
                                    iconSize = 18.dp,
                                    toneIsAuthoritative = true,
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = stringResource(mode.titleRes()),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) colors.accent else colors.primaryText,
                                        )
                                        if (isActivePersisted) {
                                            AssistantStatusPill(
                                                text = stringResource(R.string.ks_toolbox_layout_current),
                                                tone = KiyoriSemanticTone.GREEN,
                                                showDot = true,
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(mode.descriptionRes()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                    )
                                }
                                RadioButton(selected = selected, onClick = null, enabled = !preferences.saving)
                            }
                        }
                    }
                }
            }
            item("layout-preview") {
                KiyoriSettingsGroupCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.ks_preview),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                            )
                            AssistantStatusPill(
                                text = stringResource(R.string.ks_toolbox_layout_preview_badge, stringResource(draft.titleRes())),
                                tone = if (dirty) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
                            )
                        }
                        KiyoriSettingsDivider()
                        ToolboxLayoutPreview(tools, display, draft)
                    }
                }
            }
            item("layout-save") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ToolboxPreferenceNotice(preferences)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (dirty) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                                enabled = !preferences.saving,
                                onClick = { draft = display.viewMode },
                            ) {
                                Text(stringResource(R.string.ks_toolbox_layout_revert))
                            }
                        }
                        Button(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                            enabled = !preferences.saving && dirty,
                            onClick = {
                                val choice = draft
                                scope.launch { if (preferences.save { setViewMode(choice) }) onBack() }
                            },
                        ) { Text(stringResource(R.string.ks_layout_apply)) }
                    }
                }
            }
        }
        return
    }

    val visibleCount = remember(tools, display?.hiddenToolIds) {
        if (display == null) tools.size else tools.count { it.id !in display.hiddenToolIds }
    }
    val favoriteCount = remember(tools, display) {
        if (display == null) 0 else orderedToolboxFavorites(tools.filterNot { it.id in display.hiddenToolIds }, display.favorites).size
    }
    val shortcutCount = remember(tools, display) {
        if (display == null) 0 else aiDrawerShortcutTools(tools, display.aiDrawerShortcuts).size
    }
    val groupCount = remember(display) { display?.layout?.orderedGroups()?.size ?: 0 }

    KiyoriCollapsingSettingsPage(title = stringResource(R.string.toolbox), onBack = onBack, modifier = modifier) {
        if (display != null) {
            item("toolbox-hero") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.card,
                    color = colors.cardBackground,
                    border = BorderStroke(0.6.dp, colors.divider),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.Widgets,
                                tone = KiyoriSemanticTone.CYAN,
                                contentDescription = null,
                                containerSize = 44.dp,
                                iconSize = 22.dp,
                                toneIsAuthoritative = true,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.ks_toolbox_overview_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.ks_toolbox_overview_subtitle,
                                        visibleCount,
                                        tools.size,
                                        stringResource(display.viewMode.titleRes()),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AssistantStatusPill(
                                text = stringResource(display.viewMode.titleRes()),
                                tone = KiyoriSemanticTone.BLUE,
                                showDot = true,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AssistantStatusPill(
                                text = stringResource(R.string.ks_toolbox_pill_favorites, favoriteCount),
                                tone = KiyoriSemanticTone.ORANGE,
                            )
                            AssistantStatusPill(
                                text = stringResource(R.string.ks_toolbox_pill_shortcuts, shortcutCount),
                                tone = KiyoriSemanticTone.CYAN,
                            )
                            AssistantStatusPill(
                                text = stringResource(R.string.ks_toolbox_pill_groups, groupCount),
                                tone = KiyoriSemanticTone.PURPLE,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onRoute(KiyoriSettingsRoute.TOOLBOX_LIBRARY) },
                                enabled = enabled,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.Widgets, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.ks_toolbox_action_library),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(
                                onClick = { onRoute(KiyoriSettingsRoute.TOOLBOX_LAYOUT) },
                                enabled = enabled,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.ViewAgenda, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.ks_toolbox_action_layout),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        item("organize") {
            ToolboxPreferenceNotice(preferences)
            KiyoriSettingsGroupSection(stringResource(R.string.ks_organize), "") {
                ToolboxPanel.entries.forEachIndexed { index, option ->
                    if (index > 0) KiyoriSettingsDivider()
                    val summary = display?.let {
                        when (option) {
                            ToolboxPanel.LIBRARY -> stringResource(R.string.ks_visible_count, visibleCount, tools.size)
                            ToolboxPanel.LAYOUT -> stringResource(it.viewMode.titleRes())
                            ToolboxPanel.FAVORITES -> stringResource(R.string.ks_count, favoriteCount)
                            ToolboxPanel.SHORTCUTS -> stringResource(R.string.ks_count, shortcutCount)
                            ToolboxPanel.GROUPS -> stringResource(R.string.ks_count, groupCount)
                        }
                    }
                    KiyoriSettingsRow(stringResource(option.title), stringResource(option.description),
                        KiyoriSettingsRowKind.NAVIGATION, option.icon, option.tone, value = summary,
                        enabled = enabled, onClick = { onRoute(option.route) })
                }
            }
        }
        item("voice") {
            KiyoriSettingsGroupSection(stringResource(R.string.ks_speech), "") {
                kiyoriToolboxSpeechSettings.forEachIndexed { index, entry ->
                    if (index > 0) KiyoriSettingsDivider()
                    val isTts = entry.detail == KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS
                    KiyoriSettingsRow(stringResource(entry.titleRes), stringResource(entry.descriptionRes),
                        KiyoriSettingsRowKind.NAVIGATION,
                        if (isTts) Icons.Outlined.RecordVoiceOver else Icons.Outlined.GraphicEq,
                        if (isTts) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.CYAN,
                        onClick = { onOpenDetail(entry.detail) })
                }
            }
        }
        item("image") {
            val supported = NightmareLauncher.isAvailable
            KiyoriSettingsGroupSection(stringResource(R.string.ks_creation),
                if (supported) "" else stringResource(R.string.ks_unsupported)) {
                KiyoriSettingsRow(stringResource(R.string.ks_models), stringResource(R.string.ks_models_ex),
                    KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.Downloading, enabled = supported,
                    onClick = { onRoute(KiyoriSettingsRoute.ANIMA_MODELS) })
                KiyoriSettingsDivider()
                KiyoriSettingsRow(stringResource(R.string.ks_engine), stringResource(R.string.ks_engine_ex),
                    KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.Tune, KiyoriSemanticTone.PURPLE,
                    enabled = supported, onClick = { ToolSettingsDestination.ENGINE.open(context) })
            }
        }
        item("media") {
            KiyoriSettingsGroupSection(stringResource(R.string.ks_reading), "") {
                KiyoriSettingsRow(stringResource(R.string.ks_reader), stringResource(R.string.ks_reader_ex),
                    KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.MenuBook, KiyoriSemanticTone.GREEN,
                    onClick = { ToolSettingsDestination.READER.open(context) })
                KiyoriSettingsDivider()
                KiyoriSettingsRow(stringResource(R.string.ks_sources), stringResource(R.string.ks_sources_ex),
                    KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.BookmarkBorder,
                    onClick = { ToolSettingsDestination.SOURCES.open(context) })
                KiyoriSettingsDivider()
                KiyoriSettingsRow(stringResource(if (readingExpanded) R.string.ks_read_less else R.string.ks_read_more),
                    stringResource(R.string.ks_read_sections), KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.Tune,
                    onClick = { readingExpanded = !readingExpanded })
                if (readingExpanded) {
                    listOf(ToolSettingsDestination.TEXT, ToolSettingsDestination.DOWNLOAD,
                        ToolSettingsDestination.BACKUP, ToolSettingsDestination.ADVANCED).forEach { target ->
                        KiyoriSettingsDivider()
                        KiyoriSettingsRow(stringResource(target.title), stringResource(target.description),
                            KiyoriSettingsRowKind.NAVIGATION, onClick = { target.open(context) })
                    }
                }
                KiyoriSettingsDivider()
                KiyoriSettingsRow(stringResource(R.string.ks_music), stringResource(R.string.ks_music_ex),
                    KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.MusicNote, KiyoriSemanticTone.PINK,
                    onClick = onOpenMusicSettings)
            }
        }
        if (extras.isNotEmpty()) item("other") {
            KiyoriSettingsGroupSection("", "") {
                KiyoriSettingsRow(stringResource(if (expanded) R.string.ks_fewer else R.string.ks_more),
                    stringResource(R.string.ks_extras), KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.Widgets,
                    onClick = { expanded = !expanded })
                if (expanded) extras.forEach { tool ->
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(tool.title, tool.description, KiyoriSettingsRowKind.NAVIGATION, tool.icon,
                        onClick = { tool.entry?.let(onOpenToolboxEntry) })
                }
            }
        }
        item("reset") {
            KiyoriSettingsGroupSection(stringResource(R.string.ks_reset), "") {
                KiyoriSettingsRow(stringResource(R.string.ks_colors), stringResource(R.string.ks_colors_ex),
                    KiyoriSettingsRowKind.NAVIGATION, Icons.Outlined.Palette, KiyoriSemanticTone.PINK,
                    enabled = enabled && !display?.colors.isNullOrEmpty(), onClick = { resetColors = true })
                KiyoriSettingsDivider()
                KiyoriSettingsRow(stringResource(R.string.ks_order), "", KiyoriSettingsRowKind.NAVIGATION,
                    Icons.Outlined.RestartAlt, enabled = enabled, onClick = { resetColors = false })
            }
        }
    }

    if (display != null) when (panel) {
        ToolboxPanel.FAVORITES -> ToolboxFavoritesEditor(tools, preferences, onDismiss = onBack)
        ToolboxPanel.SHORTCUTS -> ToolboxAiDrawerShortcutsEditor(tools, preferences, onDismiss = onBack)
        ToolboxPanel.GROUPS -> ToolboxGroupManager(tools, preferences, onDismiss = onBack)
        ToolboxPanel.LIBRARY, ToolboxPanel.LAYOUT, null -> Unit
    }
    resetColors?.let { colorsFlag ->
        KiyoriAlertDialog(
            onDismissRequest = { if (!preferences.saving) resetColors = null },
            title = { Text(stringResource(if (colorsFlag) R.string.ks_colors else R.string.ks_order)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (colorsFlag) R.string.ks_colors_ex else R.string.ks_order_ex))
                    preferences.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    scope.launch {
                        if (preferences.save { if (colorsFlag) clearToolColors() else resetLayout() }) resetColors = null
                    }
                }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.ks_apply_reset))
                }
            },
            dismissButton = {
                TextButton(enabled = !preferences.saving, onClick = { resetColors = null }) { Text(stringResource(R.string.ks_cancel)) }
            },
        )
    }
}

internal fun ToolboxViewMode.titleRes(): Int = when (this) {
    ToolboxViewMode.CAPSULES -> R.string.toolbox_layout_capsules
    ToolboxViewMode.GRID -> R.string.ktm_grid
    ToolboxViewMode.LIST -> R.string.toolbox_layout_list
}

private fun ToolboxViewMode.descriptionRes(): Int = when (this) {
    ToolboxViewMode.CAPSULES -> R.string.ks_toolbox_layout_capsules_desc
    ToolboxViewMode.GRID -> R.string.ks_toolbox_layout_grid_desc
    ToolboxViewMode.LIST -> R.string.ks_toolbox_layout_list_desc
}

private fun ToolboxViewMode.icon(): ImageVector = when (this) {
    ToolboxViewMode.CAPSULES -> Icons.Outlined.ViewStream
    ToolboxViewMode.GRID -> Icons.Outlined.GridView
    ToolboxViewMode.LIST -> Icons.AutoMirrored.Outlined.FormatListBulleted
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
        "TTS 朗读 语音合成 清洗正则 音色 试听 语速 音调 WAV VITS text to speech preview voices",
    ),
    KiyoriToolboxSpeechSetting(
        R.string.kiyori_ai_settings_stt,
        R.string.kiyori_ai_settings_stt_desc,
        KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS,
        "STT ASR 语音识别 热词 短句 离线语音 Sherpa 识别结果 转写 听写 speech to text hotwords dictation",
    ),
)
