package com.kiyori.runtime.avatar

import android.app.Application
import com.kiyori.feature.floating.ui.pet.AvatarEmotionManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.avatar.common.state.AvatarEmotion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class AvatarEmotionPrivacyTest {
    @Test
    fun inferencePreservesTriggersWithoutLoggingRepliesOrKeys() = runBlocking {
        AppLogger.bindContext(RuntimeEnvironment.getApplication())
        val previous = AppLogger.enableFileLogging
        try {
            for (enabled in listOf(false, true)) {
                ShadowLog.clear()
                AppLogger.enableFileLogging = enabled
                val probe = "avatar-log-probe-$enabled"
                AppLogger.d("AvatarPrivacyProbe", probe)

                val tagged = "synthetic-reply 开心<mood>happy</mood><MOOD> Aojiao </MOOD>"
                val custom = "synthetic-reply 难过 开心<mood>Fixture Motion</mood>"
                with(AvatarEmotionManager) {
                    assertEquals("aojiao", extractMoodTagValue(tagged))
                    assertEquals(AvatarEmotion.CONFUSED, analyzeEmotion(tagged))
                    assertEquals("fixture_motion", extractMoodTagValue(custom))
                    assertEquals(AvatarEmotion.HAPPY, analyzeEmotion(custom))
                    assertEquals("synthetic-reply 难过 开心", stripXmlLikeTags(custom))
                    assertEquals(AvatarEmotion.IDLE, analyzeEmotion("synthetic-reply"))
                }

                // 使用沙箱内的同队列读取作为写入屏障，探针确保空日志不会让断言误通过。
                val file = KiyoriLogger.readApplicationLogTail()
                val system = ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}" }
                assertTrue(probe in system)
                assertEquals(enabled, probe in file)
                for (output in listOf(system, file)) {
                    for (value in listOf("synthetic-reply", "aojiao", "Fixture Motion", "fixture_motion")) {
                        assertFalse("Avatar input reached diagnostics", output.contains(value, ignoreCase = true))
                    }
                }
            }
        } finally {
            AppLogger.enableFileLogging = previous
        }
    }
}
