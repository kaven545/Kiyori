package com.kiyori.feature.settings.screens.appearance

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.design.theme.KiyoriBackdropGradient
import com.kiyori.design.theme.KiyoriBackdropPattern
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.KiyoriThemePackLibrary
import com.kiyori.design.theme.KiyoriThemePackLimits
import com.kiyori.design.theme.KiyoriThemePackValidationException
import com.kiyori.design.theme.KiyoriThemePreviewDraft
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.resolveKiyoriAppearance
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.components.KiyoriInlineBadge
import com.kiyori.ui.components.KiyoriStatusChip
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 声明式主题包与本地工坊库（对齐 DSH Go `theme_packs_section.dart`）：
 * - 默认晨雾玻璃 + 5 套内置主题包（纸墨书卷、竹韵青瓷、极夜终端、落樱手账、琥珀咖啡馆）+ 本地自创/导入主题包；
 * - 每行提供 36×36dp Canvas 微缩色卡（真实渐变、底纹、气泡与强调点）、状态徽章、一键实时预览、应用与更多菜单；
 * - 支持 SAF 安全导入 `.zip`（严格流式大小上限 + 校验失败绝不破坏当前已应用主题 + 同 ID 覆盖确认）与标准 `.zip` 导出。
 */
@Composable
internal fun KiyoriThemePacksSection(
    appliedConfig: KiyoriGlobalAppearanceConfig,
    previewDraft: KiyoriThemePreviewDraft?,
    userPacks: List<KiyoriThemePack>,
    packLibrary: KiyoriThemePackLibrary,
    onApplyPackId: (packId: String?, label: String) -> Unit,
    onPreviewPack: (KiyoriThemePack) -> Unit,
    onCancelPreview: () -> Unit,
    onOpenStudio: (initialPack: KiyoriThemePack?, editing: Boolean) -> Unit,
    onInspectJson: (KiyoriThemePack) -> Unit,
    onRequestDeletePack: (KiyoriThemePack) -> Unit,
    onImportSuccess: (pack: KiyoriThemePack, replaced: Boolean) -> Unit,
    onImportRequiresOverwrite: (publicId: String, zipBytes: ByteArray) -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)

    var busy by remember { mutableStateOf(false) }
    var pendingExportPack by remember { mutableStateOf<KiyoriThemePack?>(null) }

    val activePackId = appliedConfig.activeThemePackId
    val previewPackId = previewDraft?.previewPack?.id ?: previewDraft?.config?.activeThemePackId

    // SAF 导入 .zip（先有界读入内存，再走 KiyoriThemePackLibrary 严格校验）
    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val readResult = withContext(Dispatchers.IO) {
                    readBoundedUriBytes(
                        context = context,
                        uri = uri,
                        maxBytes = KiyoriThemePackLimits.TOTAL_ASSET_BYTE_CAP +
                            KiyoriThemePackLimits.THEME_JSON_BYTE_CAP + 1024 * 1024,
                    )
                }
                val zipBytes = readResult.getOrElse { err ->
                    onMessage(err.message ?: "读取压缩包失败")
                    return@launch
                }
                val installResult = runCatching {
                    withContext(Dispatchers.IO) {
                        packLibrary.installZipBytes(zipBytes, replaceExisting = false)
                    }
                }
                installResult.onSuccess { installed ->
                    onImportSuccess(installed, false)
                }.onFailure { err ->
                    if (err is KiyoriThemePackValidationException && err.code == "theme-exists") {
                        onImportRequiresOverwrite(err.detail ?: "custom", zipBytes)
                    } else if (err is KiyoriThemePackValidationException) {
                        onMessage(themePackValidationMessage(err))
                    } else {
                        onMessage("导入失败：${err.message ?: "无法解析主题压缩包"}")
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    // SAF 导出标准 .zip
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        val pack = pendingExportPack
        pendingExportPack = null
        if (uri == null || pack == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val exportResult = runCatching {
                    withContext(Dispatchers.IO) {
                        val bytes = packLibrary.exportPackZipBytes(pack)
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(bytes)
                            os.flush()
                        } ?: error("无法打开目标导出文件")
                    }
                }
                exportResult.onSuccess {
                    val fileId = KiyoriThemePack.publicThemeIdFor(pack.id)
                    onMessage("已导出主题包 $fileId.zip")
                }.onFailure { err ->
                    val msg = (err as? KiyoriThemePackValidationException)
                        ?.let(::themePackValidationMessage)
                        ?: "导出失败：${err.message ?: "存储写入错误"}"
                    onMessage(msg)
                }
            } finally {
                busy = false
            }
        }
    }

    fun triggerExport(pack: KiyoriThemePack) {
        if (busy) return
        pendingExportPack = pack
        val publicId = KiyoriThemePack.publicThemeIdFor(pack.id)
        exportZipLauncher.launch("$publicId.zip")
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // ── 1. 内置主题包列表（默认晨雾 + 5 套内置风格） ────────────────────────
        KiyoriSettingsSection(
            title = "主题包与创意工坊",
            footer = "「预览」仅在当前会话临时呈现，不写入配置；点击「应用」或行主体才会保存并同步至全应用。",
        ) {
            // 默认晨雾玻璃行
            DefaultMistPackRow(
                isApplied = activePackId == null,
                isPreviewing = previewDraft != null && previewPackId == null,
                isDark = isDark,
                config = appliedConfig,
                onApply = { onApplyPackId(null, "晨雾玻璃（默认）") },
                onCancelPreview = onCancelPreview,
            )

            KiyoriThemePack.builtIns.forEach { pack ->
                KiyoriSettingsRowDivider(hasLeadingIcon = true)
                ThemePackLibraryRow(
                    pack = pack,
                    isApplied = activePackId == pack.id,
                    isPreviewing = previewPackId == pack.id,
                    isBuiltIn = true,
                    isDark = isDark,
                    busy = busy,
                    onApply = { onApplyPackId(pack.id, pack.displayName("zh")) },
                    onPreview = { onPreviewPack(pack) },
                    onCancelPreview = onCancelPreview,
                    onRemixOrEdit = { onOpenStudio(pack, false) },
                    onExportZip = { triggerExport(pack) },
                    onInspectJson = { onInspectJson(pack) },
                    onDelete = null,
                )
            }
        }

        // ── 2. 本地自创与导入主题包 ─────────────────────────────────────────────
        KiyoriSettingsSection(
            title = if (userPacks.isEmpty()) "本地自定义主题包" else "本地自定义主题包（${userPacks.size}）",
        ) {
            if (userPacks.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "尚未保存自定义主题包",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "可基于任意内置风格在工坊中创作，或从本地导入标准 .zip 主题包。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                userPacks.forEachIndexed { index, pack ->
                    if (index > 0) {
                        KiyoriSettingsRowDivider(hasLeadingIcon = true)
                    }
                    ThemePackLibraryRow(
                        pack = pack,
                        isApplied = activePackId == pack.id,
                        isPreviewing = previewPackId == pack.id,
                        isBuiltIn = false,
                        isDark = isDark,
                        busy = busy,
                        onApply = { onApplyPackId(pack.id, pack.displayName("zh")) },
                        onPreview = { onPreviewPack(pack) },
                        onCancelPreview = onCancelPreview,
                        onRemixOrEdit = { onOpenStudio(pack, true) },
                        onExportZip = { triggerExport(pack) },
                        onInspectJson = { onInspectJson(pack) },
                        onDelete = { onRequestDeletePack(pack) },
                    )
                }
            }

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            // 创作 / 导入 / 导出操作区
            KiyoriSettingsNavRow(
                title = "创建自定义主题包",
                subtitle = "实时多界面预览 · 自由组合深浅色相、材质底纹、圆角形态与排版",
                icon = Icons.Outlined.Palette,
                tinted = false,
                enabled = !busy,
                onClick = {
                    val starter = activePackId?.let { id ->
                        KiyoriThemePack.builtInById(id) ?: userPacks.firstOrNull { it.id == id }
                    }
                    onOpenStudio(starter, false)
                },
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = true)

            KiyoriSettingsNavRow(
                title = "导入主题包 (.zip)",
                subtitle = "校验标准 schema 1 theme.json 与内嵌图片/字体，失败不改动原外观",
                icon = Icons.Outlined.Download,
                tinted = false,
                enabled = !busy,
                trailing = if (busy) {
                    {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                } else {
                    null
                },
                onClick = {
                    importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                },
            )

            val exportableCurrent = remember(activePackId, userPacks) {
                activePackId?.let { id ->
                    KiyoriThemePack.builtInById(id) ?: userPacks.firstOrNull { it.id == id }
                }
            }
            if (exportableCurrent != null) {
                KiyoriSettingsRowDivider(hasLeadingIcon = true)
                KiyoriSettingsNavRow(
                    title = "导出当前主题包 (.zip)",
                    subtitle = "导出「${exportableCurrent.displayName("zh")}」的完整展开配置与资源",
                    icon = Icons.Outlined.FileUpload,
                    tinted = false,
                    enabled = !busy,
                    onClick = { triggerExport(exportableCurrent) },
                )
            }
        }
    }
}

@Composable
private fun DefaultMistPackRow(
    isApplied: Boolean,
    isPreviewing: Boolean,
    isDark: Boolean,
    config: KiyoriGlobalAppearanceConfig,
    onApply: () -> Unit,
    onCancelPreview: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalKiyoriSettingsColors.current
    val resolved = remember(config, isDark) {
        resolveKiyoriAppearance(
            config = config.copy(activeThemePackId = null),
            isDark = isDark,
            activePack = null,
        )
    }
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .background(if (isApplied && !isPreviewing) scheme.primary.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClick = onApply,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ThemePackMiniSwatch(
            backdropTop = resolved.mistBackdropColors.backdropTop,
            backdropBottom = resolved.mistBackdropColors.backdropBottom,
            bubbleColor = if (isDark) resolved.accent.bubbleDark else resolved.accent.bubble,
            seedColor = resolved.accent.seedFor(isDark),
            hairlineColor = resolved.mistBackdropColors.cardHairline,
            pattern = KiyoriBackdropPattern.NONE,
            gradient = KiyoriBackdropGradient.VERTICAL,
            selected = isApplied || isPreviewing,
            isDark = isDark,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "晨雾玻璃（默认）",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isApplied) FontWeight.SemiBold else FontWeight.Medium,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                KiyoriInlineBadge(text = "默认", tone = KiyoriSemanticTone.BLUE)
                if (isApplied && !isPreviewing) {
                    KiyoriInlineBadge(text = "已应用", tone = KiyoriSemanticTone.GREEN)
                }
            }
            Text(
                text = "半透明磨砂玻璃与 OKLCH 环境光晕，遵循上方配色、材质与圆角设定",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isPreviewing) {
            TextButton(onClick = onCancelPreview) {
                Text("取消预览")
            }
        } else if (isApplied) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "已应用",
                tint = scheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemePackLibraryRow(
    pack: KiyoriThemePack,
    isApplied: Boolean,
    isPreviewing: Boolean,
    isBuiltIn: Boolean,
    isDark: Boolean,
    busy: Boolean,
    onApply: () -> Unit,
    onPreview: () -> Unit,
    onCancelPreview: () -> Unit,
    onRemixOrEdit: () -> Unit,
    onExportZip: () -> Unit,
    onInspectJson: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalKiyoriSettingsColors.current
    val resolved = remember(pack, isDark) {
        resolveKiyoriAppearance(
            config = KiyoriGlobalAppearanceConfig(activeThemePackId = pack.id),
            isDark = isDark,
            activePack = pack,
        )
    }
    var menuExpanded by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }

    val subtitle = remember(pack) {
        pack.description.ifBlank {
            buildList {
                add(surfacePresetLabel(pack.surfaces.preset))
                if (pack.surfaces.pattern != KiyoriBackdropPattern.NONE) {
                    add(backdropPatternLabel(pack.surfaces.pattern))
                }
                if (pack.typography.readingFont != "system") {
                    add(fontRoleLabel(pack.typography.readingFont))
                }
                addAll(pack.tags)
            }.joinToString(" · ")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                when {
                    isPreviewing -> scheme.primaryContainer.copy(alpha = 0.25f)
                    isApplied -> scheme.primary.copy(alpha = 0.06f)
                    else -> Color.Transparent
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = !busy,
                role = Role.Button,
                onClick = onApply,
            )
            .alpha(if (busy) 0.55f else 1f)
            .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThemePackMiniSwatch(
                backdropTop = resolved.mistBackdropColors.backdropTop,
                backdropBottom = resolved.mistBackdropColors.backdropBottom,
                bubbleColor = if (isDark) resolved.accent.bubbleDark else resolved.accent.bubble,
                seedColor = resolved.accent.seedFor(isDark),
                hairlineColor = resolved.mistBackdropColors.cardHairline,
                pattern = pack.surfaces.pattern,
                gradient = pack.surfaces.backdropGradient,
                selected = isApplied || isPreviewing,
                isDark = isDark,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = pack.displayName("zh"),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isApplied || isPreviewing) FontWeight.SemiBold else FontWeight.Medium,
                        color = colors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KiyoriInlineBadge(
                        text = if (isBuiltIn) "内置" else "本地",
                        tone = if (isBuiltIn) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.PURPLE,
                    )
                    KiyoriInlineBadge(
                        text = surfacePresetLabel(pack.surfaces.preset),
                        tone = null,
                    )
                    if (isApplied) {
                        KiyoriInlineBadge(text = "已应用", tone = KiyoriSemanticTone.GREEN)
                    }
                    if (isPreviewing) {
                        KiyoriInlineBadge(text = "预览中", tone = KiyoriSemanticTone.ORANGE)
                    }
                }

                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 更多菜单（编辑/复制、导出 ZIP、查看 JSON、删除）
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = !busy,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "更多操作",
                        tint = colors.secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(if (isBuiltIn) "基于此复制创作" else "在工坊中编辑") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            menuExpanded = false
                            onRemixOrEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("导出主题包 (.zip)") },
                        leadingIcon = {
                            Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            menuExpanded = false
                            onExportZip()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("查看 theme.json") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            menuExpanded = false
                            onInspectJson()
                        },
                    )
                    if (onDelete != null) {
                        DropdownMenuItem(
                            text = { Text("删除本地主题包", color = scheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = scheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }

        // 紧凑直接操作条（实时预览 / 取消预览 + 应用）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 48.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPreviewing) {
                FilledTonalButton(
                    onClick = onApply,
                    enabled = !busy,
                    shape = KiyoriUiShapes.pill,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("应用此主题", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = onCancelPreview,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("取消预览", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                if (!isApplied) {
                    TextButton(
                        onClick = onPreview,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("预览", style = MaterialTheme.typography.labelMedium)
                    }
                    FilledTonalButton(
                        onClick = onApply,
                        enabled = !busy,
                        shape = KiyoriUiShapes.pill,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                        ),
                    ) {
                        Text("应用", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    KiyoriStatusChip(
                        text = "当前生效",
                        tone = KiyoriSemanticTone.GREEN,
                        icon = Icons.Outlined.Check,
                    )
                }
            }
        }
    }
}

/**
 * 36×36dp Canvas 超椭圆主题包微缩色卡：
 * 真实绘制背景渐变、底纹示意、气泡色块、主色圆点与发丝描边。
 */
@Composable
internal fun ThemePackMiniSwatch(
    backdropTop: Color,
    backdropBottom: Color,
    bubbleColor: Color,
    seedColor: Color,
    hairlineColor: Color,
    pattern: KiyoriBackdropPattern,
    gradient: KiyoriBackdropGradient,
    selected: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(36.dp)) {
        val cornerPx = 10.dp.toPx()
        val rect = Rect(Offset.Zero, size)
        val clip = Path().apply {
            addRoundRect(RoundRect(rect, CornerRadius(cornerPx, cornerPx)))
        }

        clipPath(clip) {
            val brush = when (gradient) {
                KiyoriBackdropGradient.VERTICAL -> Brush.verticalGradient(listOf(backdropTop, backdropBottom))
                KiyoriBackdropGradient.HORIZONTAL -> Brush.horizontalGradient(listOf(backdropTop, backdropBottom))
                KiyoriBackdropGradient.DIAGONAL -> Brush.linearGradient(
                    colors = listOf(backdropTop, backdropBottom),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                KiyoriBackdropGradient.RADIAL -> Brush.radialGradient(
                    colors = listOf(backdropTop, backdropBottom),
                    center = Offset(size.width * 0.5f, size.height * 0.3f),
                    radius = max(size.width, size.height),
                )
            }
            drawRect(brush = brush)

            // 微妙底纹提示
            if (pattern != KiyoriBackdropPattern.NONE) {
                val pColor = (if (isDark) Color.White else Color.Black).copy(alpha = 0.12f)
                when (pattern) {
                    KiyoriBackdropPattern.GRID -> {
                        val s = size.width / 4f
                        for (i in 1..3) {
                            drawLine(pColor, Offset(s * i, 0f), Offset(s * i, size.height), strokeWidth = 0.7f)
                            drawLine(pColor, Offset(0f, s * i), Offset(size.width, s * i), strokeWidth = 0.7f)
                        }
                    }
                    KiyoriBackdropPattern.DOTS, KiyoriBackdropPattern.GRAIN -> {
                        val s = size.width / 4f
                        for (x in 1..3) {
                            for (y in 1..3) {
                                drawCircle(pColor, radius = 0.9f, center = Offset(s * x, s * y))
                            }
                        }
                    }
                    else -> {
                        val s = size.height / 4f
                        for (i in 1..3) {
                            drawLine(pColor, Offset(0f, s * i), Offset(size.width, s * i), strokeWidth = 0.7f)
                        }
                    }
                }
            }

            // 右上用户气泡条
            val pad = 5.dp.toPx()
            val bubbleW = size.width * 0.44f
            val bubbleH = 7.dp.toPx()
            drawRoundRect(
                color = bubbleColor,
                topLeft = Offset(size.width - pad - bubbleW, pad),
                size = Size(bubbleW, bubbleH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
            drawRoundRect(
                color = seedColor.copy(alpha = 0.32f),
                topLeft = Offset(size.width - pad - bubbleW, pad),
                size = Size(bubbleW, bubbleH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 0.6.dp.toPx()),
            )

            // 底部主色圆点 + 回复线
            val dotR = 3.5.dp.toPx()
            val bottomY = size.height - pad - dotR
            drawCircle(
                color = seedColor,
                radius = dotR,
                center = Offset(pad + dotR, bottomY),
            )
            val lineX = pad + dotR * 2f + 3.dp.toPx()
            val lineW = (size.width - pad - lineX).coerceAtLeast(4f)
            drawRoundRect(
                color = (if (isDark) Color.White else Color.Black).copy(alpha = 0.24f),
                topLeft = Offset(lineX, bottomY - 1.8.dp.toPx()),
                size = Size(lineW, 3.6.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
        }

        // 外边框
        val strokeW = if (selected) 1.8.dp.toPx() else 0.9.dp.toPx()
        val half = strokeW / 2f
        drawRoundRect(
            color = if (selected) seedColor else hairlineColor.copy(alpha = 0.85f),
            topLeft = Offset(half, half),
            size = Size(size.width - strokeW, size.height - strokeW),
            cornerRadius = CornerRadius(cornerPx - half, cornerPx - half),
            style = Stroke(width = strokeW),
        )
    }
}

private fun readBoundedUriBytes(
    context: android.content.Context,
    uri: Uri,
    maxBytes: Int,
): Result<ByteArray> = runCatching {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("无法读取所选压缩包文件")
    input.use { stream ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw KiyoriThemePackValidationException("theme-asset-too-large", "archive")
            }
            out.write(buf, 0, read)
        }
        out.toByteArray()
    }
}
