package com.kiyori.feature.extensions.screens

import android.content.Context
import com.ai.assistance.operit.core.tools.ToolPackage

internal data class ScriptPackageCatalogEntry(
    val packageName: String,
    val displayName: String,
    val description: String,
    val categoryKey: String,
    val categoryLabel: String,
    val enabled: Boolean,
    val toolCount: Int = 0,
    val envCount: Int = 0,
    val hasRequiredEnv: Boolean = false,
    val isBuiltIn: Boolean = true,
    val apiVersion: String = "1.0.0",
)

internal fun buildScriptPackageCatalog(
    packages: Map<String, ToolPackage>,
    enabledPackageNames: Set<String>,
    context: Context,
): List<ScriptPackageCatalogEntry> =
    packages.map { (packageName, toolPackage) ->
        val categoryLabel = normalizePackageCategoryLabel(toolPackage.category)
        val localizedDisplayName =
            toolPackage.displayName.resolve(context).trim().takeIf(String::isNotBlank)
        val stateToolNames = toolPackage.states.flatMap { it.tools }.map { it.name }
        val uniqueToolCount = (toolPackage.tools.map { it.name } + stateToolNames).distinct().size
        ScriptPackageCatalogEntry(
            packageName = packageName,
            displayName = localizedDisplayName ?: toolPackage.name.ifBlank { packageName },
            description = toolPackage.description.resolve(context).trim(),
            categoryKey = packageCategoryKey(categoryLabel),
            categoryLabel = categoryLabel,
            enabled = packageName in enabledPackageNames,
            toolCount = uniqueToolCount,
            envCount = toolPackage.env.size,
            hasRequiredEnv = toolPackage.env.any { it.required },
            isBuiltIn = toolPackage.isBuiltIn,
            apiVersion = toolPackage.apiVersion.ifBlank { "1.0.0" },
        )
    }.sortedWith(
        packageCategoryAndDisplayNameComparator(
            categorySelector = ScriptPackageCatalogEntry::categoryLabel,
            displayNameSelector = ScriptPackageCatalogEntry::displayName,
            internalNameSelector = ScriptPackageCatalogEntry::packageName,
        ),
    )
