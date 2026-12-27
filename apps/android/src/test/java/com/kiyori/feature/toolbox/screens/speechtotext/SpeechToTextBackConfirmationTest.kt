package com.kiyori.feature.toolbox.screens.speechtotext

import android.app.Application
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.design.theme.softwareCanvasAppearance
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.ui.components.NativeDialogHarness
import com.kiyori.ui.speech.SpeechProfilesState
import com.kiyori.ui.speech.SpeechProfilesViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpeechToTextBackConfirmationTest {
    private val state = MutableStateFlow(TranscriptionState(phase = TranscriptionPhase.TRANSCRIBING))
    private val model = mock<SpeechToTextViewModel>()
    private val profilesModel = mock<SpeechProfilesViewModel>()
    private var returns = 0
    private lateinit var systemBack: () -> Unit

    private val local = SttProfile("local", "Local", SpeechServiceType.SHERPA_NCNN, SttHttpConfig("", "", ""), 1, 1)

    @Test fun microphoneRequestRequiresTheSameConfigurationLanguageAndReadyModel() {
        val request = RecordingPermissionRequest(local, "zh")
        assertTrue(request.matches(local.copy(), "zh", saving = false, sherpaReady = true))
        assertFalse(request.matches(null, "zh", false, true))
        assertFalse(request.matches(local.copy(updatedAt = 2), "zh", false, true))
        assertFalse(request.matches(local.copy(httpConfig = local.httpConfig.copy(modelName = "other")), "zh", false, true))
        assertFalse(request.matches(local.copy(serviceType = SpeechServiceType.DOUBAO_WEB_STT), "zh", false, true))
        assertFalse(request.matches(local, "en", false, true))
        assertFalse(request.matches(local, "zh", true, true))
        assertFalse(request.matches(local, "zh", false, false))
        val incomplete = local.copy(serviceType = SpeechServiceType.OPENAI_STT)
        assertFalse(RecordingPermissionRequest(incomplete, "zh").matches(incomplete, "zh", false, true))
    }

    @Test fun permissionResultCannotBeReplayedOrConsumedByTheNextVisit() {
        val slot = RecordingPermissionSlot()
        slot.begin(local, "zh")
        val first = checkNotNull(slot.pending)
        slot.begin(local, "en")
        assertSame(first, slot.pending)
        slot.clear()
        assertFalse(slot.consume(first))
        slot.begin(local, "zh")
        val second = checkNotNull(slot.pending)
        assertFalse(slot.consume(first))
        assertSame(second, slot.pending)
        assertTrue(slot.consume(second))
        assertFalse(slot.consume(second))
        assertNull(slot.pending)
    }

    @Test fun naturalCompletionWhileAskingToReturnKeepsTranscriptOnScreen() {
        openScreen().use { screen ->
            systemBack()
            screen.frames()
            assertTrue(screen.hasText(label(R.string.speech_stt_keep_working)))

            state.value = TranscriptionState(text = "已识别正文")
            screen.frames()
            assertEquals(0, returns)
            verify(model, never()).cancel()

            screen.click(label(R.string.speech_stt_keep_working))
            assertTrue(screen.hasText("已识别正文"))
            assertEquals(0, returns)
        }
    }

    @Test fun confirmedReturnWaitsForTranscriptionToReleaseItsResources() {
        openScreen().use { screen ->
            systemBack()
            screen.frames()
            screen.click(label(R.string.speech_stt_cancel_confirm))
            verify(model).cancel()
            assertEquals(0, returns)

            state.value = TranscriptionState()
            screen.frames()
            assertEquals(1, returns)
        }
    }

    private fun openScreen(): NativeDialogHarness {
        whenever(model.state).thenReturn(state)
        whenever(profilesModel.state).thenReturn(MutableStateFlow(SpeechProfilesState()))
        return NativeDialogHarness {
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            systemBack = dispatcher::onBackPressed
            CompositionLocalProvider(softwareCanvasAppearance(dark = false)) {
                SpeechToTextScreen(onSettings = {}, onBack = { returns++ }, model = model, profilesModel = profilesModel)
            }
        }
    }

    private fun label(id: Int): String = ApplicationProvider.getApplicationContext<Application>().getString(id)
}
