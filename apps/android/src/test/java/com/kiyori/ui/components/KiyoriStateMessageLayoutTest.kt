package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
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
class KiyoriStateMessageLayoutTest {
    @Test fun shortWindowCanScrollPastLongTextAndReachTheRecoveryAction() {
        for (dark in listOf(false, true)) {
            var retried = false
            renderKiyoriLayout(280, font = 2f, dark = dark, height = 168) {
                Surface(Modifier.fillMaxSize()) {
                    KiyoriStateMessage(
                        title = "没有匹配的结果",
                        description = "检查名称或关键字。你也可以更换来源，然后重新发起搜索。",
                        icon = Icons.Outlined.Search,
                        action = { TextButton(onClick = { retried = true }) { Text("重新搜索") } },
                    )
                }
            }.use { page ->
                page.capture("state-short-start-$dark")
                val scroll = page.nodes().single { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
                val range = scroll.config[SemanticsProperties.VerticalScrollAxisRange]
                assertTrue(range.maxValue() > 0f)
                assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, range.maxValue()))
                page.settle()
                page.capture("state-short-end-$dark")
                val target = page.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }.boundsInRoot
                assertTrue("Recovery action: $target", target.width >= 48f && target.height >= 48f)
                page.tap(target.center.x, target.center.y)
                assertTrue(retried)
            }
        }
    }

    @Test fun lazyListOwnsItsScrollAndMessageKeepsAReadableCenteredWidth() {
        for (width in listOf(320, 960)) {
            renderKiyoriLayout(width, height = 460) {
                Surface(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            KiyoriStateMessage(
                                "没有找到匹配项", "试试缩短关键词，或检查已启用的来源。",
                                icon = Icons.Outlined.Search,
                                action = { FilledTonalButton(onClick = {}) { Text("选择来源") } },
                            )
                        }
                    }
                }
            }.use { page ->
                val nodes = page.nodes()
                assertEquals(1, nodes.count { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) })
                val heading = nodes.single { it.config.contains(SemanticsProperties.Heading) }.boundsInRoot
                assertEquals(width / 2f, heading.center.x, 1f)
                nodes.filter { it.config.contains(SemanticsProperties.Text) }.forEach {
                    assertTrue("Message too wide: " + it.boundsInRoot, it.boundsInRoot.width <= 480f)
                }
                page.capture("state-list-$width")
            }
        }
    }

    @Test fun loadingNeverFlashesOnCompletionAndDelayChangesStartANewWait() {
        var loading by mutableStateOf(false)
        var delay by mutableLongStateOf(200L)
        val frames = mutableListOf<Boolean>()
        renderKiyoriLayout(320, height = 100) {
            val visible = rememberDelayedLoading(loading, delay)
            SideEffect { frames += visible }
        }.use { page ->
            assertEquals(false, frames.last())
            loading = true
            page.settle()
            assertEquals(true, frames.last())
            frames.clear()
            loading = false
            page.settle()
            assertTrue(frames.isNotEmpty() && frames.none { it })
            loading = true
            delay = 60_000L
            page.settle()
            assertEquals(false, frames.last())
            delay = 200L
            page.settle()
            assertEquals(true, frames.last())
            delay = 60_000L
            page.settle()
            assertEquals(false, frames.last())
            delay = 0L
            page.settle()
            assertEquals(true, frames.last())
        }
    }
}
