package com.kiyori.feature.settings.screens.theme

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.data.preferences.PortableThemeScheme
import com.kiyori.data.preferences.ThemeSchemeCatalog
import com.kiyori.data.preferences.ThemeSchemeImportResult
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.AssistantInlineBanner
import com.kiyori.feature.settings.components.AssistantStatusPill
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 主题方案库（A5）：
 * 借鉴 Obsidian 主题管理理念，将「浏览实时预览」与「应用方案」解耦。
 * 仅持久化与交换可迁移样式字段，绝不导出或导入本地图片/头像/字体文件路径或凭据。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeSettingsSchemesTab(
    shared: ThemeSettingsShared,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val colors = LocalKiyoriSettingsColors.current
    val customSchemes by shared.preferencesManager.customThemeSchemesFlow.collectAsState(initial = emptyList())
    val builtInSchemes = ThemeSchemeCatalog.builtInSchemes
    val allSchemes = remember(customSchemes) { builtInSchemes + customSchemes }

    var previewSchemeId by rememberSaveable { mutableStateOf(ThemeSchemeCatalog.PRESET_DAYLIGHT_ID) }
    val previewScheme = remember(allSchemes, previewSchemeId) {
        allSchemes.firstOrNull { it.id == previewSchemeId } ?: builtInSchemes.first()
    }

    var busy by remember { mutableStateOf(false) }
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var saveNameDraft by rememberSaveable { mutableStateOf("") }
    var renamingSchemeId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameDraft by rememberSaveable { mutableStateOf("") }
    var deletingSchemeId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingApplyScheme by remember { mutableStateOf<PortableThemeScheme?>(null) }
    var applyIncludeGlobalThemeAndFont by remember { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var importJsonDraft by rememberSaveable { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }

    fun displayTitle(scheme: PortableThemeScheme): String = when (scheme.id) {
        ThemeSchemeCatalog.PRESET_DAYLIGHT_ID -> resources.getString(R.string.ki_theme_schemes_preset_daylight)
        ThemeSchemeCatalog.PRESET_MIDNIGHT_ID -> resources.getString(R.string.ki_theme_schemes_preset_midnight)
        ThemeSchemeCatalog.PRESET_WARM_PAPER_ID -> resources.getString(R.string.ki_theme_schemes_preset_warm_paper)
        ThemeSchemeCatalog.PRESET_AURORA_ID -> resources.getString(R.string.ki_theme_schemes_preset_aurora)
        else -> scheme.name
    }

    fun displaySubtitle(scheme: PortableThemeScheme): String? = when (scheme.id) {
        ThemeSchemeCatalog.PRESET_DAYLIGHT_ID -> resources.getString(R.string.ki_theme_schemes_preset_daylight_desc)
        ThemeSchemeCatalog.PRESET_MIDNIGHT_ID -> resources.getString(R.string.ki_theme_schemes_preset_midnight_desc)
        ThemeSchemeCatalog.PRESET_WARM_PAPER_ID -> resources.getString(R.string.ki_theme_schemes_preset_warm_paper_desc)
        ThemeSchemeCatalog.PRESET_AURORA_ID -> resources.getString(R.string.ki_theme_schemes_preset_aurora_desc)
        else -> null
    }

    fun copySchemeJson(scheme: PortableThemeScheme) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val encoded = ThemeSchemeCatalog.encodePortableJson(scheme.copy(name = displayTitle(scheme)))
        clipboard?.setPrimaryClip(ClipData.newPlainText("kiyori_theme_scheme", encoded))
        shared.onFeedback(resources.getString(R.string.ki_theme_schemes_exported))
    }

    fun requestApplyScheme(scheme: PortableThemeScheme) {
        if (busy) return
        applyIncludeGlobalThemeAndFont = false
        pendingApplyScheme = scheme
    }

    fun applyScheme(scheme: PortableThemeScheme, applyGlobalThemeAndFont: Boolean) {
        if (busy) return
        busy = true
        val title = displayTitle(scheme)
        shared.scope.launch {
            try {
                shared.saveThemeSettingsWithCharacterCard {
                    shared.preferencesManager.applyPortableThemeScheme(
                        scheme = scheme,
                        applyGlobalThemeAndFont = applyGlobalThemeAndFont,
                    )
                }
                shared.onFeedback(resources.getString(R.string.ki_theme_schemes_applied, title))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                shared.onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
            } finally {
                busy = false
            }
        }
    }

    fun duplicateScheme(scheme: PortableThemeScheme) {
        if (busy) return
        if (customSchemes.size >= PortableThemeScheme.MAX_CUSTOM_SCHEMES) {
            shared.onFeedback(
                resources.getString(R.string.ki_theme_schemes_limit_reached, PortableThemeScheme.MAX_CUSTOM_SCHEMES),
            )
            return
        }
        val copyName = "${displayTitle(scheme)} ${resources.getString(R.string.ki_theme_schemes_copy_suffix)}"
        val duplicated = scheme.copy(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = copyName,
            builtIn = false,
        ).sanitized(forceCustom = true)
        busy = true
        shared.scope.launch {
            try {
                shared.preferencesManager.saveCustomThemeSchemes(listOf(duplicated) + customSchemes)
                previewSchemeId = duplicated.id
                shared.onFeedback(resources.getString(R.string.ki_theme_schemes_duplicated, duplicated.name))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                shared.onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
            } finally {
                busy = false
            }
        }
    }

    // 1. 实时无副作用预览卡（复用 ThemeSnapshotPreview）
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.ki_theme_schemes_preview_title),
        subtitle = stringResource(R.string.ki_theme_schemes_preview_subtitle),
        icon = Icons.Outlined.Style,
        iconTone = KiyoriSemanticTone.PINK,
        trailingHeader = {
            AssistantStatusPill(
                text = stringResource(R.string.ki_theme_schemes_previewing_badge, displayTitle(previewScheme)),
                tone = KiyoriSemanticTone.BLUE,
                showDot = true,
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThemeSnapshotPreview(
                snapshot = remember(previewScheme) { previewScheme.toPreviewSnapshot() },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { requestApplyScheme(previewScheme) },
                    enabled = !busy,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ki_theme_schemes_apply),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = {
                        saveNameDraft = ""
                        showSaveDialog = true
                    },
                    enabled = !busy,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ki_theme_schemes_save_current),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { copySchemeJson(previewScheme) },
                    enabled = !busy,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ki_theme_schemes_export_json),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = {
                        importJsonDraft = ""
                        importError = null
                        showImportDialog = true
                    },
                    enabled = !busy,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ki_theme_schemes_import_json),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AssistantInlineBanner(
                message = stringResource(R.string.ki_theme_schemes_portable_note),
                tone = KiyoriSemanticTone.BLUE,
            )
        }
    }

    // 2. 内置精选方案
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.ki_theme_schemes_builtin_section),
        icon = Icons.Outlined.AutoAwesome,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        builtInSchemes.forEachIndexed { index, scheme ->
            if (index > 0) KiyoriSettingsSectionDivider()
            ThemeSchemeRow(
                scheme = scheme,
                title = displayTitle(scheme),
                subtitle = displaySubtitle(scheme),
                selected = scheme.id == previewScheme.id,
                enabled = !busy,
                onSelect = { previewSchemeId = scheme.id },
                onApply = { requestApplyScheme(scheme) },
                onCopyJson = { copySchemeJson(scheme) },
                onDuplicate = { duplicateScheme(scheme) },
                onRename = null,
                onDelete = null,
            )
        }
    }

    // 3. 自定义方案列表
    KiyoriSettingsSectionCard(
        title = stringResource(
            R.string.ki_theme_schemes_custom_section,
            customSchemes.size,
            PortableThemeScheme.MAX_CUSTOM_SCHEMES,
        ),
        icon = Icons.Outlined.Palette,
        iconTone = KiyoriSemanticTone.PURPLE,
    ) {
        if (customSchemes.isEmpty()) {
            Text(
                text = stringResource(R.string.ki_theme_schemes_custom_empty),
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        } else {
            customSchemes.forEachIndexed { index, scheme ->
                if (index > 0) KiyoriSettingsSectionDivider()
                ThemeSchemeRow(
                    scheme = scheme,
                    title = scheme.name,
                    subtitle = null,
                    selected = scheme.id == previewScheme.id,
                    enabled = !busy,
                    onSelect = { previewSchemeId = scheme.id },
                    onApply = { requestApplyScheme(scheme) },
                    onCopyJson = { copySchemeJson(scheme) },
                    onDuplicate = { duplicateScheme(scheme) },
                    onRename = {
                        renamingSchemeId = scheme.id
                        renameDraft = scheme.name
                    },
                    onDelete = { deletingSchemeId = scheme.id },
                )
            }
        }
    }

    // 应用方案作用范围确认（默认仅应用对话样式，不覆盖全局明暗与字号）
    pendingApplyScheme?.let { scheme ->
        val safe = remember(scheme) { scheme.sanitized() }
        val modeLabel = when {
            safe.useSystemTheme -> stringResource(R.string.kiyori_appearance_summary_follow_system)
            safe.themeMode == UserPreferencesManager.THEME_MODE_DARK ->
                stringResource(R.string.kiyori_appearance_summary_dark)
            else -> stringResource(R.string.kiyori_appearance_summary_light)
        }
        val fontPercent = (safe.fontScale * 100f).roundToInt()
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) pendingApplyScheme = null },
            title = {
                Text(stringResource(R.string.theme_scheme_apply_dialog_title, displayTitle(scheme)))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.theme_scheme_apply_dialog_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                    )
                    val applyMist = com.kiyori.design.theme.kiyoriMistBackdropColors()
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = applyMist.sunkenFill,
                        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, applyMist.cardHairline),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.theme_scheme_apply_include_global),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.theme_scheme_apply_global_diff,
                                        modeLabel,
                                        fontPercent,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                            Switch(
                                checked = applyIncludeGlobalThemeAndFont,
                                onCheckedChange = { applyIncludeGlobalThemeAndFont = it },
                                enabled = !busy,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        val includeGlobal = applyIncludeGlobalThemeAndFont
                        pendingApplyScheme = null
                        applyScheme(scheme, applyGlobalThemeAndFont = includeGlobal)
                    },
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(stringResource(R.string.theme_scheme_apply_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { pendingApplyScheme = null },
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // 保存当前样式为方案
    if (showSaveDialog) {
        val atLimit = customSchemes.size >= PortableThemeScheme.MAX_CUSTOM_SCHEMES
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) showSaveDialog = false },
            title = { Text(stringResource(R.string.ki_theme_schemes_save_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (atLimit) {
                        AssistantInlineBanner(
                            message = stringResource(
                                R.string.ki_theme_schemes_limit_reached,
                                PortableThemeScheme.MAX_CUSTOM_SCHEMES,
                            ),
                            tone = KiyoriSemanticTone.RED,
                        )
                    }
                    KiyoriOutlinedTextField(
                        value = saveNameDraft,
                        onValueChange = { saveNameDraft = it.take(PortableThemeScheme.MAX_NAME_LENGTH) },
                        label = { Text(stringResource(R.string.ki_theme_schemes_name_label)) },
                        placeholder = { Text(stringResource(R.string.ki_theme_schemes_name_hint)) },
                        singleLine = true,
                        enabled = !busy && !atLimit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.ki_theme_schemes_portable_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && !atLimit && saveNameDraft.isNotBlank(),
                    onClick = {
                        val targetName = saveNameDraft.trim()
                        busy = true
                        shared.scope.launch {
                            try {
                                val snapshot = when (val prompt = shared.activePrompt) {
                                    is ActivePrompt.CharacterGroup ->
                                        shared.preferencesManager.resolveThemePreferenceSnapshot(characterGroupId = prompt.id)
                                    is ActivePrompt.CharacterCard ->
                                        shared.preferencesManager.resolveThemePreferenceSnapshot(characterCardId = prompt.id)
                                }
                                val created = PortableThemeScheme.fromSnapshot(snapshot, targetName)
                                shared.preferencesManager.saveCustomThemeSchemes(listOf(created) + customSchemes)
                                previewSchemeId = created.id
                                showSaveDialog = false
                                shared.onFeedback(resources.getString(R.string.ki_theme_schemes_saved, created.name))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                shared.onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showSaveDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // 重命名方案
    renamingSchemeId?.let { id ->
        val target = customSchemes.firstOrNull { it.id == id }
        if (target != null) {
            KiyoriAlertDialog(
                onDismissRequest = { if (!busy) renamingSchemeId = null },
                title = { Text(stringResource(R.string.ki_theme_schemes_rename_title)) },
                text = {
                    KiyoriOutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it.take(PortableThemeScheme.MAX_NAME_LENGTH) },
                        label = { Text(stringResource(R.string.ki_theme_schemes_name_label)) },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !busy && renameDraft.isNotBlank(),
                        onClick = {
                            val clean = renameDraft.trim()
                            busy = true
                            shared.scope.launch {
                                try {
                                    val updated = customSchemes.map {
                                        if (it.id == id) it.copy(name = clean).sanitized(forceCustom = true) else it
                                    }
                                    shared.preferencesManager.saveCustomThemeSchemes(updated)
                                    renamingSchemeId = null
                                    shared.onFeedback(resources.getString(R.string.ki_theme_schemes_saved, clean))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    shared.onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.save)) }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { renamingSchemeId = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }

    // 导入方案 JSON
    if (showImportDialog) {
        val atLimit = customSchemes.size >= PortableThemeScheme.MAX_CUSTOM_SCHEMES
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) showImportDialog = false },
            title = { Text(stringResource(R.string.ki_theme_schemes_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (atLimit) {
                        AssistantInlineBanner(
                            message = stringResource(
                                R.string.ki_theme_schemes_limit_reached,
                                PortableThemeScheme.MAX_CUSTOM_SCHEMES,
                            ),
                            tone = KiyoriSemanticTone.RED,
                        )
                    }
                    KiyoriOutlinedTextField(
                        value = importJsonDraft,
                        onValueChange = {
                            importJsonDraft = it
                            importError = null
                        },
                        label = { Text(stringResource(R.string.ki_theme_schemes_import_label)) },
                        singleLine = false,
                        minLines = 4,
                        maxLines = 8,
                        enabled = !busy && !atLimit,
                        isError = importError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    importError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        text = stringResource(R.string.ki_theme_schemes_portable_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && !atLimit && importJsonDraft.isNotBlank(),
                    onClick = {
                        when (val decoded = ThemeSchemeCatalog.decodePortableJson(importJsonDraft)) {
                            is ThemeSchemeImportResult.Invalid -> {
                                importError = resources.getString(R.string.ki_theme_schemes_import_invalid)
                            }
                            is ThemeSchemeImportResult.Success -> {
                                busy = true
                                shared.scope.launch {
                                    try {
                                        shared.preferencesManager.saveCustomThemeSchemes(
                                            listOf(decoded.scheme) + customSchemes,
                                        )
                                        previewSchemeId = decoded.scheme.id
                                        showImportDialog = false
                                        shared.onFeedback(
                                            resources.getString(R.string.ki_theme_schemes_import_success, decoded.scheme.name),
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        importError = resources.getString(R.string.kiyori_settings_operation_failed)
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.ki_theme_schemes_import_json)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showImportDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // 删除方案确认
    deletingSchemeId?.let { id ->
        val target = customSchemes.firstOrNull { it.id == id }
        if (target != null) {
            KiyoriConfirmDialog(
                title = stringResource(R.string.ki_theme_schemes_delete),
                message = stringResource(R.string.ki_theme_schemes_delete_confirm, target.name),
                confirmText = stringResource(R.string.delete),
                dismissText = stringResource(R.string.cancel),
                destructive = true,
                busy = busy,
                onDismiss = { deletingSchemeId = null },
                onConfirm = {
                    busy = true
                    shared.scope.launch {
                        try {
                            shared.preferencesManager.saveCustomThemeSchemes(customSchemes.filterNot { it.id == id })
                            if (previewSchemeId == id) previewSchemeId = ThemeSchemeCatalog.PRESET_DAYLIGHT_ID
                            deletingSchemeId = null
                            shared.onFeedback(resources.getString(R.string.ki_theme_schemes_deleted, target.name))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            shared.onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeSchemeRow(
    scheme: PortableThemeScheme,
    title: String,
    subtitle: String?,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onApply: () -> Unit,
    onCopyJson: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val colors = LocalKiyoriSettingsColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val primarySwatch = when {
        scheme.useSystemTheme -> Color(0xFF4A78D6)
        scheme.themeMode == UserPreferencesManager.THEME_MODE_DARK -> Color(0xFF1E2430)
        else -> Color(0xFFF3F6FB)
    }
    val userSwatch = scheme.bubbleUserBubbleColor?.let { Color(it) } ?: colors.accent
    val aiSwatch = scheme.bubbleAiBubbleColor?.let { Color(it) }
        ?: if (scheme.themeMode == UserPreferencesManager.THEME_MODE_DARK) Color(0xFF2A303E) else Color(0xFFE7ECF4)

    val modeLabel = stringResource(
        when {
            scheme.useSystemTheme -> R.string.kiyori_appearance_summary_follow_system
            scheme.themeMode == UserPreferencesManager.THEME_MODE_DARK -> R.string.kiyori_appearance_summary_dark
            else -> R.string.kiyori_appearance_summary_light
        },
    )
    val styleLabel = stringResource(
        if (scheme.chatStyle == UserPreferencesManager.CHAT_STYLE_BUBBLE) {
            R.string.kiyori_appearance_summary_bubble
        } else {
            R.string.kiyori_appearance_summary_classic
        },
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect),
        color = if (selected) colors.accent.copy(alpha = 0.08f) else Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 三色微缩色卡
            Surface(
                shape = KiyoriUiShapes.control,
                color = primarySwatch,
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 0.8.dp,
                    color = if (selected) colors.accent else colors.divider,
                ),
                modifier = Modifier.size(44.dp),
            ) {
                Row(
                    modifier = Modifier.padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(userSwatch))
                    Box(Modifier.size(12.dp).clip(CircleShape).background(aiSwatch))
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) colors.accent else colors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AssistantStatusPill(
                        text = stringResource(
                            if (scheme.builtIn) R.string.ki_theme_schemes_builtin_badge
                            else R.string.ki_theme_schemes_custom_badge,
                        ),
                        tone = if (scheme.builtIn) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.PURPLE,
                    )
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "$modeLabel · $styleLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.secondaryText,
                )
            }

            Box {
                IconButton(enabled = enabled, onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = title,
                        tint = colors.secondaryText,
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        text = { Text(stringResource(R.string.ki_theme_schemes_apply)) },
                        onClick = { menuExpanded = false; onApply() },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        text = { Text(stringResource(R.string.ki_theme_schemes_export_json)) },
                        onClick = { menuExpanded = false; onCopyJson() },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        text = { Text(stringResource(R.string.ki_theme_schemes_duplicate)) },
                        onClick = { menuExpanded = false; onDuplicate() },
                    )
                    if (onRename != null) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            text = { Text(stringResource(R.string.ki_theme_schemes_rename)) },
                            onClick = { menuExpanded = false; onRename() },
                        )
                    }
                    if (onDelete != null) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            text = { Text(stringResource(R.string.ki_theme_schemes_delete), color = MaterialTheme.colorScheme.error) },
                            onClick = { menuExpanded = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}
