package com.kiyori.feature.anime

import android.app.Application
import android.content.ContextWrapper
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class AnimeSyncCredentialsTest {
    @get:Rule val temporary = TemporaryFolder()
    // 主机测试注入独立内存 key；生产默认仍只使用 AndroidKeyStore。
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private fun context(root: File) = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getFilesDir(): File = root
    }

    @Test fun roundTripAcrossInstancesKeepsPlaintextOffDisk() {
        val root = temporary.newFolder()
        AnimeSyncCredentials(context(root)) { key }.write(JSONObject().put("marker", "private-test-value"))
        assertEquals("private-test-value", AnimeSyncCredentials(context(root)) { key }.read().getString("marker"))
        assertFalse(File(root, "anime/sync-secrets.bin").readText().contains("private-test-value"))
    }

    @Test fun missingBaseRecoversEncryptedBackup() {
        val root = temporary.newFolder()
        val credentials = AnimeSyncCredentials(context(root)) { key }
        credentials.write(JSONObject().put("marker", "saved"))
        val disk = File(root, "anime/sync-secrets.bin")
        assertTrue(disk.renameTo(File(disk.path + ".bak")))
        assertEquals("saved", credentials.read().getString("marker"))
        assertTrue(disk.isFile)
    }

    @Test fun independentAccountAndDavUpdatesDoNotLoseEachOthersFields() {
        val root = temporary.newFolder()
        val first = AnimeSyncCredentials(context(root)) { key }
        val second = AnimeSyncCredentials(context(root)) { key }
        first.write(JSONObject().put("marker","preserved"))
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val writers = listOf("accountSetting","davSetting").mapIndexed { index,field -> Thread {
            started.countDown()
            try {
                check(release.await(5,TimeUnit.SECONDS))
                (if(index == 0) first else second).update { it.put(field,index) }
            } catch(e: Throwable) { failure.compareAndSet(null,e) }
        } }
        writers.forEach(Thread::start)
        assertTrue(started.await(5,TimeUnit.SECONDS)); release.countDown()
        writers.forEach { it.join(5000); assertFalse(it.isAlive) }
        assertNull(failure.get())
        val saved = first.read()
        assertEquals("preserved",saved.getString("marker"))
        assertEquals(0,saved.getInt("accountSetting")); assertEquals(1,saved.getInt("davSetting"))
    }

    @Test fun malformedEnvelopeRemainsAvailableForRecovery() {
        val root = temporary.newFolder()
        val disk = File(root, "anime/sync-secrets.bin")
        disk.parentFile!!.mkdirs()
        disk.writeText("malformed original")
        assertNotNull(runCatching { AnimeSyncCredentials(context(root)) { key }.read() }.exceptionOrNull())
        assertEquals("malformed original", disk.readText())
    }

    @Test fun separateInstancesSerializeReadWithCommit() {
        val root = temporary.newFolder()
        AnimeSyncCredentials(context(root)) { key }.write(JSONObject().put("marker", "old"))
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reading = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val result = AtomicReference<String?>()
        val writerCredentials = AnimeSyncCredentials(context(root)) {
            writing.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            key
        }
        val writer = Thread({
            try { writerCredentials.write(JSONObject().put("marker", "new")) }
            catch (e: Throwable) { failure.compareAndSet(null, e) }
        }, "anime-credentials-write")
        val reader = Thread({
            try {
                reading.countDown()
                result.set(AnimeSyncCredentials(context(root)) { key }.read().getString("marker"))
            } catch (e: Throwable) { failure.compareAndSet(null, e) }
        }, "anime-credentials-read")
        try {
            writer.start()
            assertTrue(writing.await(5, TimeUnit.SECONDS))
            reader.start()
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (reader.state != Thread.State.BLOCKED && reader.isAlive && System.nanoTime() < deadline) {
                Thread.yield()
            }
            // 检查实际等待共用 monitor，而非通过短暂 sleep 猜测任务执行顺序。
            assertEquals(Thread.State.BLOCKED, reader.state)
        } finally {
            release.countDown()
            writer.join(5000)
            reader.join(5000)
        }
        assertFalse(writer.isAlive)
        assertFalse(reader.isAlive)
        assertNull(failure.get())
        assertEquals("new", result.get())
    }
}
