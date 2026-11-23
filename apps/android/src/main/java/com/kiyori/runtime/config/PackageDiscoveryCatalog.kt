package com.kiyori.runtime.config

import android.content.Context
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.data.skill.SkillRepository
import com.kiyori.runtime.extensions.toolpkg.PackageManager

/** 系统提示与原生 schema 共用现有 registry 的权限过滤投影，不保存另一份包状态。 */
internal object PackageDiscoveryCatalog {
    suspend fun describe(
        context: Context,
        packageManager: PackageManager,
        useEnglish: Boolean,
        allowedPackageNames: Set<String>?,
        allowedSkillNames: Set<String>?,
        allowedMcpServerNames: Set<String>?,
    ): String {
        val entries = mutableListOf<Pair<String, String>>()
        for (name in phoneAutomationDiscoveryPackages(packageManager.getEnabledPackageNames(), allowedPackageNames).sorted()) {
            if (allowedPackageNames != null && name !in allowedPackageNames) continue
            if (packageManager.isToolPkgContainer(name)) continue
            val tools = packageManager.getPackageTools(name) ?: continue
            entries += name to tools.description.resolve(if (useEnglish) "en" else "zh")
        }
        for ((name, config) in packageManager.getAvailableServerPackages().toSortedMap()) {
            if (allowedMcpServerNames == null || name in allowedMcpServerNames) entries += name to config.description
        }
        for ((name, skill) in SkillRepository.getInstance(context.applicationContext).getAiVisibleSkillPackages().toSortedMap()) {
            if (allowedSkillNames == null || name in allowedSkillNames) entries += name to skill.description
        }
        return if (entries.isEmpty()) "No packages are currently available." else
            "Available packages:\n" + entries.sortedBy { it.first }.joinToString("\n") { (name, description) ->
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
