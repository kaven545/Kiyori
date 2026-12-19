package com.kiyori.ui.components

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.kiyori.capability.entitlement.KiyoriEntitlementAccess
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriActivationCodeFieldLayoutTest {
    @Test fun entitlementStatusChangesRetireThePreviousLabel() {
        val states = listOf(
            KiyoriEntitlementAccess.Unconfigured("preview") to "未配置服务",
            KiyoriEntitlementAccess.TransferPending("preview", null) to "换绑冷却中",
            KiyoriEntitlementAccess.Locked("preview", "license_expired") to "授权已过期",
            KiyoriEntitlementAccess.GrantedOnline("preview", null, null) to "已授权",
        )
        var status by mutableStateOf(states.first().first)
        renderKiyoriLayout(280, font = 2f, height = 100) {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.padding(16.dp)) {
                    KiyoriEntitlementStatusPill(status)
                }
            }
        }.use { page ->
            for ((state, label) in states) {
                status = state
                page.settle()
                val texts = page.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
                assertEquals(listOf(label), texts.map { it.text })
            }
        }
    }

    @Test fun unrecognizedTextAndNonTextClipsNeverReplaceADraft() {
        val events = mutableListOf<Boolean>()
        var draft by mutableStateOf("DRAFT")
        var enabled by mutableStateOf(true)
        renderKiyoriLayout(280, font = 2f, height = 240) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.padding(16.dp)) {
                    KiyoriActivationCodeField(
                        value = draft, onValueChange = { draft = it },
                        label = "激活码", placeholder = "输入完整激活码",
                        pasteContentDescription = "智能粘贴", enabled = enabled,
                        onPasteResult = { events += it },
                    )
                }
            }
        }.use { page ->
            val clipboard = page.view.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            fun pasteTarget() = page.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }.boundsInRoot
            fun paste(clip: ClipData) {
                clipboard.setPrimaryClip(clip)
                val target = pasteTarget()
                assertTrue("Paste target: $target", target.width >= 48f && target.height >= 48f)
                page.tap(target.center.x, target.center.y)
            }
            val target = pasteTarget()
            paste(ClipData.newPlainText("test", "Unrelated message"))
            assertEquals("DRAFT", draft)
            paste(ClipData.newRawUri("test", android.net.Uri.parse("content://example.invalid/message")))
            assertEquals("DRAFT", draft)
            val sample = "DEMO-" + "ABCDE-".repeat(4) + "ABCDEF"
            paste(ClipData.newPlainText("test", "Example: " + sample.lowercase() + "."))
            assertEquals(sample, draft)
            assertEquals(target, pasteTarget())
            assertEquals(listOf(false, false, true), events)
            enabled = false
            page.settle()
            paste(ClipData.newPlainText("test", sample.replace("DEMO", "TEST")))
            assertEquals(sample, draft)
            assertEquals(3, events.size)
        }
    }
}
