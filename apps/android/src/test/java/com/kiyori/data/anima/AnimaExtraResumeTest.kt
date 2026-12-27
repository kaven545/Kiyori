package com.kiyori.data.anima

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnimaExtraResumeTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun space() {
        val project = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "tools/anima/harem_1mp_source.json").isFile }
        val assets = File(project, "apps/android/src/main/assets")
        val catalog = AnimaModelCatalog.harem1mp
        val base = AnimaModelManifest.parse(File(assets, AnimaHaremManifest.ASSET).readBytes(), catalog)
        val complete = AnimaModelManifest.parse(File(assets, AnimaHaremManifest.EXTRA_ASSET).readBytes(), catalog)
        val (six, ten) = complete.files.drop(base.files.size)
        assertEquals(6_242_324L, six.bytes)
        assertEquals(10_403_860L, ten.bytes)

        val root = temporary.root.canonicalFile
        val directory = temporary.newFolder(catalog.id).canonicalFile
        val manifest = File(directory, "manifest.json").apply { writeBytes(base.json) }
        val first = File(directory, six.path)
        check(first.parentFile?.mkdirs() == true)
        val reserve = 512L * 1024 * 1024
        val available = reserve + ten.bytes
        val both = listOf(six, ten)
        AnimaModelStore.requireExtraStepSpace(directory, both, reserve + six.bytes + ten.bytes) { false }
        assertEquals("ANIMA_INSTALL_SPACE_REQUIRED", assertThrows(IllegalArgumentException::class.java) {
            AnimaModelStore.requireExtraStepSpace(directory, both, available) { false }
        }.message)

        // 只给空间预检构造同尺寸合成输入。正式安装仍须使用原有受信清单和真实文件。
        val synthetic = ByteArray(six.bytes.toInt())
        first.writeBytes(synthetic)
        val additions = listOf(six.copy(sha256 = AnimaModelManifest.digest(synthetic)), ten)
        AnimaModelStore.requireExtraStepSpace(directory, additions, available) { false }
        assertEquals("ANIMA_INSTALL_SPACE_REQUIRED", assertThrows(IllegalArgumentException::class.java) {
            AnimaModelStore.requireExtraStepSpace(directory, additions, available - 1) { false }
        }.message)

        var probes = 0
        assertThrows(CancellationException::class.java) {
            AnimaModelStore.requireExtraStepSpace(directory, additions, available) { ++probes == 3 }
        }
        RandomAccessFile(first, "rw").use { it.write(1) }
        assertEquals("ANIMA_INSTALLED_FILE_CHANGED", assertThrows(IllegalArgumentException::class.java) {
            AnimaModelStore.requireExtraStepSpace(directory, additions, available) { false }
        }.message)
        assertArrayEquals(base.json, manifest.readBytes())
        assertEquals(listOf(8, 12), AnimaModelStore(root).inspect(catalog.id)?.manifest?.supportedSteps)
        assertFalse(File(directory, ten.path).exists())
    }
}
