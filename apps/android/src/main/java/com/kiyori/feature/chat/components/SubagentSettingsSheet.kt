package com.kiyori.feature.chat.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer

@Composable
fun SubagentSettingsDrawer(
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.subagent_settings_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
        ) {
            SubagentSettingsContent(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun SubagentSettingsContent(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    initialAnchor: KiyoriSettingsAnchor? = null,
) = com.kiyori.integration.ai.settings.SubagentSettingsContent(
    modifier = modifier,
    contentPadding = contentPadding,
    initialAnchor = initialAnchor,
)

@Composable
internal fun SegmentedIntSelector(
    title: String,
    subtitle: String,
    options: List<Int>,
    selected: Int,
    suffix: String,
    customRange: IntRange,
    onSelect: (Int) -> Unit,
) = com.kiyori.integration.ai.settings.SegmentedIntSelector(
    title = title,
    subtitle = subtitle,
    options = options,
    selected = selected,
    suffix = suffix,
    customRange = customRange,
    onSelect = onSelect,
)
