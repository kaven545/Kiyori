package com.kiyori.feature.settings.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.ui.components.settings.workspace.AssistantHeading as SharedAssistantHeading
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner as SharedAssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantNoMatches as SharedAssistantNoMatches
import com.kiyori.ui.components.settings.workspace.AssistantScopeBanner as SharedAssistantScopeBanner
import com.kiyori.ui.components.settings.workspace.AssistantSearch as SharedAssistantSearch
import com.kiyori.ui.components.settings.workspace.AssistantSections as SharedAssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill as SharedAssistantStatusPill

@Composable
internal fun AssistantSections(
    titles: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) = SharedAssistantSections(
    titles = titles,
    selected = selected,
    modifier = modifier,
    enabled = enabled,
    onSelect = onSelect,
)

@Composable
internal fun AssistantSearch(
    query: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onChange: (String) -> Unit,
) = SharedAssistantSearch(
    query = query,
    placeholder = placeholder,
    modifier = modifier,
    enabled = enabled,
    onChange = onChange,
)

@Composable
internal fun AssistantHeading(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
) = SharedAssistantHeading(
    title = title,
    detail = detail,
    modifier = modifier,
    emphasized = emphasized,
)

@Composable
internal fun AssistantNoMatches(
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.assistant_ws_nothing),
    description: String = stringResource(R.string.assistant_ws_nothing_hint),
    onReset: () -> Unit,
) = SharedAssistantNoMatches(
    modifier = modifier,
    title = title,
    description = description,
    onReset = onReset,
)

@Composable
internal fun AssistantStatusPill(
    text: String,
    tone: KiyoriSemanticTone? = null,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
) = SharedAssistantStatusPill(
    text = text,
    tone = tone,
    showDot = showDot,
    modifier = modifier,
)

@Composable
internal fun AssistantScopeBanner(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) = SharedAssistantScopeBanner(
    title = title,
    subtitle = subtitle,
    icon = icon,
    iconTone = iconTone,
    modifier = modifier,
    trailing = trailing,
)

@Composable
internal fun AssistantInlineBanner(
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    tone: KiyoriSemanticTone? = null,
    icon: ImageVector = if (isError || tone == KiyoriSemanticTone.RED) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) = SharedAssistantInlineBanner(
    message = message,
    modifier = modifier,
    isError = isError,
    tone = tone,
    icon = icon,
    actionLabel = actionLabel,
    onAction = onAction,
)
