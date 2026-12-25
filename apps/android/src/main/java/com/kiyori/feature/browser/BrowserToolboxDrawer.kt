package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AddToHomeScreen
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.components.LocalKiyoriOpenBrowserPasswords
import com.kiyori.app.ai.components.LocalKiyoriOpenFileManager
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.runtime.browser.browser.BrowserImageMode
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer

private enum class BrowserToolboxSection(val title: String) {
    PAGE_ACTIONS("页面操作"),
    SAVE_AND_SHARE("保存与分享"),
    DISPLAY_AND_SECURITY("显示与安全"),
    EFFICIENCY_AND_DEBUG("效率与调试"),
}

private data class BrowserToolboxEntry(
    val label: String,
    val icon: ImageVector,
    val role: KiyoriIconRole,
    val section: BrowserToolboxSection,
    val enabled: Boolean = true,
    val active: Boolean = false,
    val statusBadge: String? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun BrowserToolboxDrawer(
    onDismiss: () -> Unit,
    onOpenAiDialogue: () -> Unit,
    pageTools: BrowserPageTools,
    onImageMode: () -> Unit,
    onOpenAppearanceSettings: () -> Unit,
    onSharePage: (() -> Unit)? = null,
    onCopyUrl: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val openFiles = LocalKiyoriOpenFileManager.current
    val openPasswords = LocalKiyoriOpenBrowserPasswords.current
    val browserSettings by WebSessionBrowserSettingsStore.getInstance(context).state.collectAsState()
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val imageModeActive = browserSettings.imageMode != BrowserImageMode.OFF
    val imageModeBadge = when (browserSettings.imageMode) {
        BrowserImageMode.WIFI_ONLY -> "智能"
        BrowserImageMode.ALWAYS -> "已开"
        BrowserImageMode.OFF -> null
    }

    // 保留 15 项工具的功能角色声明顺序（与 WebSessionEntryIdentityTest 角色契约严格一致），
    // 展示时按优化后的 4 个业务分组归入晨雾玻璃卡片，每行最多 5 个图标并支持超 5 自动换行。
    val entries = listOf(
        BrowserToolboxEntry("AI对话", Icons.AutoMirrored.Outlined.Chat, KiyoriIconRole.AI, BrowserToolboxSection.EFFICIENCY_AND_DEBUG, onClick = onOpenAiDialogue),
        BrowserToolboxEntry("文件管理", Icons.Outlined.Folder, KiyoriIconRole.FOLDER, BrowserToolboxSection.EFFICIENCY_AND_DEBUG, enabled = openFiles != null, onClick = { openFiles?.invoke() }),
        BrowserToolboxEntry("阅读模式", KiyoriActionIcons.reader, KiyoriIconRole.READING, BrowserToolboxSection.PAGE_ACTIONS, enabled = pageTools.hasPage, active = pageTools.selected == BrowserPageTool.READER, onClick = { pageTools.open(BrowserPageTool.READER) }),
        BrowserToolboxEntry("无图模式", Icons.Outlined.HideImage, KiyoriIconRole.READING, BrowserToolboxSection.DISPLAY_AND_SECURITY, active = imageModeActive, statusBadge = imageModeBadge, onClick = onImageMode),
        BrowserToolboxEntry("外观主题", Icons.Outlined.Palette, KiyoriIconRole.READING, BrowserToolboxSection.DISPLAY_AND_SECURITY, onClick = onOpenAppearanceSettings),
        BrowserToolboxEntry("密码管理", Icons.Outlined.Key, KiyoriIconRole.SECURITY, BrowserToolboxSection.DISPLAY_AND_SECURITY, enabled = openPasswords != null, onClick = { openPasswords?.invoke() }),
        BrowserToolboxEntry("网页翻译", Icons.Outlined.Translate, KiyoriIconRole.READING, BrowserToolboxSection.PAGE_ACTIONS, enabled = pageTools.hasPage, active = pageTools.selected == BrowserPageTool.TRANSLATE, onClick = { pageTools.open(BrowserPageTool.TRANSLATE) }),
        BrowserToolboxEntry("网页朗读", Icons.Outlined.RecordVoiceOver, KiyoriIconRole.AUDIO, BrowserToolboxSection.PAGE_ACTIONS, enabled = pageTools.hasPage, active = pageTools.selected == BrowserPageTool.SPEAK, onClick = { pageTools.open(BrowserPageTool.SPEAK) }),
        BrowserToolboxEntry("页内查找", Icons.Outlined.FindInPage, KiyoriIconRole.BROWSER, BrowserToolboxSection.PAGE_ACTIONS, enabled = pageTools.hasPage, active = pageTools.selected == BrowserPageTool.FIND, onClick = { pageTools.open(BrowserPageTool.FIND) }),
        BrowserToolboxEntry("控制台", Icons.Outlined.Terminal, KiyoriIconRole.TOOLS, BrowserToolboxSection.EFFICIENCY_AND_DEBUG, enabled = pageTools.hasPage, active = pageTools.selected == BrowserPageTool.CONSOLE, onClick = { pageTools.open(BrowserPageTool.CONSOLE) }),
        BrowserToolboxEntry("保存网页", Icons.Outlined.SaveAlt, KiyoriIconRole.DOWNLOAD, BrowserToolboxSection.SAVE_AND_SHARE, enabled = pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.SAVE_ARCHIVE) }),
        BrowserToolboxEntry("保存PDF", Icons.Outlined.PictureAsPdf, KiyoriIconRole.DANGER, BrowserToolboxSection.SAVE_AND_SHARE, enabled = pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.PDF) }),
        BrowserToolboxEntry("添加桌面", Icons.AutoMirrored.Outlined.AddToHomeScreen, KiyoriIconRole.ACCOUNT, BrowserToolboxSection.SAVE_AND_SHARE, enabled = pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.SHORTCUT) }),
        BrowserToolboxEntry("分享网页", Icons.Outlined.Share, KiyoriIconRole.LINK, BrowserToolboxSection.SAVE_AND_SHARE, enabled = pageTools.hasPage && onSharePage != null, onClick = { onSharePage?.invoke() }),
        BrowserToolboxEntry("复制链接", Icons.Outlined.ContentCopy, KiyoriIconRole.LINK, BrowserToolboxSection.SAVE_AND_SHARE, enabled = pageTools.hasPage && onCopyUrl != null, onClick = { onCopyUrl?.invoke() }),
    )

    KiyoriBrowserTheme {
        KiyoriModalBottomDrawer(
            onDismissRequest = {
                val action = pendingAction
                pendingAction = null
                onDismiss()
                action?.invoke()
            },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "工具箱",
                onClose = dismissDrawer,
                compact = true,
                scrollableContent = true,
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val fontScale = LocalDensity.current.fontScale
                    val columns = if (maxWidth < 330.dp || fontScale > 1.35f) 3 else 5
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BrowserToolboxSection.entries.forEach { section ->
                            val sectionItems = entries.filter { it.section == section }
                            if (sectionItems.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = section.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                    KiyoriGlassCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        cornerRadius = 18.dp,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            sectionItems.chunked(columns).forEach { rowItems ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    rowItems.forEach { item ->
                                                        BrowserToolboxTile(
                                                            entry = item,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = {
                                                                pendingAction = item.onClick
                                                                dismissDrawer()
                                                            },
                                                        )
                                                    }
                                                    repeat(columns - rowItems.size) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserToolboxTile(
    entry: BrowserToolboxEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val roleColors = resolveKiyoriIconColors(entry.role, MaterialTheme.colorScheme)
    val tileShape = KiyoriUiShapes.control
    val description = buildString {
        append(entry.label)
        if (entry.active) append("，已开启")
        if (!entry.enabled) append("，当前不可用")
    }

    Surface(
        modifier = modifier
            .heightIn(min = 74.dp)
            .alpha(if (entry.enabled) 1f else 0.38f)
            .kiyoriPressScale(interaction, enabled = entry.enabled)
            .clip(tileShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = entry.enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        shape = tileShape,
        color = if (entry.active) roleColors.container.copy(alpha = 0.42f) else Color.Transparent,
        border = if (entry.active) BorderStroke(KiyoriSurfaceTokens.outlineWidth, roleColors.icon.copy(alpha = 0.32f)) else null,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                WebSessionBrowserMenuIconBadge(
                    imageVector = entry.icon,
                    role = entry.role,
                    contentDescription = null,
                    containerSize = 40.dp,
                    iconSize = 20.dp,
                    shape = KiyoriUiShapes.control,
                    enabled = entry.enabled,
                    selected = entry.active,
                )
                if (entry.active) {
                    Box(
                        modifier = Modifier
                            .padding(2.dp)
                            .size(8.dp)
                            .background(roleColors.icon, CircleShape),
                    )
                }
            }
            Text(
                text = entry.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (entry.active) FontWeight.SemiBold else FontWeight.Medium,
                color = if (entry.active) roleColors.content else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
            if (!entry.statusBadge.isNullOrBlank()) {
                Text(
                    text = entry.statusBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = roleColors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(roleColors.container, KiyoriUiShapes.pill)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
}
