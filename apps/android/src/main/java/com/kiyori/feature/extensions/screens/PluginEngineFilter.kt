package com.kiyori.feature.extensions.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.RuntimeProfiles
import com.kiyori.integration.ai.engines.AntigravityConnectionPlugin
import com.kiyori.integration.ai.engines.CodexConnectionPlugin
import com.kiyori.ui.components.KiyoriRuntimePillItem
import com.kiyori.ui.components.KiyoriRuntimePillStrip

/**
 * Ownership is explicit:
 * - Both [CodexConnectionPlugin] and [AntigravityConnectionPlugin] are Kiyori-owned host tool
 *   bridges, so they belong strictly under [PluginEngineFilter.KIYORI].
 * - [CODEX], [ANTIGRAVITY], and [DSH] groups remain strictly pure for each runtime's native plugins.
 */
internal enum class PluginEngineFilter { ALL, KIYORI, CODEX, ANTIGRAVITY, DSH }

internal fun pluginOwner(id: String): PluginEngineFilter = when {
    id == CodexConnectionPlugin.id || id == AntigravityConnectionPlugin.id -> PluginEngineFilter.KIYORI
    id.startsWith("codex_plugin:") -> PluginEngineFilter.CODEX
    id.startsWith("antigravity_plugin:") -> PluginEngineFilter.ANTIGRAVITY
    id.startsWith("dsh_plugin:") -> PluginEngineFilter.DSH
    else -> PluginEngineFilter.KIYORI
}

internal fun PluginEngineFilter.includes(id: String) =
    this == PluginEngineFilter.ALL || this == pluginOwner(id)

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
    counts: Map<PluginEngineFilter, Int> = emptyMap(),
) {
    val allLabel = stringResource(R.string.pkg_env_category_all)
    val items = remember(allLabel, counts) {
        PluginEngineFilter.entries.map { engine ->
            val label = when (engine) {
                PluginEngineFilter.ALL -> allLabel
                PluginEngineFilter.KIYORI -> RuntimeProfiles.KIYORI.shortBadgeLabel
                PluginEngineFilter.CODEX -> RuntimeProfiles.CODEX.shortBadgeLabel
                PluginEngineFilter.ANTIGRAVITY -> RuntimeProfiles.ANTIGRAVITY.shortBadgeLabel
                PluginEngineFilter.DSH -> RuntimeProfiles.DEEPSEEK_HARNESS.shortBadgeLabel
            }
            val accent = when (engine) {
                PluginEngineFilter.ALL -> null
                PluginEngineFilter.KIYORI -> RuntimeProfiles.KIYORI.badgeAccent
                PluginEngineFilter.CODEX -> RuntimeProfiles.CODEX.badgeAccent
                PluginEngineFilter.ANTIGRAVITY -> RuntimeProfiles.ANTIGRAVITY.badgeAccent
                PluginEngineFilter.DSH -> RuntimeProfiles.DEEPSEEK_HARNESS.badgeAccent
            }
            KiyoriRuntimePillItem(
                id = engine.name,
                label = label,
                accent = accent,
                count = counts[engine],
            )
        }
    }
    KiyoriRuntimePillStrip(
        items = items,
        selectedId = selected.name,
        onSelect = { id ->
            PluginEngineFilter.entries.firstOrNull { it.name == id }?.let(onSelected)
        },
    )
}
