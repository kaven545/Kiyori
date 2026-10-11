package com.kiyori.feature.anime

import android.app.Application
import android.content.ContextWrapper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Before
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AnimeRepositoryCommitTest {
    @get:Rule val temporary = TemporaryFolder()

    @Before fun mountBundledRules() {
        val source = sequenceOf(File("src/main/assets"), File("apps/android/src/main/assets"))
            .first { File(it, "anime/kazumi-rules/snapshot.json").isFile }
        val application = RuntimeEnvironment.getApplication()
        val archive = temporary.newFile("assets.apk")
        java.util.zip.ZipOutputStream(archive.outputStream()).use { zip ->
            File(source, ANIME_BUNDLED_RULE_PATH).walkTopDown().filter { it.isFile }.forEach { file ->
                zip.putNextEntry(java.util.zip.ZipEntry("assets/" + file.relativeTo(source).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        val mount = android.content.res.AssetManager::class.java.getDeclaredMethod("addAssetPath", String::class.java)
            .apply { isAccessible = true }
        assertTrue((mount.invoke(application.assets, archive.absolutePath) as Int) != 0)
    }

    @Test fun missingBaseRecoversCommittedAtomicBackup() = runTest {
        val root = temporary.newFolder()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getFilesDir(): File = root
        }
        val backup = File(root, "anime/library.json.bak")
        backup.parentFile!!.mkdirs()
        backup.writeText(AnimeRepository.encode(AnimeLibraryState(searches = mapOf("原资料" to 10)), true))
        val repository = AnimeRepository(context, StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(setOf("原资料"), repository.state.value.searches.keys)
        assertEquals(setOf("原资料"), AnimeRepository.decode(File(root, "anime/library.json").readText()).searches.keys)
    }

    @Test fun malformedCommittedDataIsPreservedAndRejectsMutation() = runTest {
        val root = temporary.newFolder()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getFilesDir(): File = root
        }
        val disk = File(root, "anime/library.json")
        disk.parentFile!!.mkdirs()
        disk.writeText("malformed original")
        val repository = AnimeRepository(context, StandardTestDispatcher(testScheduler))
        runCurrent()
        assertTrue(repository.state.value.error != null)
        val failure = runCatching { repository.rememberSearch("不能覆盖") }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals("malformed original", disk.readText())
    }

    @Test fun cancellationAfterDiskCommitPublishesBeforeNextMutation() = runTest {
        val root = temporary.newFolder()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getFilesDir(): File = root
        }
        val queued = StandardTestDispatcher(testScheduler)
        var cancelAfterIo: Job? = null
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                queued.dispatch(context, Runnable {
                    block.run()
                    cancelAfterIo?.cancel()
                    cancelAfterIo = null
                })
            }
        }
        val repository = AnimeRepository(context, io)
        runCurrent()
        assertFalse(repository.state.value.loading)
        val write = launch { repository.rememberSearch("已提交") }
        cancelAfterIo = write
        runCurrent()
        assertTrue(write.isCancelled)
        val disk = File(root, "anime/library.json")
        assertEquals(setOf("已提交"), AnimeRepository.decode(disk.readText()).searches.keys)
        assertEquals(setOf("已提交"), repository.state.value.searches.keys)

        repository.rememberSearch("下一次修改")
        assertEquals(setOf("已提交", "下一次修改"), AnimeRepository.decode(disk.readText()).searches.keys)
    }

    @Test fun cancelledMutationBeforeCommitDoesNotWriteOrPublish() = runTest {
        val root = temporary.newFolder()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getFilesDir(): File = root
        }
        val repository = AnimeRepository(context, StandardTestDispatcher(testScheduler))
        runCurrent()
        val disk = File(root, "anime/library.json")
        val before = disk.readText()
        val write = launch { repository.rememberSearch("不应保存") }
        write.cancel()
        runCurrent()
        assertEquals(before, disk.readText())
        assertTrue(repository.state.value.searches.isEmpty())
    }
}
