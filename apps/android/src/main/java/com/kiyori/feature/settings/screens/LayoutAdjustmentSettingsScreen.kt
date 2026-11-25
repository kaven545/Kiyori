package com.kiyori.feature.settings.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.AiMarkdownTextLayoutSettings
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalAiMarkdownTextLayoutSettings
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.KiyoriSettingsSliderRow
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val DEFAULT_BUTTON_END_PADDING = 2f
private const val DEFAULT_CHAT_AREA_HORIZONTAL_PADDING = 16f
private const val DEFAULT_LINE_HEIGHT_MULTIPLIER = 1f
private const val DEFAULT_LETTER_SPACING = 0f
private const val DEFAULT_PARAGRAPH_SPACING = 12f

@Composable
fun LayoutAdjustmentSettingsScreen(
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val userPreferences = remember { UserPreferencesManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()

    val chatSettingsButtonEndPadding by userPreferences.chatSettingsButtonEndPadding.collectAsState(initial = DEFAULT_BUTTON_END_PADDING)
    val chatAreaHorizontalPadding by userPreferences.chatAreaHorizontalPadding.collectAsState(initial = DEFAULT_CHAT_AREA_HORIZONTAL_PADDING)
    val aiMarkdownLineHeightMultiplier by userPreferences.aiMarkdownLineHeightMultiplier.collectAsState(initial = DEFAULT_LINE_HEIGHT_MULTIPLIER)
    val aiMarkdownLetterSpacing by userPreferences.aiMarkdownLetterSpacing.collectAsState(initial = DEFAULT_LETTER_SPACING)
    val aiMarkdownParagraphSpacing by userPreferences.aiMarkdownParagraphSpacing.collectAsState(initial = DEFAULT_PARAGRAPH_SPACING)

    var draftButtonEndPadding by remember { mutableFloatStateOf(chatSettingsButtonEndPadding) }
    var draftHorizontalPadding by remember { mutableFloatStateOf(chatAreaHorizontalPadding) }
    var draftLineHeight by remember { mutableFloatStateOf(aiMarkdownLineHeightMultiplier) }
    var draftLetterSpacing by remember { mutableFloatStateOf(aiMarkdownLetterSpacing) }
    var draftParagraphSpacing by remember { mutableFloatStateOf(aiMarkdownParagraphSpacing) }
    var previewExpanded by rememberSaveable { mutableStateOf(true) }
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(chatSettingsButtonEndPadding) { draftButtonEndPadding = chatSettingsButtonEndPadding }
    LaunchedEffect(chatAreaHorizontalPadding) { draftHorizontalPadding = chatAreaHorizontalPadding }
    LaunchedEffect(aiMarkdownLineHeightMultiplier) { draftLineHeight = aiMarkdownLineHeightMultiplier }
    LaunchedEffect(aiMarkdownLetterSpacing) { draftLetterSpacing = aiMarkdownLetterSpacing }
    LaunchedEffect(aiMarkdownParagraphSpacing) { draftParagraphSpacing = aiMarkdownParagraphSpacing }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_layout_adjustment),
        onBack = onNavigateBack,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
        ) {
            // 置顶实时排版预览区：拖动任一滑块即刻反馈，不再需要上下反复滚动确认。
            PinnedLayoutLivePreviewCard(
                markdownText = stringResource(R.string.layout_adjustment_preview_markdown),
                horizontalPaddingDp = draftHorizontalPadding,
                lineHeightMultiplier = draftLineHeight,
                letterSpacingSp = draftLetterSpacing,
                paragraphSpacingDp = draftParagraphSpacing,
                expanded = previewExpanded,
                onToggleExpanded = { previewExpanded = !previewExpanded },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriSettingsSectionCard(
                    title = stringResource(R.string.layout_section_spacing_title),
                    subtitle = stringResource(R.string.layout_adjustment_description),
                    icon = Icons.Outlined.Tune,
                    iconTone = KiyoriSemanticTone.CYAN,
                ) {
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.chat_settings_button_end_padding),
                        description = stringResource(R.string.chat_settings_button_end_padding_desc),
                        value = draftButtonEndPadding,
                        valueRange = 0f..48f,
                        valueLabel = "${draftButtonEndPadding.roundToInt()} dp",
                        defaultValue = DEFAULT_BUTTON_END_PADDING,
                        onValueChange = { draftButtonEndPadding = it.roundToInt().toFloat() },
                        onValueChangeFinished = { committed ->
                            val rounded = committed.roundToInt().toFloat()
                            scope.launch { userPreferences.saveChatSettingsButtonEndPadding(rounded) }
                        },
                        onReset = {
                            draftButtonEndPadding = DEFAULT_BUTTON_END_PADDING
                            scope.launch { userPreferences.saveChatSettingsButtonEndPadding(DEFAULT_BUTTON_END_PADDING) }
                        },
                    )
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.chat_area_horizontal_padding),
                        description = stringResource(R.string.chat_area_horizontal_padding_desc),
                        value = draftHorizontalPadding,
                        valueRange = 0f..48f,
                        valueLabel = "${draftHorizontalPadding.roundToInt()} dp",
                        defaultValue = DEFAULT_CHAT_AREA_HORIZONTAL_PADDING,
                        onValueChange = { draftHorizontalPadding = it.roundToInt().toFloat() },
                        onValueChangeFinished = { committed ->
                            val rounded = committed.roundToInt().toFloat()
                            scope.launch { userPreferences.saveChatAreaHorizontalPadding(rounded) }
                        },
                        onReset = {
                            draftHorizontalPadding = DEFAULT_CHAT_AREA_HORIZONTAL_PADDING
                            scope.launch { userPreferences.saveChatAreaHorizontalPadding(DEFAULT_CHAT_AREA_HORIZONTAL_PADDING) }
                        },
                    )
                }

                KiyoriSettingsSectionCard(
                    title = stringResource(R.string.layout_section_typography_title),
                    subtitle = stringResource(R.string.layout_adjustment_preview_desc),
                    icon = Icons.Outlined.FormatLineSpacing,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) {
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.global_text_line_height_multiplier),
                        description = stringResource(R.string.global_text_line_height_multiplier_desc),
                        value = draftLineHeight,
                        valueRange = 0.8f..2.0f,
                        valueLabel = String.format(Locale.ROOT, "%.2fx", draftLineHeight),
                        defaultValue = DEFAULT_LINE_HEIGHT_MULTIPLIER,
                        onValueChange = { draftLineHeight = (it * 20f).roundToInt() / 20f },
                        onValueChangeFinished = { committed ->
                            val snapped = (committed * 20f).roundToInt() / 20f
                            scope.launch { userPreferences.saveAiMarkdownLineHeightMultiplier(snapped) }
                        },
                        onReset = {
                            draftLineHeight = DEFAULT_LINE_HEIGHT_MULTIPLIER
                            scope.launch { userPreferences.saveAiMarkdownLineHeightMultiplier(DEFAULT_LINE_HEIGHT_MULTIPLIER) }
                        },
                    )
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.global_text_letter_spacing),
                        description = stringResource(R.string.global_text_letter_spacing_desc),
                        value = draftLetterSpacing,
                        valueRange = -1f..8f,
                        valueLabel = String.format(Locale.ROOT, "%.1f sp", draftLetterSpacing),
                        defaultValue = DEFAULT_LETTER_SPACING,
                        onValueChange = { draftLetterSpacing = (it * 10f).roundToInt() / 10f },
                        onValueChangeFinished = { committed ->
                            val snapped = (committed * 10f).roundToInt() / 10f
                            scope.launch { userPreferences.saveAiMarkdownLetterSpacing(snapped) }
                        },
                        onReset = {
                            draftLetterSpacing = DEFAULT_LETTER_SPACING
                            scope.launch { userPreferences.saveAiMarkdownLetterSpacing(DEFAULT_LETTER_SPACING) }
                        },
                    )
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.global_text_paragraph_spacing),
                        description = stringResource(R.string.global_text_paragraph_spacing_desc),
                        value = draftParagraphSpacing,
                        valueRange = 0f..48f,
                        valueLabel = "${draftParagraphSpacing.roundToInt()} dp",
                        defaultValue = DEFAULT_PARAGRAPH_SPACING,
                        onValueChange = { draftParagraphSpacing = it.roundToInt().toFloat() },
                        onValueChangeFinished = { committed ->
                            val rounded = committed.roundToInt().toFloat()
                            scope.launch { userPreferences.saveAiMarkdownParagraphSpacing(rounded) }
                        },
                        onReset = {
                            draftParagraphSpacing = DEFAULT_PARAGRAPH_SPACING
                            scope.launch { userPreferences.saveAiMarkdownParagraphSpacing(DEFAULT_PARAGRAPH_SPACING) }
                        },
                    )
                }

                FilledTonalButton(
                    onClick = { showResetDialog = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                    colors =
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.layout_reset_all_action))
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showResetDialog) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.layout_reset_all_action),
            message = stringResource(R.string.layout_reset_all_confirm),
            confirmText = stringResource(R.string.reset_to_default),
            dismissText = stringResource(R.string.cancel),
            onDismiss = { showResetDialog = false },
            onConfirm = {
                showResetDialog = false
                draftButtonEndPadding = DEFAULT_BUTTON_END_PADDING
                draftHorizontalPadding = DEFAULT_CHAT_AREA_HORIZONTAL_PADDING
                draftLineHeight = DEFAULT_LINE_HEIGHT_MULTIPLIER
                draftLetterSpacing = DEFAULT_LETTER_SPACING
                draftParagraphSpacing = DEFAULT_PARAGRAPH_SPACING
                scope.launch {
                    userPreferences.saveChatSettingsButtonEndPadding(DEFAULT_BUTTON_END_PADDING)
                    userPreferences.saveChatAreaHorizontalPadding(DEFAULT_CHAT_AREA_HORIZONTAL_PADDING)
                    userPreferences.saveAiMarkdownLineHeightMultiplier(DEFAULT_LINE_HEIGHT_MULTIPLIER)
                    userPreferences.saveAiMarkdownLetterSpacing(DEFAULT_LETTER_SPACING)
                    userPreferences.saveAiMarkdownParagraphSpacing(DEFAULT_PARAGRAPH_SPACING)
                    feedback.show(resources.getString(R.string.layout_reset_all_done))
                }
            },
        )
    }
}

@Composable
private fun PinnedLayoutLivePreviewCard(
    markdownText: String,
    horizontalPaddingDp: Float,
    lineHeightMultiplier: Float,
    letterSpacingSp: Float,
    paragraphSpacingDp: Float,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val previewText = remember(markdownText) { markdownText.replace("\\n", "\n") }
    val liveSettings =
        remember(lineHeightMultiplier, letterSpacingSp, paragraphSpacingDp) {
            AiMarkdownTextLayoutSettings(
                lineHeightMultiplier = lineHeightMultiplier,
                letterSpacingSp = letterSpacingSp,
                paragraphSpacingDp = paragraphSpacingDp,
            )
        }

    KiyoriSettingsGroupCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Visibility,
                tone = KiyoriSemanticTone.BLUE,
                contentDescription = null,
                containerSize = 28.dp,
                iconSize = 16.dp,
                toneIsAuthoritative = true,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.layout_adjustment_preview_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryText,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onToggleExpanded) {
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column {
                HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    shape = KiyoriUiShapes.control,
                    color = colors.pageBackground,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    horizontal = horizontalPaddingDp.coerceIn(0f, 48f).dp,
                                    vertical = 12.dp,
                                ),
                    ) {
                        CompositionLocalProvider(LocalAiMarkdownTextLayoutSettings provides liveSettings) {
                            MarkdownTextComposable(
                                text = previewText,
                                textColor = colors.primaryText,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
