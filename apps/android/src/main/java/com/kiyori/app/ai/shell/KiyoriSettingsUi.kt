package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.KiyoriFeedbackContour
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.ui.components.settings.hub.KIYORI_HUB_ICON_GLYPH_DP as SharedHubIconGlyphDp
import com.kiyori.ui.components.settings.hub.KIYORI_HUB_ICON_SLOT_DP as SharedHubIconSlotDp
import com.kiyori.ui.components.settings.hub.KIYORI_HUB_LINE_ICON_GLYPH_DP as SharedHubLineIconGlyphDp
import com.kiyori.ui.components.settings.hub.KIYORI_HUB_ROW_MIN_HEIGHT_DP as SharedHubRowMinHeightDp
import com.kiyori.ui.components.settings.hub.KIYORI_HUB_ROW_TWO_LINE_MIN_HEIGHT_DP as SharedHubRowTwoLineMinHeightDp
import com.kiyori.ui.components.settings.hub.KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP as SharedFieldHorizontalPaddingDp
import com.kiyori.ui.components.settings.hub.KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP as SharedRowVerticalPaddingDp
import com.kiyori.ui.components.settings.hub.KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP as SharedSelectionCancelVerticalPaddingDp
import com.kiyori.ui.components.settings.hub.KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP as SharedSelectionCheckIconSizeDp
import com.kiyori.ui.components.settings.hub.KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP as SharedSelectionOptionMinHeightDp
import com.kiyori.ui.components.settings.hub.KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP as SharedSelectionOptionVerticalPaddingDp
import com.kiyori.ui.components.settings.hub.KiyoriHubLineIcon as SharedKiyoriHubLineIcon
import com.kiyori.ui.components.settings.hub.KiyoriHubRowDivider as SharedKiyoriHubRowDivider
import com.kiyori.ui.components.settings.hub.KiyoriHubSearchCapsule as SharedKiyoriHubSearchCapsule
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsRow as SharedKiyoriHubSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsSection as SharedKiyoriHubSettingsSection
import com.kiyori.ui.components.settings.hub.KiyoriHubSwitchRow as SharedKiyoriHubSwitchRow
import com.kiyori.ui.components.settings.hub.KiyoriSettingsActionRow as SharedKiyoriSettingsActionRow
import com.kiyori.ui.components.settings.hub.KiyoriSettingsDivider as SharedKiyoriSettingsDivider
import com.kiyori.ui.components.settings.hub.KiyoriSettingsGroupSection as SharedKiyoriSettingsGroupSection
import com.kiyori.ui.components.settings.hub.KiyoriSettingsRow as SharedKiyoriSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriSettingsSelectionSheet as SharedKiyoriSettingsSelectionSheet

internal const val KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP = SharedRowVerticalPaddingDp
internal const val KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP = SharedSelectionOptionMinHeightDp
internal const val KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP = SharedSelectionOptionVerticalPaddingDp
internal const val KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP = SharedSelectionCheckIconSizeDp
internal const val KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP = SharedSelectionCancelVerticalPaddingDp
internal const val KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP = SharedFieldHorizontalPaddingDp

internal typealias KiyoriSettingsRowKind = com.kiyori.ui.components.settings.hub.KiyoriSettingsRowKind
internal typealias KiyoriSettingsSelectionOption = com.kiyori.ui.components.settings.hub.KiyoriSettingsSelectionOption
internal typealias KiyoriSettingsSelection = com.kiyori.ui.components.settings.hub.KiyoriSettingsSelection

@Composable
internal fun KiyoriSettingsGroupSection(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = SharedKiyoriSettingsGroupSection(
    title = title,
    description = description,
    modifier = modifier,
    content = content,
)

@Composable
internal fun KiyoriSettingsRow(
    title: String,
    description: String,
    kind: KiyoriSettingsRowKind,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    value: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = SharedKiyoriSettingsRow(
    title = title,
    description = description,
    kind = kind,
    icon = icon,
    iconTone = iconTone,
    value = value,
    checked = checked,
    enabled = enabled,
    onClick = onClick,
)

@Composable
internal fun KiyoriSettingsDivider() = SharedKiyoriSettingsDivider()

@Composable
internal fun KiyoriSettingsActionRow(
    title: String,
    description: String = "",
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    trailingText: String? = null,
    destructive: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = SharedKiyoriSettingsActionRow(
    title = title,
    description = description,
    icon = icon,
    iconTone = iconTone,
    trailingText = trailingText,
    destructive = destructive,
    loading = loading,
    enabled = enabled,
    onClick = onClick,
)

@Composable
internal fun KiyoriSettingsSelectionSheet(
    selection: KiyoriSettingsSelection,
    onDismiss: () -> Unit,
    onSelect: (KiyoriSettingsSelectionOption) -> Unit,
    searchable: Boolean = false,
) = SharedKiyoriSettingsSelectionSheet(
    selection = selection,
    onDismiss = onDismiss,
    onSelect = onSelect,
    searchable = searchable,
)

internal const val KIYORI_HUB_ROW_MIN_HEIGHT_DP = SharedHubRowMinHeightDp
internal const val KIYORI_HUB_ROW_TWO_LINE_MIN_HEIGHT_DP = SharedHubRowTwoLineMinHeightDp
internal const val KIYORI_HUB_ICON_SLOT_DP = SharedHubIconSlotDp
internal const val KIYORI_HUB_ICON_GLYPH_DP = SharedHubIconGlyphDp
internal const val KIYORI_HUB_LINE_ICON_GLYPH_DP = SharedHubLineIconGlyphDp

@Composable
internal fun KiyoriHubSettingsSection(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = SharedKiyoriHubSettingsSection(
    title = title,
    footer = footer,
    modifier = modifier,
    content = content,
)

@Composable
internal fun KiyoriHubLineIcon(
    imageVector: ImageVector,
    danger: Boolean = false,
    enabled: Boolean = true,
) = SharedKiyoriHubLineIcon(
    imageVector = imageVector,
    danger = danger,
    enabled = enabled,
)

@Composable
internal fun KiyoriHubSettingsRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    tinted: Boolean = true,
    value: String? = null,
    valueTone: KiyoriSemanticTone? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    chevron: Boolean = true,
    highlighted: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null,
    contour: KiyoriFeedbackContour? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) = SharedKiyoriHubSettingsRow(
    title = title,
    subtitle = subtitle,
    icon = icon,
    iconTone = iconTone,
    tinted = tinted,
    value = value,
    valueTone = valueTone,
    danger = danger,
    enabled = enabled,
    chevron = chevron,
    highlighted = highlighted,
    leadingContent = leadingContent,
    contour = contour,
    trailing = trailing,
    modifier = modifier,
    onClick = onClick,
)

@Composable
internal fun KiyoriHubSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    tinted: Boolean = false,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    contour: KiyoriFeedbackContour? = null,
    modifier: Modifier = Modifier,
) = SharedKiyoriHubSwitchRow(
    title = title,
    checked = checked,
    onCheckedChange = onCheckedChange,
    subtitle = subtitle,
    icon = icon,
    iconTone = iconTone,
    tinted = tinted,
    enabled = enabled,
    highlighted = highlighted,
    contour = contour,
    modifier = modifier,
)

@Composable
internal fun KiyoriHubRowDivider(hasLeadingIcon: Boolean = true) =
    SharedKiyoriHubRowDivider(hasLeadingIcon = hasLeadingIcon)

@Composable
internal fun KiyoriHubSearchCapsule(
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = SharedKiyoriHubSearchCapsule(
    placeholder = placeholder,
    onClick = onClick,
    modifier = modifier,
)
