package com.kiyori.runtime.extensions.toolpkg

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.core.tools.packTool.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.ToolPkgManifestRequirement
import com.ai.assistance.operit.core.tools.packTool.ToolPkgSubpackageRuntime
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class ToolPkgLoadOrderTest {
    private fun container(
        name: String,
        dependencies: List<String> = emptyList(),
        version: String = "1.2.0",
        children: List<ToolPkgSubpackageRuntime> = emptyList(),
        requirements: List<ToolPkgManifestRequirement> = dependencies.map { ToolPkgManifestRequirement(it, "required") },
    ): ToolPkgContainerRuntime = mock {
        on { packageName } doReturn name
        on { this.version } doReturn version
        on { requires } doReturn requirements
        on { subpackages } doReturn children
    }

    private fun resolve(containers: List<ToolPkgContainerRuntime>, preferred: List<String> = emptyList(),
                        enabled: List<String> = containers.flatMap { listOf(it.packageName) + it.subpackages.map { child -> child.packageName } }): ToolPkgLoadOrderResult =
        ToolPkgLoadOrderResolver.resolve(containers, emptyMap(), enabled, preferred)

    @Test fun `dependencies precede consumers regardless of preference and input order`() {
        val a = container("a", listOf("b"))
        val b = container("b", listOf("c"))
        val c = container("c")
        listOf(listOf(a,b,c), listOf(c,a,b), listOf(b,c,a)).forEach { input ->
            val result = resolve(input, listOf("a", "b", "c"))
            assertEquals(listOf("c", "b", "a"), result.orderedContainers.map { it.packageName })
            assertTrue(result.failures.isEmpty())
        }
    }

    @Test fun `independent packages retain user preference`() {
        assertEquals(listOf("b", "a", "c"), resolve(listOf(container("a"),container("b"),container("c")), listOf("b","a")).orderedContainers.map { it.packageName })
    }

    @Test fun `missing disabled and failed transitive dependencies reject their consumers`() {
        val result = resolve(listOf(container("a", listOf("b")), container("b",listOf("missing")), container("ok")))
        assertEquals(setOf("a","b"), result.failures.keys)
        assertEquals(listOf("ok"), result.orderedContainers.map { it.packageName })
        assertTrue(resolve(listOf(container("a",listOf("b")),container("b")),enabled=listOf("a")).failures.containsKey("a"))
    }

    @Test fun `cycles and cycle dependents do not prevent independent packages loading`() {
        val result=resolve(listOf(container("a",listOf("b")),container("b",listOf("a")),container("c",listOf("b")),container("ok")))
        assertEquals(setOf("a","b","c"),result.failures.keys)
        assertEquals(listOf("ok"),result.orderedContainers.map { it.packageName })
    }

    @Test fun `ambiguous short subpackage IDs cannot depend on scan order`() {
        fun child(parent:String)=ToolPkgSubpackageRuntime("$parent/shared",parent,"shared","main.js",LocalizedText.of("shared"),LocalizedText.of(""),true,1)
        val a=container("a",children=listOf(child("a")))
        val b=container("b",children=listOf(child("b")))
        for (input in listOf(listOf(a,b),listOf(b,a))) {
            assertTrue(resolve(input+container("consumer",listOf("shared"))).failures.getValue("consumer").contains("ambiguous"))
            assertTrue(resolve(input+container("consumer",listOf("a/shared"))).failures.isEmpty())
        }
    }

    @Test fun `each host requirement is checked but never becomes an enabled name or physical edge`() {
        for (id in listOf("com.operit.workflow", "com.operit.character_cards", "com.operit.memory")) {
            val exact = ToolPkgManifestRequirement(" ${id.uppercase()} ", "required", "1.0.0", "1.0.0")
            val valid = container("consumer", requirements = listOf(exact))
            val plan = resolve(listOf(valid))
            assertEquals(listOf("consumer"), plan.orderedContainers.map { it.packageName })
            assertTrue(plan.requiredPackagesFor("consumer").isEmpty())
            assertTrue(plan.dependentsByPackage.isEmpty())
            for (bad in listOf(exact.copy(minVersion = "1.0.1", maxVersion = null),
                               exact.copy(minVersion = null, maxVersion = "0.9.9"))) {
                val rejected = resolve(listOf(container("consumer", requirements = listOf(bad))))
                assertTrue(rejected.failures.getValue("consumer").contains("version '1.0.0'"))
                assertThrows(IllegalArgumentException::class.java) { rejected.requiredPackagesFor("consumer") }
            }
        }
    }

    @Test fun `activation projects only reachable physical names in load order and preserves parent identity`() {
        val child = ToolPkgSubpackageRuntime(
            "Parent/Tools", "Parent", "Tools", "main.js", LocalizedText.of("Tools"), LocalizedText.of(""), false, 1,
        )
        val root = container("root", listOf("Tools", "Peer", "com.operit.character_cards", "Parent/Tools"))
        val parent = container("Parent", listOf("com.operit.workflow", "helper"), children = listOf(child))
        val peer = container("Peer", listOf("com.operit.memory"))
        val helper = ToolPackage("Helper", LocalizedText.of(""), emptyList(), version = "1.2.0")
        val enabled = listOf("root", "Parent", "Parent/Tools", "Peer", "Helper", "unrelated")
        val items = listOf(root, parent, peer, container("unrelated"))
        for (input in listOf(items, items.reversed())) {
            val result = ToolPkgLoadOrderResolver.resolve(
                input, mapOf("Helper" to helper), enabled, listOf("root", "Peer", "Parent"),
            )
            assertTrue(result.failures.isEmpty())
            assertEquals(listOf("Peer", "Helper", "Parent", "Parent/Tools"), result.requiredPackagesFor("root"))
            assertEquals(listOf("Helper"), result.requiredPackagesFor("Parent"))
            assertEquals(setOf("Parent"), result.dependentsByPackage["Helper"])
            assertEquals(setOf("root"), result.dependentsByPackage["Parent"])
            assertEquals(setOf("root"), result.dependentsByPackage["Parent/Tools"])
            assertEquals(setOf("root"), result.dependentsByPackage["Peer"])
            assertEquals(4, result.dependentsByPackage.size)
        }
    }

    @Test fun `a same named real provider cannot borrow the host version or bypass its disabled state`() {
        val realName = "Com.Operit.Memory"
        val requirement = ToolPkgManifestRequirement("com.operit.memory", "memory", minVersion = "1.0.0")
        val root = container("root", requirements = listOf(requirement))
        val old = container(realName, version = "0.8.0")
        val outdated = resolve(listOf(root, old))
        assertTrue(outdated.failures.getValue("root").contains("below minimum"))
        assertThrows(IllegalArgumentException::class.java) { outdated.requiredPackagesFor("root") }
        val installed = container(realName)
        val disabled = resolve(listOf(root, installed), enabled = listOf("root"))
        assertTrue(disabled.failures.getValue("root").contains("to be enabled"))
        assertThrows(IllegalArgumentException::class.java) { disabled.requiredPackagesFor(realName) }
        val all = resolve(listOf(root, installed))
        assertEquals(listOf(realName), all.requiredPackagesFor("root"))

        val script = ToolPackage(realName, LocalizedText.of(""), emptyList(), version = "0.9.9")
        val standalone = ToolPkgLoadOrderResolver.resolve(
            listOf(root), mapOf(realName to script), listOf("root", realName), emptyList(),
        )
        assertTrue(standalone.failures.getValue("root").contains("below minimum"))
        assertThrows(IllegalArgumentException::class.java) { standalone.requiredPackagesFor("root") }
    }

    @Test fun `ambiguous host aliases and incompatible subpackages never fall through to the host`() {
        val id = "com.operit.workflow"
        fun parent(name: String) = container(
            name, version = "0.1.0",
            children = listOf(ToolPkgSubpackageRuntime(
                "$name/$id", name, id, "main.js", LocalizedText.of(id), LocalizedText.of(""), true, 1,
            )),
        )
        val root = container("root", requirements = listOf(ToolPkgManifestRequirement(id, "", "1.0.0")))
        val one = resolve(listOf(parent("a"), root))
        assertTrue(one.failures.getValue("root").contains("below minimum"))
        val multiple = resolve(listOf(parent("a"), parent("b"), root))
        assertTrue(multiple.failures.getValue("root").contains("ambiguous"))
        assertThrows(IllegalArgumentException::class.java) { multiple.requiredPackagesFor("root") }
    }

    @Test fun `no partial activation survives transitive failures or a cycle below the root`() {
        val root = container("root", listOf("ok", "a"))
        val middle = container("a", listOf("b", "com.operit.memory"))
        for (dependency in listOf("missing", "a", "b")) {
            val result = resolve(listOf(root, middle, container("b", listOf(dependency)), container("ok")))
            assertEquals(setOf("root", "a", "b"), result.failures.keys)
            assertThrows(IllegalArgumentException::class.java) { result.requiredPackagesFor("root") }
            assertTrue(result.requiredPackagesFor("ok").isEmpty())
        }
    }
}
