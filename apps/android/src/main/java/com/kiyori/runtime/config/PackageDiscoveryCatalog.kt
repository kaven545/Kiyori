package com.kiyori.runtime.config

import android.content.Context
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.data.skill.SkillRepository
import com.kiyori.runtime.extensions.toolpkg.PackageManager

/** 系统提示与原生 schema 共用现有 registry 的权限过滤投影，不保存另一份包状态。 */
internal object PackageDiscoveryCatalog {
    /**
     * 与 PackageManager.usePackage 的优先级一致：启用的普通包/子包 > Skill > MCP。
     * 同名项只保留实际会被激活的一来源，避免模型在同一名称的不同描述间误判。
     */
    internal fun mergeEntries(
        packageEntries: List<Pair<String, String>>,
        skillEntries: List<Pair<String, String>>,
        mcpEntries: List<Pair<String, String>>,
    ): List<Pair<String, String>> {
        val seen = HashSet<String>()
        val merged = ArrayList<Pair<String, String>>()
        for (group in listOf(packageEntries, skillEntries, mcpEntries)) {
            for (entry in group) {
                if (seen.add(entry.first)) merged += entry
            }
        }
        return merged.sortedBy { it.first }
    }

    suspend fun describe(
        context: Context,
        packageManager: PackageManager,
        useEnglish: Boolean,
        allowedPackageNames: Set<String>?,
        allowedSkillNames: Set<String>?,
        allowedMcpServerNames: Set<String>?,
    ): String {
        val packageEntries = mutableListOf<Pair<String, String>>()
        for (name in packageManager.getEnabledPackageNames().sorted()) {
            if (allowedPackageNames != null && name !in allowedPackageNames) continue
            if (packageManager.isToolPkgContainer(name)) continue
            val tools = packageManager.getPackageTools(name) ?: continue
            packageEntries += name to tools.description.resolve(if (useEnglish) "en" else "zh")
        }
        val mcpEntries = mutableListOf<Pair<String, String>>()
        for ((name, config) in packageManager.getAvailableServerPackages().toSortedMap()) {
            if (allowedMcpServerNames == null || name in allowedMcpServerNames) mcpEntries += name to config.description
        }
        val skillEntries = mutableListOf<Pair<String, String>>()
        for ((name, skill) in SkillRepository.getInstance(context.applicationContext).getAiVisibleSkillPackages().toSortedMap()) {
            if (allowedSkillNames == null || name in allowedSkillNames) skillEntries += name to skill.description
        }
        val entries = mergeEntries(packageEntries, skillEntries, mcpEntries)
        return if (entries.isEmpty()) "No packages are currently available." else
            "Available packages:\n" + entries.joinToString("\n") { (name, description) ->
                "- $name : $description"
            }
    }

    fun attach(tools: List<ToolPrompt>, catalog: String): List<ToolPrompt> = tools.map { tool ->
        if (tool.name != "use_package") tool else tool.copy(
            details = listOf(tool.details, catalog,
                "Select a package for the task, activate it, then use the returned tool names and schemas. " +
                    "The basic function list is not the complete extension catalog. Activation must succeed before use.")
                .filter { it.isNotBlank() }.joinToString("\n\n"),
        )
    }
}
