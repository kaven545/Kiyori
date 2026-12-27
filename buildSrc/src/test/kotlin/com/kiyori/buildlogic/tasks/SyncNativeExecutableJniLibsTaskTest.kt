package com.kiyori.buildlogic.tasks

import java.io.File
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncNativeExecutableJniLibsTaskTest {
    @get:Rule val temporary = TemporaryFolder()

    private val project by lazy { ProjectBuilder.builder().withProjectDir(temporary.root).build() }
    private val host = setOf("arm64-v8a")
    private val shell = host + setOf("armeabi-v7a", "x86", "x86_64")

    private fun task(
        name: String = "node_launcher",
        abis: Set<String> = host,
        variant: String = "debug",
    ): SyncNativeExecutableJniLibsTask {
        val config = if (variant == "debug") "Debug" else "RelWithDebInfo"
        return project.tasks.register(name + variant, SyncNativeExecutableJniLibsTask::class.java).get().apply {
            variantName.set(variant)
            buildTypeName.set(variant)
            executableName.set(name)
            packagedLibraryName.set("lib$name.so")
            expectedAbis.set(abis)
            cxxRoot.set(temporary.root.resolve("intermediates/cxx/$config").apply { mkdirs() })
            outputDir.set(temporary.root.resolve("generated/jniLibs/$name/$variant"))
        }
    }

    private fun SyncNativeExecutableJniLibsTask.binary(abi: String, hash: String = "current"): File {
        val executable = executableName.get()
        return cxxRoot.get().asFile.resolve("$hash/obj/$abi/$executable").apply {
            parentFile.mkdirs()
            writeText("${variantName.get()}/$executable/$abi/$hash")
        }
    }

    private fun contents(task: SyncNativeExecutableJniLibsTask): Map<String, String> {
        val root = task.outputDir.get().asFile
        return root.walkTopDown().filter { it.isFile }.associate {
            it.relativeTo(root).invariantSeparatorsPath to it.readText()
        }
    }

    @Test
    fun eachVariantAndTargetPublishesOnlyItsOwnAbisAndPrunesStaleOutput() {
        val debug = task()
        val node = task("node_launcher", shell, "release")
        val go = task("go_exec_loader", shell, "release")
        for (task in listOf(debug, node, go)) {
            val expected = task.expectedAbis.get().associate { abi ->
                "$abi/${task.packagedLibraryName.get()}" to task.binary(abi).readText()
            }
            val stale = task.outputDir.get().asFile.resolve("obsolete/old.so")
            stale.parentFile.mkdirs()
            stale.writeText("old")
            task.sync()
            assertEquals(expected, contents(task))
            assertFalse(stale.exists())
            task.sync()
            assertEquals(expected, contents(task))
        }
        assertEquals(1, contents(debug).size)
        assertEquals(4, contents(node).size)
        assertEquals(4, contents(go).size)
    }

    @Test
    fun duplicateConfigurationHashesCannotReplaceAnExistingOutput() {
        val task = task()
        val first = task.binary("arm64-v8a")
        task.sync()
        val previous = contents(task)
        first.writeText("changed")
        task.binary("arm64-v8a", hash = "second")
        assertThrows(GradleException::class.java) { task.sync() }
        assertEquals(previous, contents(task))
    }

    @Test
    fun disjointHashesCannotBeCombinedToCompleteTheShellAbiSet() {
        val task = task(abis = shell)
        for (abi in shell) task.binary(abi, hash = if (abi == "x86") "other" else "current")
        assertThrows(GradleException::class.java) { task.sync() }
        assertFalse(task.outputDir.get().asFile.exists())
    }

    @Test
    fun matchingNamesAtTheWrongDepthOrOutsideObjAreRejected() {
        val task = task()
        val input = task.cxxRoot.get().asFile
        for (relative in listOf("obj/arm64-v8a", "nested/hash/obj/arm64-v8a", "hash/other/arm64-v8a")) {
            val file = input.resolve("$relative/node_launcher")
            file.parentFile.mkdirs()
            file.writeText("stray")
            assertThrows(GradleException::class.java) { task.sync() }
            assertFalse(task.outputDir.get().asFile.exists())
            check(file.delete())
        }
    }

    @Test
    fun missingUnexpectedOrEmptyAbiCandidateStopsBeforeAnyPublication() {
        val task = task(abis = shell)
        for (abi in shell - "x86") task.binary(abi)
        assertThrows(GradleException::class.java) { task.sync() }
        task.binary("x86").writeBytes(byteArrayOf())
        assertThrows(GradleException::class.java) { task.sync() }
        task.binary("x86")
        task.binary("extra")
        assertThrows(GradleException::class.java) { task.sync() }
        assertFalse(task.outputDir.get().asFile.exists())
    }

    @Test
    fun disallowsCrossTargetRenamesAndInvalidSelections() {
        val task = task()
        task.binary("arm64-v8a")
        task.packagedLibraryName.set("libgo_exec_loader.so")
        assertThrows(GradleException::class.java) { task.sync() }
        task.packagedLibraryName.set("libnode_launcher.so")
        task.expectedAbis.set(emptySet<String>())
        assertThrows(GradleException::class.java) { task.sync() }
        task.expectedAbis.set(setOf("../unexpected"))
        assertThrows(GradleException::class.java) { task.sync() }
        assertFalse(task.outputDir.get().asFile.exists())
    }
}
