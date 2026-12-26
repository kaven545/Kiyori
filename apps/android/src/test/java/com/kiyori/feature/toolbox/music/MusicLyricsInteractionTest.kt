package com.kiyori.feature.toolbox.music

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.style.TextAlign
import com.kiyori.runtime.player.MusicLyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicLyricsInteractionTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun longPressSelectsTheLineWithoutSeekingEvenWithTapToSeekDisabled() {
        val allowSeek = mutableStateOf(true)
        var sought: Double? = null
        val selected = mutableListOf<Int>()
        val lines = listOf(MusicLyricLine(1.0, "测试甲"), MusicLyricLine(5.0, "测试乙"))
        rule.setContent {
            MusicLyricsView(
                identity = "test", lines = lines, translated = emptyMap(),
                active = 0, fontSize = 16f, align = TextAlign.Center,
                showTranslation = false, allowSeek = allowSeek.value, canSeek = true,
                playing = false, visible = true, offset = 0.5,
                seek = { sought = it }, onExcerpt = { selected.add(it) },
            )
        }
        rule.onNodeWithText("测试乙").performTouchInput { longClick() }
        rule.runOnIdle {
            assertEquals(listOf(1), selected)
            assertNull(sought)
        }
        rule.onNodeWithText("测试乙").performClick()
        rule.runOnIdle {
            assertEquals(4.5, sought)
            sought = null
            allowSeek.value = false
        }
        rule.onNodeWithText("测试甲").performTouchInput { longClick() }
        rule.runOnIdle {
            assertEquals(listOf(1, 0), selected)
            assertNull(sought)
        }
    }
}
