package com.kiyori.buildlogic.tasks

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BuildAnimaQnnNativeTaskTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun fixture(architecture: Short = 183, provenance: Boolean = true): Pair<BuildAnimaQnnNativeTask, File> {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val elf = ByteBuffer.allocate(120).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1, 1)); putShort(18, architecture)
            putLong(32, 64); putShort(54, 56); putShort(56, 1); putInt(64, 1); putLong(112, 16384)
        }.array()
        val source = project.file("source").apply { mkdirs() }
        source.resolve("build_native.py").writeText("""
            import base64, json, pathlib, sys
            def arg(name): return sys.argv[sys.argv.index(name)+1]
            binary=pathlib.Path(arg('--jni-output'))/'arm64-v8a/libkiyori_anima_core.so'
            binary.parent.mkdir(parents=True)
            binary.write_bytes(base64.b64decode('${Base64.getEncoder().encodeToString(elf)}'))
            assets=pathlib.Path(arg('--assets-output'))/'local_image/anima_native'
            assets.mkdir(parents=True)
            (assets/'call.json').write_text(json.dumps(sys.argv))
            if ${if (provenance) "True" else "False"}: (assets/'source.json').write_text('{}')
        """.trimIndent(), Charsets.UTF_8)
        val task = project.tasks.register("buildAnima", BuildAnimaQnnNativeTask::class.java).get()
        source.resolve("build_flexible_runtime.py").writeText("""
            import base64, pathlib, sys
            def arg(name): return sys.argv[sys.argv.index(name)+1]
            binary=pathlib.Path(arg('--jni-output'))/'arm64-v8a/libkiyori_attention_client.so'
            binary.write_bytes(base64.b64decode('${Base64.getEncoder().encodeToString(elf)}'))
            assets=pathlib.Path(arg('--assets-output'))/'local_image/anima_flexible'
            assets.mkdir(parents=True)
            (assets/'source.json').write_text('{}')
            (assets/'libkiyori_hmx_skel.so.gzip').write_bytes(b'packed-runtime')
        """.trimIndent(), Charsets.UTF_8)
        task.sourceDirectory.set(source)
        task.attentionSourceDirectory.set(project.file("attention").apply { mkdirs() })
        task.toolchainsFile.set(project.file("toolchains.json").apply { writeText("{}") })
        task.repositoryDirectory.set(project.layout.projectDirectory)
        task.pythonExecutable.set(requireNotNull(System.getProperty("kiyori.test.python")))
        task.cmakeExecutable.set("selected-cmake")
        task.ninjaExecutable.set("selected-ninja")
        task.sdkDirectory.set(project.file("sdk")); task.ndkDirectory.set(project.file("ndk"))
        task.librariesDirectory.set(project.file("out/jni")); task.assetsDirectory.set(project.file("out/assets"))
        return task to project.projectDir
    }

    @Test fun usesExplicitInputsAndAcceptsOnlyAlignedArm64WithSourceIdentity() {
        val (task, root) = fixture()
        task.build()
        val arguments = root.resolve("out/assets/local_image/anima_native/call.json").readText()
        assertTrue(arguments.contains("--repository") && arguments.contains("--ndk"))
        assertTrue(arguments.contains("selected-cmake") && arguments.contains("selected-ninja"))
        assertTrue(root.resolve("out/jni/arm64-v8a/libkiyori_anima_core.so").isFile)
        assertTrue(root.resolve("out/jni/arm64-v8a/libkiyori_attention_client.so").isFile)
        assertTrue(root.resolve("out/assets/local_image/anima_flexible/libkiyori_hmx_skel.so.gzip").isFile)
    }

    @Test fun rejectsWrongArchitectureAndMissingSourceIdentityAfterBuilderReturnsSuccess() {
        assertThrows(IllegalStateException::class.java) { fixture(62).first.build() }
        assertThrows(IllegalStateException::class.java) { fixture(provenance = false).first.build() }
    }
}
