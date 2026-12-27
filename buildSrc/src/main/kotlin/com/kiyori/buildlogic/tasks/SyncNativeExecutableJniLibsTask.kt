package com.kiyori.buildlogic.tasks
import org.gradle.api.*
import org.gradle.api.file.*
import org.gradle.api.tasks.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
abstract class SyncNativeExecutableJniLibsTask : DefaultTask() {
    @get:Input
    abstract val variantName: org.gradle.api.provider.Property<String>

    @get:Input
    abstract val buildTypeName: org.gradle.api.provider.Property<String>

    @get:Input
    abstract val executableName: org.gradle.api.provider.Property<String>

    @get:Input
    abstract val packagedLibraryName: org.gradle.api.provider.Property<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cxxRoot: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Input
    abstract val expectedAbis: org.gradle.api.provider.SetProperty<String>

    @get:javax.inject.Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun sync() {
        val executable = executableName.get()
        val library = packagedLibraryName.get()
        val label = variantName.get() + "/" + executable
        if (executable !in setOf("node_launcher", "go_exec_loader") || library != "lib$executable.so") {
            throw GradleException("Unexpected native target for $label: $library")
        }
        val expected = expectedAbis.get().toSortedSet()
        val supported = setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        if (expected.isEmpty() || !supported.containsAll(expected)) {
            throw GradleException("Invalid ABI selection for $label: $expected")
        }

        val input = cxxRoot.get().asFile.toPath()
        val output = outputDir.get().asFile.toPath()
        val inputRoot = input.toFile().canonicalFile.toPath()
        val outputRoot = output.toFile().canonicalFile.toPath()
        if (inputRoot.startsWith(outputRoot) || outputRoot.startsWith(inputRoot)) {
            throw GradleException("Overlapping native input and output for $label")
        }

        // All ABIs for this target must belong to the same <hash>/obj/<abi>/<target> tree.
        val configurations = mutableSetOf<String>()
        val candidates = Files.walk(input).use { paths ->
            paths.iterator().asSequence().onEach { path ->
                if (Files.isSymbolicLink(path)) throw GradleException("Linked native input for $label: $path")
            }.filter { path -> path.fileName.toString() == executable }.groupBy { path ->
                val relative = input.relativize(path)
                if (relative.nameCount != 4 || relative.getName(1).toString() != "obj") {
                    throw GradleException("Unexpected CMake path for $label: $relative")
                }
                configurations.add(relative.getName(0).toString())
                relative.getName(2).toString()
            }
        }
        if (configurations.size != 1 || candidates.keys != expected || candidates.values.any { it.size != 1 }) {
            val counts = candidates.mapValues { it.value.size }.toSortedMap()
            throw GradleException("Expected one CMake configuration and one binary per ABI for $label: " +
                "configurations=$configurations, expected=$expected, found=$counts")
        }
        val binaries = expected.associateWith { abi ->
            val binary = candidates.getValue(abi).single()
            if (!Files.isRegularFile(binary, java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(binary) == 0L) {
                throw GradleException("Invalid native binary for $label: $binary")
            }
            binary.toFile()
        }

        // Sync only the task-owned variant directory, after checking the entire candidate set.
        if (Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
            Files.walk(output).use { paths -> paths.anyMatch(Files::isSymbolicLink) }
        ) {
            throw GradleException("Linked native output for $label: $output")
        }
        fileSystem.sync {
            into(output.toFile())
            filePermissions { unix("rwxr-xr-x") }
            binaries.forEach { (abi, binary) ->
                from(binary) {
                    into(abi)
                    rename { library }
                }
            }
        }
    }
}
