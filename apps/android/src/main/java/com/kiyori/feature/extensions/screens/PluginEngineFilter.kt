package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.engines.CodexConnectionPlugin

/** Ownership is explicit. CodexConnectionPlugin is a Kiyori built-in host bridge ("提供给 Codex"). */
internal enum class PluginEngineFilter { ALL, KIYORI, CODEX, ANTIGRAVITY, DSH }

internal fun pluginOwner(id: String): PluginEngineFilter = when {
    id == CodexConnectionPlugin.id -> PluginEngineFilter.KIYORI
    id.startsWith("codex_plugin:") -> PluginEngineFilter.CODEX
    id.startsWith("antigravity_plugin:") -> PluginEngineFilter.ANTIGRAVITY
    id.startsWith("dsh_plugin:") -> PluginEngineFilter.DSH
    else -> PluginEngineFilter.KIYORI
}

internal fun PluginEngineFilter.includes(id: String) =
    this == PluginEngineFilter.ALL || this == pluginOwner(id) ||
        (this == PluginEngineFilter.ANTIGRAVITY && id == com.kiyori.integration.ai.engines.AntigravityConnectionPlugin.id)

/** Reorder only visible slots, preserving positions of other engines and hidden categories. */
internal fun mergePluginOrder(previous: List<String>, installed: Set<String>, visible: List<String>): List<String> {
    val complete = (previous + installed).distinct()
    val moving = visible.filter { it in installed }.distinct()
    val slots = moving.toSet()
    val replacements = moving.iterator()
    return complete.map { if (it in slots) replacements.next() else it }
}

@Composable
internal fun PluginEngineFilterRow(
    selected: PluginEngineFilter,
    onSelected: (PluginEngineFilter) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
            .padding(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PluginEngineFilter.entries.forEach { engine ->
            val current = engine == selected
            val label = when (engine) {
                PluginEngineFilter.ALL -> stringResource(R.string.pkg_env_category_all)
                PluginEngineFilter.KIYORI -> "Kiyori"
                PluginEngineFilter.CODEX -> "Codex"
                PluginEngineFilter.ANTIGRAVITY -> "Antigravity"
                PluginEngineFilter.DSH -> "DSH"
            }
            Row(
                modifier = Modifier.heightIn(min = 48.dp).selectable(
                    selected = current, role = Role.Tab, onClick = { onSelected(engine) },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = if (current) colors.secondaryContainer else colors.surface,
                    contentColor = if (current) colors.onSecondaryContainer else colors.onSurfaceVariant,
                ) {
                    Text(label, Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
