package com.webtoapp.embedded

import android.content.Context
import android.content.ContextWrapper
import com.webtoapp.core.logging.AppLogger
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class StudioLogRotationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class IsolatedFilesContext(
        base: Context,
        private val customFilesDir: File,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = customFilesDir
    }

    @Before
    fun setUp() {
        AppLogger.resetForTest()
    }

    @After
    fun tearDown() {
        AppLogger.resetForTest()
    }

    @Test
    fun disabledFileLoggingDoesNotCreateLogDirectory() {
        val root = tempFolder.newFolder("disabled_logs")
        val ctx = IsolatedFilesContext(RuntimeEnvironment.getApplication(), root)

        AppLogger.init(ctx, fileLoggingEnabled = false)
        AppLogger.e("TestTag", "early error when file logging off")
        AppLogger.shutdown()

        assertFalse("Disabled file logging must not create logs directory", File(root, "logs").exists())
    }

    @Test
    fun headerPrecedesFirstErrorAndActiveFilesSurvive() {
        val root = tempFolder.newFolder("active_logs")
        val logsDir = File(root, "logs").apply { mkdirs() }

        // 预先放入 24 个历史日志（超过 MAX_LOG_FILES=20），并对最旧的一个持有文件排他锁模拟兄弟进程活跃日志。
        val oldestLocked = File(logsDir, "run_20200101_000001_SIBLING.log").apply {
            writeText("sibling active log\n")
            setLastModified(1_000L)
        }
        val staleDeletable = mutableListOf<File>()
        for (i in 2..24) {
            val f = File(logsDir, "run_20200101_0000${"%02d".format(i)}_OLD.log").apply {
                writeText("old log $i\n")
                setLastModified(i * 1_000L)
            }
            staleDeletable += f
        }

        val siblingRaf = RandomAccessFile(oldestLocked, "rw")
        val siblingLock = siblingRaf.channel.tryLock()
        try {
            val ctx = IsolatedFilesContext(RuntimeEnvironment.getApplication(), root)
            AppLogger.init(ctx, fileLoggingEnabled = true)
            // 在初始化返回后立即发出一条 ERROR，验证它不会抢在启动头之前写入也不会丢失
            AppLogger.e("EarlyBoot", "first-error-line")
            AppLogger.flush()
            AppLogger.shutdown()

            val activeFile = File(requireNotNull(AppLogger.getLogFilePath()))
            assertTrue("Active session log file must exist", activeFile.isFile)
            val content = activeFile.readText()
            val headerIdx = content.indexOf("应用启动 - WebToApp 运行日志")
            val errorIdx = content.indexOf("first-error-line")
            assertTrue("Startup header missing from log file", headerIdx >= 0)
            assertTrue("Early error missing from log file", errorIdx >= 0)
            assertTrue("Startup header must precede first early error", headerIdx < errorIdx)

            // 兄弟进程正在写且被锁定的文件，尽管最旧也必须存活
            assertTrue("Locked sibling log must survive cleanup", oldestLocked.exists())
            // 非锁定超额旧文件已被清理一部分
            assertTrue("Unreferenced old logs should be pruned", staleDeletable.any { !it.exists() })
        } finally {
            runCatching { siblingLock?.release() }
            runCatching { siblingRaf.close() }
        }
    }
}
