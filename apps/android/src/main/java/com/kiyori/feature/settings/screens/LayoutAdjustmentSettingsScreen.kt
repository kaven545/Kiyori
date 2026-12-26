package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ChatLayoutProfile
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalAiMarkdownTextLayoutSettings
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.chatMessageTextStyle
import com.kiyori.design.theme.forChat
import com.kiyori.design.theme.markdownSettings
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val layoutSaver = listSaver<ChatLayoutProfile, Float>(
    save = { it.values() },
    restore = { ChatLayoutProfile.restore(it) },
)

@Composable
fun LayoutAdjustmentSettingsScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val owner = remember(context) { UserPreferencesManager.getInstance(context) }
    val feedback = rememberKiyoriSnackbarFeedback()
    val scope = rememberCoroutineScope()
    var persisted by remember { mutableStateOf<ChatLayoutProfile?>(null) }
    var readFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(owner, attempt) {
        readFailed = false
        try {
            owner.chatLayoutProfile.collect { persisted = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            readFailed = true
        }
    }
    // The saved baseline travels with the draft across configuration and process recreation.
    var baseline by rememberSaveable(stateSaver = layoutSaver) { mutableStateOf(ChatLayoutProfile()) }
    var draft by rememberSaveable(stateSaver = layoutSaver) { mutableStateOf(ChatLayoutProfile()) }
    var saving by remember { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var conflict by remember { mutableStateOf(false) }
    val dirty = draft != baseline
    val hasConflict = dirty && (conflict || persisted != baseline)
    val canSave = dirty && !saving && !readFailed && persisted == baseline && !conflict
    LaunchedEffect(persisted, saving, dirty) {
        val current = persisted ?: return@LaunchedEffect
        if (!saving && (!dirty || draft == current)) {
            baseline = current
            draft = current
            conflict = false
        }
    }
    fun back() {
        if (!saving) {
            if (draft != baseline) confirmLeave = true else onNavigateBack()
        }
    }
    fun revertToPersisted() {
        persisted?.let {
            baseline = it
            draft = it
        }
        conflict = false
    }
    fun applyDraft() {
        if (!canSave) return
        val target = draft
        saving = true
        scope.launch {
            try {
                if (owner.saveChatLayoutProfile(baseline, target)) {
                    persisted = target
                    baseline = target
                    draft = target
                    feedback.show(resources.getString(R.string.settings_saved_message))
                } else {
                    conflict = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                feedback.show(resources.getString(R.string.kiyori_settings_operation_failed))
            } finally {
                saving = false
            }
        }
    }
    BackHandler(enabled = dirty || saving, onBack = ::back)
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_layout_adjustment),
        onBack = ::back,
        snackbarHostState = feedback.hostState,
        headerAction = {
            KiyoriTopBarIconButton(
                enabled = canSave,
                onClick = ::applyDraft,
            ) { Icon(Icons.Outlined.Save, contentDescription = stringResource(R.string.save)) }
        },
    ) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets).padding(horizontal = 16.dp)) {
            if (readFailed) {
                KiyoriStateMessage(
                    title = stringResource(R.string.ki_layout_error_title),
                    description = stringResource(R.string.ki_layout_retry),
                    icon = Icons.Outlined.ErrorOutline,
                    modifier = Modifier.align(Alignment.Center),
                    action = {
                        FilledTonalButton(
                            onClick = { attempt++ },
                            shape = KiyoriUiShapes.control,
                        ) { Text(stringResource(R.string.toolbox_retry)) }
                    },
                )
                return@BoxWithConstraints
            }
            if (persisted == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
                return@BoxWithConstraints
            }
            val scale = LocalDensity.current.fontScale
            val wide = maxWidth >= 720.dp && maxWidth >= 560.dp * scale
            val pinned = !wide && maxHeight >= 448.dp * scale
            val pinnedHeight = (maxHeight * .32f).coerceAtMost(220.dp)
            val editorScroll = rememberScrollState()
            var expanded by rememberSaveable { mutableStateOf(true) }
            val preview: @Composable (Dp) -> Unit = { height ->
                PinnedLayoutLivePreviewCard(draft, dirty, height, expanded) { expanded = !expanded }
            }
            val editor: @Composable (Modifier) -> Unit = { modifier ->
                Column(
                    modifier.verticalScroll(editorScroll).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!wide && !pinned) preview(180.dp)
                    if (hasConflict) {
                        AssistantInlineBanner(
                            message = stringResource(R.string.ki_layout_conflict),
                            tone = KiyoriSemanticTone.RED,
                            actionLabel = stringResource(R.string.ki_layout_load_latest),
                            onAction = if (!saving) ::revertToPersisted else null,
                        )
                    }
                    LayoutAdjustments(draft, !saving) { if (!saving) draft = it }
                    if (dirty) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                enabled = !saving,
                                onClick = ::revertToPersisted,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.ki_layout_revert)) }
                            Button(
                                enabled = canSave,
                                onClick = ::applyDraft,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.ki_layout_save_action))
                            }
                        }
                    }
                }
            }
            if (wide) {
                val height = (maxHeight - 96.dp).coerceAtLeast(96.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                        preview(height)
                    }
                    editor(Modifier.weight(1f))
                }
            } else {
                Column {
                    if (pinned) {
                        Spacer(Modifier.height(6.dp))
                        preview(pinnedHeight)
                    }
                    editor(Modifier.weight(1f))
                }
            }
        }
    }
    if (confirmLeave && dirty) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.ki_layout_discard),
            message = stringResource(R.string.ki_layout_discard_detail),
            confirmText = stringResource(R.string.ki_layout_leave),
            dismissText = stringResource(R.string.cancel),
            onDismiss = { confirmLeave = false },
            onConfirm = { confirmLeave = false; onNavigateBack() },
        )
    }
}

@Composable
private fun LayoutAdjustments(draft: ChatLayoutProfile, enabled: Boolean, update: (ChatLayoutProfile) -> Unit) {
    val defaults = ChatLayoutProfile()
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.layout_section_typography_title),
        icon = Icons.Outlined.FormatLineSpacing,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        KiyoriSettingsChoiceChipsRow(
            title = stringResource(R.string.ki_layout_preset),
            options = listOf(
                ChatLayoutProfile.Compact to stringResource(R.string.ki_layout_compact),
                defaults to stringResource(R.string.reset_to_default),
                ChatLayoutProfile.Reading to stringResource(R.string.ki_layout_reading),
            ),
            selected = draft,
            enabled = enabled,
            onSelect = { if (enabled) update(it) },
        )
        KiyoriSettingsSectionDivider()
        LayoutSlider(R.string.global_text_line_height_multiplier, draft.lineHeight, defaults.lineHeight,
            .8f..2f, 20, R.string.ki_layout_factor, enabled) { update(draft.copy(lineHeight = it)) }
        KiyoriSettingsSectionDivider()
        LayoutSlider(R.string.global_text_letter_spacing, draft.letterSpacing, defaults.letterSpacing,
            -1f..8f, 10, R.string.ki_layout_sp, enabled) { update(draft.copy(letterSpacing = it)) }
        KiyoriSettingsSectionDivider()
        LayoutSlider(R.string.global_text_paragraph_spacing, draft.paragraphSpacing, defaults.paragraphSpacing,
            0f..48f, 1, R.string.ki_layout_dp, enabled) { update(draft.copy(paragraphSpacing = it)) }
    }
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.layout_section_spacing_title),
        icon = Icons.Outlined.Tune,
        iconTone = KiyoriSemanticTone.CYAN,
    ) {
        LayoutSlider(R.string.chat_area_horizontal_padding, draft.horizontalPadding, defaults.horizontalPadding,
            0f..48f, 1, R.string.ki_layout_dp, enabled) { update(draft.copy(horizontalPadding = it)) }
        KiyoriSettingsSectionDivider()
        LayoutSlider(R.string.chat_settings_button_end_padding, draft.buttonEndPadding, defaults.buttonEndPadding,
            0f..48f, 1, R.string.ki_layout_dp, enabled) { update(draft.copy(buttonEndPadding = it)) }
    }
}

@Composable
private fun LayoutSlider(
    title: Int,
    value: Float,
    default: Float,
    range: ClosedFloatingPointRange<Float>,
    stepsPerUnit: Int,
    format: Int,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    KiyoriSettingsSliderRow(
        title = stringResource(title),
        value = value,
        valueRange = range,
        steps = ((range.endInclusive - range.start) * stepsPerUnit).roundToInt() - 1,
        valueLabel = stringResource(format, value),
        defaultValue = default,
        enabled = enabled,
        onValueChange = { onChange((it * stepsPerUnit).roundToInt().toFloat() / stepsPerUnit) },
        onValueChangeFinished = {},
        onReset = { onChange(default) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PinnedLayoutLivePreviewCard(
    draft: ChatLayoutProfile,
    dirty: Boolean,
    height: Dp,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val markdown = stringResource(R.string.layout_adjustment_preview_markdown).replace("\\n", "\n")
    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.layout_adjustment_preview_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                if (dirty) {
                    AssistantStatusPill(
                        text = stringResource(R.string.ki_voice_dirty_badge),
                        tone = KiyoriSemanticTone.ORANGE,
                        showDot = true,
                    )
                }
            }
            Icon(
                Icons.Outlined.Tune, contentDescription = null,
                modifier = Modifier.padding(end = draft.buttonEndPadding.dp).size(20.dp),
                tint = colors.secondaryText,
            )
            IconButton(onClick = toggle) {
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(if (expanded) R.string.ki_layout_hide else R.string.ki_layout_show),
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AssistantStatusPill(text = stringResource(R.string.ki_layout_metrics_line, draft.lineHeight), tone = KiyoriSemanticTone.BLUE)
            AssistantStatusPill(text = stringResource(R.string.ki_layout_metrics_letter, draft.letterSpacing), tone = KiyoriSemanticTone.CYAN)
            AssistantStatusPill(text = stringResource(R.string.ki_layout_metrics_para, draft.paragraphSpacing), tone = KiyoriSemanticTone.PURPLE)
            AssistantStatusPill(text = stringResource(R.string.ki_layout_metrics_pad, draft.horizontalPadding), tone = KiyoriSemanticTone.GREEN)
        }
        AnimatedVisibility(visible = expanded) {
            Column {
                KiyoriSettingsSectionDivider()
                Box(
                    Modifier.fillMaxWidth().heightIn(max = height).verticalScroll(rememberScrollState())
                        .padding(horizontal = draft.horizontalPadding.dp, vertical = 12.dp),
                ) {
                    CompositionLocalProvider(LocalAiMarkdownTextLayoutSettings provides draft.markdownSettings().forChat()) {
                        MarkdownTextComposable(
                            text = markdown,
                            textColor = colors.primaryText,
                            modifier = Modifier.fillMaxWidth(),
                            fontSize = chatMessageTextStyle().fontSize,
                            enableDialogs = false,
                            onLinkClicked = {},
                        )
                    }
                }
            }
        }
    }
}
