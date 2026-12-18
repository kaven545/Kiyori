package com.kiyori.feature.extensions.screens

import com.ai.assistance.operit.core.tools.ToolPackage
import com.kiyori.runtime.extensions.toolpkg.PackageManager

internal data class PackageCategoryFilterOption(
    val key: String,
    val label: String,
    val packageCount: Int,
)

internal fun buildScriptPackageCategories(
    packages: Map<String, ToolPackage>,
): List<PackageCategoryFilterOption> =
    packages.values
        .map { normalizePackageCategoryLabel(it.category) }
        .sortedWith(packageCategoryComparator())
        .groupBy(::packageCategoryKey)
        .map { (key, labels) -> PackageCategoryFilterOption(key, labels.first(), labels.size) }

internal fun filterScriptPackagesByCategory(
    packages: Map<String, ToolPackage>,
    categoryKey: String?,
): Map<String, ToolPackage> =
    if (categoryKey == null) packages
    else packages.filterValues { packageCategoryKey(normalizePackageCategoryLabel(it.category)) == categoryKey }

// 插件用途来自容器 manifest，缺失时统一归一化为规范分类 Other（UI 层跟随语言显示“其他 / Other”）。
private fun pluginCategoryLabel(category: String): String =
    normalizePackageCategoryLabel(category)

internal fun buildPluginCategories(
    plugins: Map<String, PackageManager.ToolPkgContainerDetails>,
): List<PackageCategoryFilterOption> = plugins.values
    .map { pluginCategoryLabel(it.category) }
    .sortedWith(packageCategoryComparator())
    .groupBy(::packageCategoryKey)
    .map { (key, labels) -> PackageCategoryFilterOption(key, labels.first(), labels.size) }

internal fun filterPluginsByCategory(
    plugins: Map<String, PackageManager.ToolPkgContainerDetails>,
    categoryKey: String?,
): Map<String, PackageManager.ToolPkgContainerDetails> =
    if (categoryKey == null) plugins
    else plugins.filterValues { packageCategoryKey(pluginCategoryLabel(it.category)) == categoryKey }
