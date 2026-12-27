package io.legado.app.ui.widget

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.constant.Status
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.support.ReaderRobolectricTestRunner
import io.legado.app.ui.book.audio.AudioPlayIntent
import io.legado.app.ui.book.audio.AudioPlayUiState
import io.legado.app.ui.book.audio.AudioProgressSlider
import io.legado.app.ui.book.readaloud.player.ReadAloudPlayerIntent
import io.legado.app.ui.book.readaloud.player.ReadAloudPlayerUiState
import io.legado.app.ui.book.readaloud.player.ReadAloudProgressSlider
import io.legado.app.ui.book.video.VideoControlsFrame
import io.legado.app.ui.book.video.VideoPlaybackProgress
import io.legado.app.ui.book.video.VideoProgressSlider
import io.legado.app.ui.theme.AppTheme
import io.legado.app.ui.widget.components.player.PlayerProgressSlider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import splitties.init.injectAsAppCtx

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w280dp-h600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ReaderInteractionAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private val label get() = RuntimeEnvironment.getApplication().getString(R.string.progress)
    private val slider get() = compose.onNodeWithContentDescription(label)
    private val config get() = slider.fetchSemanticsNode().config
    private val range get() = config[SemanticsProperties.ProgressBarRangeInfo]
    private val adjust get() = requireNotNull(config[SemanticsActions.SetProgress].action)

    private fun render(scrollToSlider: Boolean = false, content: @Composable () -> Unit) {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(AppUiConfiguration(), content = content)
            }
        }
        if (scrollToSlider) slider.performScrollTo()
        slider.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    private fun assertDisabled() {
        slider.assertIsNotEnabled()
        assertFalse(SemanticsActions.SetProgress in config)
        slider.performTouchInput {
            swipe(Offset(width * .1f, centerY), Offset(width * .9f, centerY), 300)
        }
    }

    @Test
    fun audioUsesIntegerMillisecondsAndRejectsInvalidOrEquivalentRequests() {
        val state = mutableStateOf(AudioPlayUiState(position = 1_000, duration = 4_000, status = Status.PAUSE))
        val intents = mutableListOf<AudioPlayIntent>()
        render { AudioProgressSlider(state.value, { intents.add(it) }) }
        assertEquals(ProgressBarRangeInfo(1_000f, 0f..4_000f), range)
        assertEquals("00:01 / 00:04", config[SemanticsProperties.StateDescription])
        val seek = adjust
        compose.runOnIdle {
            assertFalse(seek(Float.NaN))
            assertFalse(seek(Float.POSITIVE_INFINITY))
            assertFalse(seek(Float.NEGATIVE_INFINITY))
            assertFalse(seek(1_000.9f))
            assertTrue(seek(2_500.75f))
            assertTrue(seek(8_000f))
            assertEquals(listOf(AudioPlayIntent.SeekTo(2_500), AudioPlayIntent.SeekTo(4_000)), intents)
            state.value = state.value.copy(isLoading = true)
        }
        assertDisabled()
        compose.runOnIdle {
            assertFalse(seek(50f))
            state.value = state.value.copy(isLoading = false, status = Status.STOP)
        }
        assertDisabled()
        compose.runOnIdle { state.value = state.value.copy(duration = -1, status = Status.PLAY) }
        assertDisabled()
        compose.runOnIdle { assertEquals(2, intents.size) }
    }

    @Test
    fun speechAdjustsCharactersOnlyForAReadyChapter() {
        val state = mutableStateOf(
            ReadAloudPlayerUiState(
                chapterIndex = 3, chapterText = "文".repeat(200), chapterLength = 1,
                readAloudRunning = true, isPaused = true,
            )
        )
        val intents = mutableListOf<ReadAloudPlayerIntent>()
        render { ReadAloudProgressSlider(state.value, { intents.add(it) }) }
        assertDisabled()
        compose.runOnIdle { state.value = state.value.copy(chapterLength = 200) }
        assertEquals(ProgressBarRangeInfo(0f, 0f..200f), range)
        val seek = adjust
        compose.runOnIdle {
            assertTrue(seek(57.9f))
            state.value = state.value.copy(chapterIndex = 4)
        }
        compose.runOnIdle {
            assertFalse(seek(90f))
            state.value = state.value.copy(readAloudRunning = false)
        }
        assertDisabled()
        compose.runOnIdle { assertEquals(listOf(ReadAloudPlayerIntent.SeekTo(57)), intents) }
    }

    @Test
    fun videoConvertsFractionOnceAndRequiresMatchingSeekableDuration() {
        val progress = mutableStateOf(VideoPlaybackProgress())
        val duration = mutableStateOf<Long?>(null)
        val targets = mutableListOf<Long>()
        render { VideoProgressSlider(progress.value, duration.value, { targets.add(it) }) }
        assertDisabled()
        compose.runOnIdle { progress.value = VideoPlaybackProgress(1_000L, 8_000L) }
        assertDisabled()
        compose.runOnIdle { duration.value = 12_000L }
        assertDisabled()
        compose.runOnIdle { duration.value = 8_000L }
        assertEquals(ProgressBarRangeInfo(.125f, 0f..1f), range)
        val seek = adjust
        compose.runOnIdle {
            assertFalse(seek(.125f))
            assertFalse(seek(.12501f))
            assertTrue(seek(.25f))
            assertTrue(seek(-1f))
            assertEquals(listOf(2_000L, 0L), targets)
        }
    }

    @Test
    fun draggingRejectsSemanticSeekAndCancellationRestoresLatestPosition() {
        val state = mutableStateOf(AudioPlayUiState(position = 10, duration = 100, status = Status.PLAY))
        val intents = mutableListOf<AudioPlayIntent>()
        render { AudioProgressSlider(state.value, { intents.add(it) }) }
        val seek = adjust
        slider.performTouchInput {
            down(Offset(width * .1f, 1f))
            moveTo(Offset(width * .75f, 1f))
        }
        assertEquals(75f, range.current, 1f)
        compose.runOnIdle {
            assertFalse(seek(50f))
            state.value = state.value.copy(position = 30)
        }
        assertEquals(75f, range.current, 1f)
        slider.performTouchInput { cancel() }
        assertEquals(30f, range.current, 0f)
        compose.runOnIdle { assertTrue(intents.isEmpty()) }
    }

    @Test
    fun completedDragUsesLatestCallbackAndDurationChangeCancelsNextDrag() {
        val progress = mutableStateOf(VideoPlaybackProgress(0, 8_000))
        val first = mutableListOf<Long>()
        val second = mutableListOf<Long>()
        val changed = mutableStateOf(false)
        render {
            val useSecond = changed.value
            VideoProgressSlider(progress.value, progress.value.durationMs, {
                if (useSecond) second.add(it) else first.add(it)
            })
        }
        slider.performTouchInput {
            down(Offset(width * .1f, centerY))
            moveTo(center)
        }
        compose.runOnIdle { changed.value = true }
        slider.performTouchInput { up() }
        compose.runOnIdle {
            assertTrue(first.isEmpty())
            assertEquals(listOf(4_000L), second)
        }
        slider.performTouchInput {
            down(Offset(width * .1f, centerY))
            moveTo(center)
        }
        compose.runOnIdle { progress.value = VideoPlaybackProgress(0, 12_000) }
        slider.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(4_000L), second) }
    }

    @Test
    fun shortVideoOverlayScrollsVerticallyWithoutTakingOverHorizontalSeek() {
        val targets = mutableListOf<Long>()
        render(scrollToSlider = true) {
            VideoControlsFrame(Modifier.height(96.dp), topInset = false) { compact ->
                check(compact)
                Box(Modifier.align(Alignment.TopStart).testTag("top").size(48.dp))
                Column(Modifier.align(Alignment.BottomCenter)) {
                    VideoProgressSlider(VideoPlaybackProgress(0, 8_000), 8_000L, { targets.add(it) })
                    Box(Modifier.testTag("actions").size(48.dp))
                }
            }
        }
        compose.onNodeWithTag("actions").performScrollTo().assertIsDisplayed()
        slider.performScrollTo().performTouchInput {
            down(Offset(width * .1f, centerY))
            moveTo(center)
            up()
        }
        compose.runOnIdle { assertEquals(listOf(4_000L), targets) }
        compose.onNodeWithTag("top").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun malformedRangesOrCurrentNeverExposeAnAction() {
        val bounds = mutableStateOf(1f..1f)
        val current = mutableStateOf(1f)
        render {
            PlayerProgressSlider(
                value = current.value,
                valueRange = bounds.value,
                canSeek = true,
                label = label,
                valueText = { it.toString() },
                onValueChange = { error("Unexpected seek") },
            )
        }
        assertDisabled()
        compose.runOnIdle { bounds.value = 2f..1f }
        assertDisabled()
        compose.runOnIdle { bounds.value = 1f..Float.POSITIVE_INFINITY }
        assertDisabled()
        compose.runOnIdle {
            bounds.value = 0f..1f
            current.value = Float.NaN
        }
        assertDisabled()
    }
}
