package com.webtoapp.embedded

import android.app.Application
import android.content.Intent
import com.webtoapp.ui.screens.BuildLeaveAction
import com.webtoapp.ui.screens.BuildLeavePrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WorkshopCopyTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val building = BuildSessionSnapshot(7L, "sample", 42L, BuildSessionPhase.BUILDING)

    @Test
    fun buildPromptUsesAllSevenLocalesAndKeepsCancellationDistinctFromReturning() {
        val original = app.resources.configuration.locales
        val labels = mapOf(
            "en" to ("Cancel build" to "Go back and keep building"),
            "zh-CN" to ("取消构建" to "后台继续并返回"),
            "es" to ("Cancelar compilación" to "Volver sin cancelar"),
            "ko" to ("빌드 취소" to "빌드를 계속하고 돌아가기"),
            "ms" to ("Batal bina" to "Kembali dan teruskan binaan"),
            "id" to ("Batalkan build" to "Kembali dan lanjutkan build"),
            "pt-BR" to ("Cancelar compilação" to "Voltar sem cancelar"),
        )
        val running = labels.keys.map { tag ->
            workshopText(app, tag, cancelling = false).also { text ->
                assertEquals(tag, labels.getValue(tag).first, text.cancelBuild)
                assertEquals(tag, labels.getValue(tag).second, text.goBack)
            }
        }
        val cancelling = labels.keys.map { tag ->
            workshopText(app, tag, cancelling = true).also { assertNull(tag, it.cancelBuild) }
        }
        for (copies in listOf(running, cancelling)) {
            assertTrue(copies.all { it.title.isNotBlank() && it.message.isNotBlank() && it.goBack.isNotBlank() })
            assertEquals(7, copies.map { it.title }.distinct().size)
            assertEquals(7, copies.map { it.message }.distinct().size)
            assertEquals(7, copies.map { it.goBack }.distinct().size)
        }
        assertEquals(original, app.resources.configuration.locales)
    }

    @Test
    fun acceptedRawTagChangesEvenWhenTheDictionaryLanguageIsUnchanged() {
        WebToAppDesign.resetForTest()
        try {
            fun accept(tag: String, revision: Long): BuildLeaveText {
                WebToAppDesign.accept(
                    Intent().putExtra(WebToAppDesign.EXTRA_HOST_LANGUAGE, tag)
                        .putExtra("kiyori.appearance.revision", revision),
                )
                return workshopText(app, WebToAppDesign.currentHostLanguageTag, cancelling = false)
            }
            val malay = accept("ms", 1)
            val indonesian = accept("id", 2)
            assertNotEquals(malay, indonesian)
            assertEquals(indonesian, accept("ms", 1))
            assertEquals(indonesian, accept("in_ID", 3))
            assertEquals(accept("pt", 4), accept("pt-BR", 5))
        } finally {
            WebToAppDesign.resetForTest()
        }
    }

    private fun events(
        first: BuildLeaveAction,
        session: BuildSessionSnapshot? = building,
        disposed: Boolean = false,
    ): List<String> {
        val prompt = BuildLeavePrompt(building.appId, building.generation)
        if (disposed) prompt.expire()
        val calls = mutableListOf<String>()
        for (action in listOf(first, first, BuildLeaveAction.CANCEL_BUILD, BuildLeaveAction.GO_BACK)) {
            prompt.choose(
                action = action,
                current = session,
                close = { calls += "close" },
                cancelBuild = { calls += "cancel:$it" },
                onBack = { calls += "back" },
            )
        }
        return calls
    }

    @Test
    fun onlyOneActionCanRunAndTheDialogClosesFirst() {
        assertEquals(listOf("close"), events(BuildLeaveAction.STAY))
        assertEquals(listOf("close", "cancel:7"), events(BuildLeaveAction.CANCEL_BUILD))
        assertEquals(listOf("close", "back"), events(BuildLeaveAction.GO_BACK))
        val cancelling = building.copy(phase = BuildSessionPhase.CANCELLING)
        assertEquals(listOf("close"), events(BuildLeaveAction.CANCEL_BUILD, cancelling))
        assertEquals(listOf("close", "back"), events(BuildLeaveAction.GO_BACK, cancelling))
    }

    @Test
    fun anExpiredPromptCannotAffectTheNextBuildOrNavigateAway() {
        val stale = listOf(
            null,
            building.copy(appId = 8L),
            building.copy(generation = 43L),
            building.copy(phase = BuildSessionPhase.CANCELLED),
            building.copy(phase = BuildSessionPhase.SUCCEEDED),
            building.copy(phase = BuildSessionPhase.FAILED),
        )
        for (action in BuildLeaveAction.entries) {
            assertTrue(events(action, disposed = true).isEmpty())
            for (session in stale) {
                assertEquals(listOf("close"), events(action, session))
            }
        }
    }
}
