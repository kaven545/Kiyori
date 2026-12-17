package com.kiyori.app.ai.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

internal const val KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP = 10
internal const val KIYORI_SETTINGS_SELECTION_CORNER_RADIUS_DP = 26
internal const val KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP = 48
internal const val KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP = 10
internal const val KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP = 21
internal const val KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP = 12
internal const val KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP = 18

internal enum class KiyoriSettingsRowKind {
    NAVIGATION,
    TOGGLE,
}

internal data class KiyoriSettingsSelectionOption(
    val label: String,
    val description: String? = null,
    val selected: Boolean,
    val onSelect: () -> Unit,
)

internal data class KiyoriSettingsSelection(
    val title: String,
    val currentValue: String,
    val options: List<KiyoriSettingsSelectionOption>,
)

@Composable
internal fun kiyoriSettingsOutlinedTextFieldColors() =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = LocalKiyoriSettingsColors.current.pageBackground,
        unfocusedContainerColor = LocalKiyoriSettingsColors.current.pageBackground,
        focusedBorderColor = LocalKiyoriSettingsColors.current.accent,
        unfocusedBorderColor = LocalKiyoriSettingsColors.current.divider,
        focusedLabelColor = LocalKiyoriSettingsColors.current.accent,
        unfocusedLabelColor = LocalKiyoriSettingsColors.current.secondaryText,
        cursorColor = LocalKiyoriSettingsColors.current.accent,
    )

@Composable
internal fun KiyoriSettingsGroupSection(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
            if (title.isNotBlank()) Text(
                text = title,
                color = colors.accent,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
                    .semantics { heading() },
            )
            content()
        }
        if (description.isNotBlank()) Text(
            text = description,
            color = colors.secondaryText,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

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
) {
    val colors = LocalKiyoriSettingsColors.current
    val interaction = when (kind) {
        KiyoriSettingsRowKind.NAVIGATION -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        KiyoriSettingsRowKind.TOGGLE -> Modifier.toggleable(
            value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onClick() },
        )
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .alpha(if (enabled) 1f else 0.42f)
                .then(interaction)
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp,
                    bottom = KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            KiyoriSemanticIconBadge(it, iconTone, contentDescription = null,
                containerSize = 32.dp, iconSize = 20.dp, toneIsAuthoritative = true)
            Spacer(Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                // 重要依赖与风险说明允许随字体自然增高，不为紧凑而截断。
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        when (kind) {
            KiyoriSettingsRowKind.NAVIGATION -> {
                value?.let { currentValue ->
                    Text(
                        text = currentValue,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 12.dp).widthIn(max = 148.dp),
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(18.dp),
                )
            }
            KiyoriSettingsRowKind.TOGGLE ->
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    colors =
                        SwitchDefaults.colors(
                            checkedThumbColor = colors.accentContent,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.cardBackground,
                            uncheckedTrackColor = colors.disabledTrack,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                    modifier = Modifier.padding(start = 12.dp),
                )
        }
    }
}

@Composable
internal fun KiyoriSettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        color = LocalKiyoriSettingsColors.current.divider,
        thickness = 0.6.dp,
    )
}

/**
 * 标准动作 / 危险操作设置行：统一替代卡片内散装 FlowRow 按钮，支持行内加载态与红色危险操作语义。
 */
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
) {
    val colors = LocalKiyoriSettingsColors.current
    val effectiveTone = if (destructive) KiyoriSemanticTone.RED else iconTone
    val titleColor = if (destructive) MaterialTheme.colorScheme.error else colors.primaryText
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled && !loading) 1f else 0.45f)
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp,
                bottom = KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            KiyoriSemanticIconBadge(
                imageVector = it,
                tone = effectiveTone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 19.dp,
                toneIsAuthoritative = true,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        when {
            loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.padding(start = 12.dp).size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
            !trailingText.isNullOrBlank() -> {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (destructive) MaterialTheme.colorScheme.error else colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            !destructive -> {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun KiyoriSettingsSelectionSheet(
    selection: KiyoriSettingsSelection,
    onDismiss: () -> Unit,
    onSelect: (KiyoriSettingsSelectionOption) -> Unit,
    searchable: Boolean = false,
) {
    // Selection sheets are also opened from extension surfaces that are outside the Settings
    // route. Establish the settings palette at the component boundary so those callers cannot
    // read the strict CompositionLocal default and crash during the first frame.
    KiyoriSettingsTheme {
        KiyoriSettingsSelectionSheetContent(
            selection = selection,
            onDismiss = onDismiss,
            onSelect = onSelect,
            searchable = searchable,
        )
    }
}

@Composable
private fun KiyoriSettingsSelectionSheetContent(
    selection: KiyoriSettingsSelection,
    onDismiss: () -> Unit,
    onSelect: (KiyoriSettingsSelectionOption) -> Unit,
    searchable: Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var searchQuery by remember(selection.title) { mutableStateOf("") }
    val visibleOptions =
        if (!searchable || searchQuery.isBlank()) {
            selection.options
        } else {
            val query = searchQuery.trim().lowercase()
            selection.options.filter { option ->
                option.label.lowercase().contains(query) ||
                    option.description?.lowercase()?.contains(query) == true
            }
        }
    val adaptivePartialFraction =
        if (searchable) {
            null
        } else {
            val hasDescriptions = selection.options.any { !it.description.isNullOrBlank() }
            when (selection.options.size) {
                0, 1, 2 -> if (hasDescriptions) 0.44f else 0.38f
                3 -> if (hasDescriptions) 0.52f else 0.44f
                4 -> if (hasDescriptions) 0.58f else 0.50f
                else -> null
            }
        }
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = adaptivePartialFraction,
    ) { dismissDrawer ->
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            Text(
                text = selection.title,
                color = colors.primaryText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
            )
            Text(
                text = "当前：${selection.currentValue}",
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
            if (searchable) {
                KiyoriSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text("搜索名称") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon =
                        if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                                }
                            }
                        } else {
                            null
                        },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(visibleOptions) { index, option ->
                    val optionBackground by animateColorAsState(
                        targetValue =
                            if (option.selected) colors.accent.copy(alpha = 0.08f)
                            else Color.Transparent,
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "settingsOptionBg",
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP.dp)
                                .background(optionBackground)
                                .selectable(selected = option.selected, role = Role.RadioButton) {
                                    onSelect(option)
                                    dismissDrawer()
                                }
                                .padding(
                                    horizontal = 22.dp,
                                    vertical =
                                        KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP.dp,
                                ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
                            Text(
                                text = option.label,
                                color = if (option.selected) colors.accent else colors.primaryText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight =
                                    if (option.selected) FontWeight.SemiBold
                                    else FontWeight.Medium,
                            )
                            option.description?.let { description ->
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                        if (option.selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier =
                                    Modifier.size(
                                        KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP.dp,
                                    ),
                            )
                        }
                    }
                    if (index != visibleOptions.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            color = colors.divider,
                            thickness = 0.6.dp,
                        )
                    }
                }
                if (visibleOptions.isEmpty()) {
                    item {
                        KiyoriStateMessage(
                            title = "没有匹配项",
                            icon = Icons.Outlined.Search,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
            Text(
                text = "取消",
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClick = dismissDrawer)
                        .padding(
                            vertical =
                                KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP.dp,
                        ),
            )
        }
    }
}
