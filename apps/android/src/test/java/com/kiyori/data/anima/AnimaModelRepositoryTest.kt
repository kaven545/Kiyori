package com.kiyori.data.anima

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import java.io.File
import com.kiyori.platform.storage.KiyoriPaths
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnimaModelRepositoryTest {
    private lateinit var repository: AnimaModelRepository

    @Before fun prepare() {
        repository = newRepository()
        awaitIdle(null)
    }

    private fun newRepository(context: Context = RuntimeEnvironment.getApplication()): AnimaModelRepository {
        val constructor = AnimaModelRepository::class.java.getDeclaredConstructor(Context::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(context)
    }

    @Test fun documentCallbackBeforeRecoveryFinishesStillExecutesItsFrozenIdentity() {
        repository = newRepository()
        repository.importArchive(Uri.parse("content://must-not-open/model.zip"), "callback-model-unknown")
        awaitIdle("ANIMA_MODEL_UNKNOWN")
        assertFalse(repository.state.value.cancellable)
    }

    @Test fun unknownIdentityIsRejectedBeforeOpeningDocumentsOrNetwork() {
        repository.importArchive(Uri.parse("content://must-not-open/model.zip"), "unknown-model")
        awaitIdle("ANIMA_MODEL_UNKNOWN")
        repository.downloadArchive("https://must-not-contact.invalid/model.zip", "unknown-model")
        awaitIdle("ANIMA_MODEL_UNKNOWN")
        assertEquals(AnimaModelCatalog.entries, repository.state.value.models.map { it.catalog })
        assertFalse(repository.state.value.models.any { it.installed })
    }

    @Test fun settingsSurviveRepositoryRecreationAndInvalidDraftCannotReplaceSavedSource() {
        repository.saveDownloadSource("https://mirror.example/anima/")
        repository.selectModel(AnimaModelCatalog.baseTurboLora512.id)
        try { repository.saveDownloadSource("https://mirror.example/models?secret=value"); throw AssertionError("Must reject query") }
        catch (expected: IllegalArgumentException) { assertEquals("ANIMA_SOURCE_INVALID", expected.message) }
        val restored = newRepository()
        try {
            assertEquals("https://mirror.example/anima", restored.settings.value.downloadSource)
            assertEquals(AnimaModelCatalog.baseTurboLora512.id, restored.settings.value.selectedModelId)
        } finally { awaitIdle(null) }
    }

    @Test fun referenceSourceDoesNotStartAnIncompatibleArchiveTransfer() {
        repository.saveDownloadSource(AnimaDownloadSource.DEFAULT)
        repository.downloadSelected(AnimaModelCatalog.turbo512.id)
        assertEquals("ANIMA_SOURCE_FORMAT_UNSUPPORTED", repository.state.value.errorCode)
        assertEquals(null, repository.state.value.operation)
        assertFalse(repository.state.value.cancellable)
        assertFalse(repository.state.value.models.any { it.installed })
    }

    @Test fun invalidSelectionDoesNotChangeTheActiveModel() {
        val before = repository.settings.value.selectedModelId
        try { repository.selectModel("unknown"); throw AssertionError("Must reject model") }
        catch (expected: IllegalArgumentException) { assertEquals("ANIMA_UNKNOWN_MODEL", expected.message) }
        assertEquals(before, repository.settings.value.selectedModelId)
    }

    @Test fun supportedIdentityKeepsDocumentAndHttpsPolicy() {
        val id = AnimaModelCatalog.turbo512.id
        repository.importArchive(Uri.parse("file:///must-not-open/model.zip"), id)
        awaitIdle("ANIMA_IMPORT_DOCUMENT_REQUIRED")
        repository.downloadArchive("http://must-not-contact.invalid/model.zip", id)
        awaitIdle("ANIMA_DOWNLOAD_HTTPS_REQUIRED")
        assertFalse(repository.state.value.models.any { it.installed })
    }

    @Test fun overlappingCommandReportsBusyAndNeverStartsSecondOperation() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val operation: (AtomicBoolean) -> Unit = { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)) }
        val finished: () -> Unit = {}
        val method = AnimaModelRepository::class.java.getDeclaredMethod("operate", String::class.java,
            Boolean::class.javaPrimitiveType, Function0::class.java, Function1::class.java)
        method.isAccessible = true
        method.invoke(repository, "导入模型", true, finished, operation)
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repository.importArchive(Uri.parse("content://must-not-open/model.zip"), "unknown-model")
            assertEquals("ANIMA_MODEL_BUSY", repository.state.value.errorCode)
        } finally { release.countDown() }
        awaitIdle("ANIMA_MODEL_BUSY")
    }

    @Test fun foregroundSetupFailureNeverRunsTransferActionAndReleasesSession() {
        val app = RuntimeEnvironment.getApplication()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent): ComponentName? = throw SecurityException("synthetic denial")
        }
        val constructor = AnimaModelRepository::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        repository = constructor.newInstance(context)
        awaitIdle(null)
        val method = AnimaModelRepository::class.java.getDeclaredMethod("withForegroundTransfer",
            AtomicBoolean::class.java, Function0::class.java).apply { isAccessible = true }
        val entered = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val action: () -> Unit = { entered.set(true) }
        try {
            method.invoke(repository, cancelled, action)
            throw AssertionError("foreground denial must fail before transfer")
        } catch (failure: java.lang.reflect.InvocationTargetException) {
            assertEquals("ANIMA_TRANSFER_FOREGROUND_FAILED", failure.cause?.message)
        }
        assertFalse(entered.get())
        assertTrue(cancelled.get())
        val field = AnimaModelRepository::class.java.getDeclaredField("transferSession").apply { isAccessible = true }
        assertEquals(null, field.get(repository))
    }

    @Test fun incompleteDownloadIsProjectedSeparatelyFromAnInstalledModel() {
        val app = RuntimeEnvironment.getApplication()
        val pending = File(KiyoriPaths.animaModelsDir(app), ".download-${AnimaModelCatalog.harem1mp.id}")
        try {
            assertTrue(pending.mkdirs())
            File(pending, "manifest.json").writeBytes(asset(AnimaHaremManifest.ASSET))
            val partial = File(pending, "models/miaomiao8/text.bin.part")
            partial.parentFile!!.mkdirs(); partial.writeBytes(byteArrayOf(1, 2, 3))
            repository = newRepository(); awaitIdle(null)
            val row = repository.state.value.models.single { it.catalog.recommended }
            assertFalse(row.installed); assertFalse(row.damaged); assertFalse(row.pendingDamaged)
            assertEquals(3L, row.pendingBytes)
            repository.deletePending(row.catalog.id)
            // afterRecovery 异步排队命令；原 idle 状态可能仍可见，必须等到删除投影真正发布。
            runBlocking { withTimeout(5_000) { repository.state.first { state ->
                state.operation == null && state.errorCode == null && state.models.single { it.catalog.recommended }.pendingBytes == 0L
            } } }
            assertEquals(0L, repository.state.value.models.single { it.catalog.recommended }.pendingBytes)
            assertFalse(pending.exists())
        } finally { pending.deleteRecursively() }
    }

    @Test fun invalidDownloadCacheNeverAppearsAsADamagedInstalledModel() {
        val pending = File(KiyoriPaths.animaModelsDir(RuntimeEnvironment.getApplication()), ".download-${AnimaModelCatalog.harem1mp.id}")
        try {
            assertTrue(pending.mkdirs())
            repeat(129) { File(pending, "unexpected-$it").writeText("x") }
            repository = newRepository(); awaitIdle(null)
            val row = repository.state.value.models.single { it.catalog.recommended }
            assertTrue(row.pendingDamaged); assertFalse(row.installed); assertFalse(row.damaged)
        } finally { pending.deleteRecursively() }
    }

    @Test fun oneClickCanCompleteAnExistingBaseInstallationAndForegroundDenialPreservesIt() {
        val app = RuntimeEnvironment.getApplication()
        attachPackagedAssets(app)
        val directory = seedManifest(AnimaHaremManifest.ASSET)
        val original = File(directory, "manifest.json").readBytes()
        val attempted = AtomicBoolean(false)
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent): ComponentName? {
                attempted.set(true); throw SecurityException("synthetic denial")
            }
        }
        try {
            repository = newRepository(context); awaitIdle(null)
            repository.downloadSelected(AnimaModelCatalog.harem1mp.id)
            awaitIdle("ANIMA_TRANSFER_FOREGROUND_FAILED")
            assertTrue(attempted.get())
            org.junit.Assert.assertArrayEquals(original, File(directory, "manifest.json").readBytes())
            assertEquals(listOf(8, 12), repository.state.value.models.single { it.catalog.recommended }.supportedSteps)
        } finally { directory.deleteRecursively() }
    }

    @Test fun alreadyCompleteSetupDoesNotStartAnotherForegroundTransfer() {
        val app = RuntimeEnvironment.getApplication()
        attachPackagedAssets(app)
        val directory = seedManifest(AnimaHaremManifest.EXTRA_ASSET)
        val attempted = AtomicBoolean(false)
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent): ComponentName? {
                attempted.set(true); throw AssertionError("Already complete")
            }
        }
        try {
            repository = newRepository(context); awaitIdle(null)
            repository.downloadSelected(AnimaModelCatalog.harem1mp.id); awaitIdle(null)
            assertFalse(attempted.get())
            assertEquals(listOf(6, 8, 10, 12), repository.state.value.models.single { it.catalog.recommended }.supportedSteps)
        } finally { directory.deleteRecursively() }
    }

    // 只布置固定清单以验证仓库编排；不把元数据哨兵当作完整3.46GB模型或设备出图。
    private fun seedManifest(name: String): File = File(KiyoriPaths.animaModelsDir(RuntimeEnvironment.getApplication()),
        AnimaModelCatalog.harem1mp.id).apply { check(mkdirs()); File(this, "manifest.json").writeBytes(asset(name)) }

    private fun asset(name: String): ByteArray {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "tools/anima/harem_1mp_source.json").isFile }
        return File(root, "apps/android/src/main/assets/$name").readBytes()
    }

    private fun attachPackagedAssets(app: Context) {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "tools/anima/harem_1mp_source.json").isFile }
        val assets = File(root, "apps/android/src/main/assets")
        val archive = File(app.cacheDir, "anima-real-test-assets.zip")
        java.util.zip.ZipOutputStream(archive.outputStream()).use { zip ->
            for (folder in listOf("anima/harem1mp", "anima/harem-steps")) {
                File(assets, folder).walkTopDown().filter { it.isFile }.forEach { file ->
                    zip.putNextEntry(java.util.zip.ZipEntry("assets/" + file.relativeTo(assets).invariantSeparatorsPath))
                    file.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                }
            }
        }
        val cookie = org.robolectric.util.ReflectionHelpers.callInstanceMethod<Int>(app.assets, "addAssetPath",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(String::class.java, archive.absolutePath))
        assertTrue("Packaged asset path must be loaded", cookie > 0)
        app.assets.open(AnimaHaremManifest.ASSET).use { org.junit.Assert.assertArrayEquals(asset(AnimaHaremManifest.ASSET), it.readBytes()) }
    }

    private fun awaitIdle(error: String?) = runBlocking {
        try { withTimeout(5_000) {
            // operation 的空闲发布早于恢复屏障完成；先等待屏障，避免命令仍排队时误认已结束。
            val ready = AnimaModelRepository::class.java.getDeclaredField("ready").run {
                isAccessible = true
                get(repository) as kotlinx.coroutines.CompletableDeferred<*>
            }
            ready.await()
            repository.state.first { it.operation == null && it.errorCode == error }
        } }
        catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Model state did not finish: phase=${repository.state.value.operation}, error=${repository.state.value.errorCode}, expected=$error", failure)
        }
    }
}
