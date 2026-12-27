package com.kiyori.runtime.extensions.toolpkg

import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.core.tools.packTool.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.ToolPkgManifestRequirement
import com.ai.assistance.operit.core.tools.packTool.ToolPkgSubpackageRuntime
import java.util.PriorityQueue

internal data class ToolPkgLoadOrderResult(
    val orderedContainers: List<ToolPkgContainerRuntime>,
    val failures: Map<String, String>,
    private val requirements: Map<String, Map<String, ToolPkgManifestRequirement>>,
    val dependentsByPackage: Map<String, Set<String>>,
) {
    /**
     * 启用规划使用扫描时全目录的 resolve 结果，传入根容器的原名（子包取其所属容器）。
     * 运行时仅选取已启用项的结果不推断未选根。失败根不能作为“无依赖”放行。
     */
    fun requiredPackagesFor(containerName: String): List<String> {
        failures[containerName]?.let { throw IllegalArgumentException(it) }
        require(containerName in requirements) { "ToolPkg '$containerName' is not in the resolved selection." }
        // 逆拓扑收集可达项，再按加载顺序展开原名。只求当前根，避免为每个包缓存传递闭包。
        val reachable = mutableSetOf(containerName)
        for (container in orderedContainers.asReversed()) {
            if (container.packageName in reachable) {
                reachable.addAll(requirements.getValue(container.packageName).keys)
            }
        }
        val required = linkedSetOf<String>()
        for (container in orderedContainers) {
            val name = container.packageName
            if (name !in reachable) continue
            // 容器按拓扑和用户顺序加入。独立包、子包在首个消费者之前加入，子包所属容器已经排在前面。
            requirements.getValue(name).keys.filterNotTo(required) { it in requirements }
            if (name != containerName) required.add(name)
        }
        return required.toList()
    }
}

internal object ToolPkgLoadOrderResolver {
    private sealed interface Resolution
    private object Missing : Resolution
    private object Ambiguous : Resolution

    private sealed interface PackageReference : Resolution {
        val packageName: String
        val containerPackageName: String?
        val version: String

        data class Container(
            override val packageName: String,
            override val version: String
        ) : PackageReference {
            override val containerPackageName: String = packageName
        }

        data class Package(
            override val packageName: String,
            override val version: String,
            override val containerPackageName: String? = null
        ) : PackageReference

        data class VirtualHostProvider(
            override val packageName: String,
            override val version: String
        ) : PackageReference {
            override val containerPackageName: String? = null
        }
    }

    // Operit2 将工作流、角色卡和记忆拆分为内置 ToolPkg 提供方；Kiyori 原生宿主已直接持有这些能力，
    // 当市场 API 2.x 插件在 requires 中声明它们且本地未安装同名覆盖包时，由宿主虚拟提供方满足依赖检查。
    private val virtualHostProviders: Map<String, PackageReference.VirtualHostProvider> =
        mapOf(
            "com.operit.workflow" to PackageReference.VirtualHostProvider("com.operit.workflow", "1.0.0"),
            "com.operit.character_cards" to PackageReference.VirtualHostProvider("com.operit.character_cards", "1.0.0"),
            "com.operit.memory" to PackageReference.VirtualHostProvider("com.operit.memory", "1.0.0"),
        )

    private class ReferenceIndex(
        containers: Collection<ToolPkgContainerRuntime>,
        availablePackages: Map<String, ToolPackage>,
    ) {
        private val availableByKey = linkedMapOf<String, ToolPackage>()
        private val containerByReference = linkedMapOf<String, ToolPkgContainerRuntime>()
        private val subpackageByReference = linkedMapOf<String, ToolPkgSubpackageRuntime>()
        private val subpackageAliases = linkedMapOf<String, MutableList<ToolPkgSubpackageRuntime>>()

        init {
            availablePackages.forEach { (name, value) ->
                availableByKey.putIfAbsent(name.lowercase(), value)
            }
            containers.forEach { container ->
                containerByReference.putIfAbsent(container.packageName.lowercase(), container)
                container.subpackages.forEach { subpackage ->
                    subpackageByReference.putIfAbsent(subpackage.packageName.lowercase(), subpackage)
                    subpackageAliases.getOrPut(subpackage.subpackageId.lowercase()) { mutableListOf() }.add(subpackage)
                }
            }
        }

        fun resolveReference(requirement: ToolPkgManifestRequirement): Resolution {
            val key = requirement.id.trim().lowercase()
            if (key.isEmpty()) return Missing
            containerByReference[key]?.let { container ->
                return PackageReference.Container(
                    packageName = container.packageName,
                    version = container.version
                )
            }
            val subpackage = subpackageByReference[key] ?: subpackageAliases[key]?.let {
                it.singleOrNull() ?: return Ambiguous
            }
            subpackage?.let {
                // 子包版本由其 manifest 容器定义，不能因 JS 元数据缺键而误判依赖缺版本。
                val owner = containerByReference[subpackage.containerPackageName.lowercase()] ?: return Missing
                return PackageReference.Package(
                    packageName = subpackage.packageName,
                    version = owner.version,
                    containerPackageName = owner.packageName
                )
            }
            availableByKey[key]?.let { packageValue ->
                return PackageReference.Package(
                    packageName = packageValue.name,
                    version = packageValue.version
                )
            }
            // 只有完全没有实体匹配时才考虑宿主。版本不足、禁用和歧义都不能换提供方。
            return virtualHostProviders[key] ?: Missing
        }
    }

    fun resolve(
        containers: Collection<ToolPkgContainerRuntime>,
        availablePackages: Map<String, ToolPackage>,
        enabledPackageNames: Collection<String>,
        preferredOrder: List<String>
    ): ToolPkgLoadOrderResult {
        val snapshot = containers.toList()
        val references = ReferenceIndex(snapshot, availablePackages)
        val enabledKeys = enabledPackageNames.map(String::trim)
            .filter(String::isNotBlank)
            .map(String::lowercase)
            .toSet()
        val selectedContainers = snapshot.filter { container ->
            enabledKeys.contains(container.packageName.lowercase()) ||
                container.subpackages.any { subpackage ->
                    enabledKeys.contains(subpackage.packageName.lowercase())
                }
        }
        val selectedByKey = selectedContainers.associateBy { it.packageName.lowercase() }
        val failures = linkedMapOf<String, String>()
        val requirements = selectedContainers.associate {
            it.packageName to linkedMapOf<String, ToolPkgManifestRequirement>()
        }
        val edges = linkedMapOf<String, MutableSet<String>>()

        fun addEdge(before: String, after: String, requirement: ToolPkgManifestRequirement) {
            requirements.getValue(after).putIfAbsent(before, requirement)
            edges.getOrPut(before) { linkedSetOf() }.add(after)
        }

        fun requirementLabel(requirement: ToolPkgManifestRequirement): String {
            val constraint = requirement.versionConstraintText()
            return buildString {
                append("'")
                append(requirement.id)
                append("'")
                if (requirement.description.isNotBlank()) {
                    append(" (")
                    append(requirement.description)
                    append(")")
                }
                if (constraint != null) {
                    append(" [")
                    append(constraint)
                    append("]")
                }
            }
        }

        selectedContainers.forEach { container ->
            container.requires.forEach requirementLoop@ { requirement ->
                val target = when (val resolved = references.resolveReference(requirement)) {
                    Ambiguous -> {
                        failures[container.packageName] =
                            "ToolPkg '${container.packageName}' requires ambiguous subpackage '${requirement.id}'; use its qualified package name."
                        return@requirementLoop
                    }
                    Missing -> {
                        failures[container.packageName] =
                            "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)}, but that package is not available."
                        return@requirementLoop
                    }
                    is PackageReference -> resolved
                }

                val versionFailure = requirement.targetVersionFailure(target.version)
                if (versionFailure != null) {
                    failures[container.packageName] =
                        "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)}, but $versionFailure."
                    return@requirementLoop
                }

                if (
                    target.packageName.equals(container.packageName, ignoreCase = true) ||
                        target.containerPackageName?.equals(container.packageName, ignoreCase = true) == true
                ) {
                    failures[container.packageName] =
                        "ToolPkg '${container.packageName}' cannot require itself."
                    return@requirementLoop
                }

                when (target) {
                    is PackageReference.Container -> {
                        if (!selectedByKey.containsKey(target.packageName.lowercase())) {
                            failures[container.packageName] =
                                "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)} to be enabled."
                        } else {
                            addEdge(target.packageName, container.packageName, requirement)
                        }
                    }
                    is PackageReference.Package -> {
                        val owner = target.containerPackageName
                        if (target.packageName.lowercase() !in enabledKeys ||
                            (owner != null && owner.lowercase() !in selectedByKey)
                        ) {
                            failures[container.packageName] =
                                "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)} to be enabled."
                        } else {
                            if (owner != null) addEdge(owner, container.packageName, requirement)
                            addEdge(target.packageName, container.packageName, requirement)
                        }
                    }
                    is PackageReference.VirtualHostProvider -> Unit
                }
            }
        }

        // 复用同一次解析的反向边传播失败，不再逐轮查找名称或重复遍历无关容器。
        val rejected = ArrayDeque(failures.keys)
        while (rejected.isNotEmpty()) {
            val failed = rejected.removeFirst()
            for (consumer in edges[failed].orEmpty()) {
                if (consumer in failures) continue
                val requirement = requirements.getValue(consumer).getValue(failed)
                failures[consumer] =
                    "ToolPkg '$consumer' requires ${requirementLabel(requirement)}, which cannot be loaded."
                rejected.addLast(consumer)
            }
        }

        val preferredOrderIndex = preferredOrder.map(String::trim)
            .filter(String::isNotBlank)
            .map(String::lowercase)
            .withIndex()
            .associate { it.value to it.index }
        val comparator = compareBy<String> {
            preferredOrderIndex[it.lowercase()] ?: Int.MAX_VALUE
        }.thenBy(String::lowercase).thenBy { it }

        val validNames = selectedContainers
            .map(ToolPkgContainerRuntime::packageName)
            .filterNot(failures::containsKey)
            .toSet()
        val indegree = validNames.associateWith { 0 }.toMutableMap()
        edges.forEach { (before, afterNames) ->
            if (!validNames.contains(before)) {
                return@forEach
            }
            afterNames.filter(validNames::contains).forEach { after ->
                indegree[after] = indegree.getValue(after) + 1
            }
        }

        val pending = validNames.toMutableSet()
        val orderedNames = mutableListOf<String>()
        val ready = PriorityQueue(comparator).apply { addAll(validNames.filter { indegree.getValue(it) == 0 }) }
        while (ready.isNotEmpty()) {
            val next = ready.remove()
            pending.remove(next)
            orderedNames += next
            edges[next].orEmpty().filter(pending::contains).forEach { after ->
                indegree[after] = indegree.getValue(after) - 1
                if (indegree.getValue(after) == 0) ready.add(after)
            }
        }

        if (pending.isNotEmpty()) {
            val cycleDescription = pending.toList().sortedWith(comparator).joinToString(", ")
            pending.forEach { packageName ->
                failures[packageName] =
                    "ToolPkg load order contains a dependency cycle involving: $cycleDescription."
            }
        }

        val containersByName = selectedContainers.associateBy { it.packageName }
        return ToolPkgLoadOrderResult(
            orderedContainers = orderedNames.mapNotNull(containersByName::get),
            failures = failures,
            requirements = requirements,
            dependentsByPackage = edges,
        )
    }
}
