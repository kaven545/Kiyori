package com.kiyori.ui.components

import android.app.Application
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import com.kiyori.feature.toolbox.screens.questionbank.PracticeComfortSettings
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.PracticeOrderMode
import com.kiyori.feature.toolbox.screens.questionbank.PracticeSessionItem
import com.kiyori.feature.toolbox.screens.questionbank.PracticeSessionState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.feature.toolbox.screens.questionbank.ui.PracticeBottomActionBar
import com.kiyori.feature.toolbox.screens.questionbank.ui.PracticeComfortDialog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Adaptive10A2Test {
    private val question = QuestionItem(
        questionId = "q", occurrenceId = 7L, versionId = "v", canonicalType = "简答题",
        rawType = "", typeLabel = "简答题", typeOrder = 0, questionYear = null, sourceCode = "",
        stem = "示例", options = emptyList(), answer = null, normalizedAnswer = null, point = null, explanation = null,
    )

    private fun bar(
        width: Int, height: Int = 400, font: Float = 2f, mode: PracticeMode = PracticeMode.PRACTICE,
        draft: String = "", busy: Boolean = false, direction: LayoutDirection = LayoutDirection.Ltr,
        send: (String) -> Unit,
    ): KiyoriRenderedLayout {
        val item = PracticeSessionItem(2, question, isFavorite = true, isWrong = true)
        val session = PracticeSessionState(
            sessionId = "s", collectionId = "c", title = "示例", displayPath = "", mode = mode,
            orderMode = PracticeOrderMode.SEQUENTIAL, status = "active", savedKind = "wrong",
            totalQuestions = 3, answeredCount = 0, correctCount = null, wrongCount = null, ungradedCount = null,
            createdAt = "", completedAt = null, durationMs = 0L, archivedAt = null, lastPosition = 2,
            items = listOf(item.copy(position = 1), item, item.copy(position = 3)),
        )
        return renderKiyoriLayout(width, font, height = height) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = "题面" })
                    PracticeBottomActionBar(
                        session, item, draft, hasPrev = true, hasNext = true, busy = busy,
                        onPrev = { send("上一题") }, onOpenJump = { send("题号") },
                        onSubmitCurrent = { send(it) }, onToggleFavorite = { send("已藏") },
                        onRemoveWrong = { send("移出错题") }, onNext = { send("下一题") },
                    )
                }
            }
        }
    }

    private fun merged(view: View): List<SemanticsNode> = buildList {
        fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
        fun find(root: View) {
            if (root is ViewRootForTest) visit(root.semanticsOwner.rootSemanticsNode)
            else if (root is ViewGroup) repeat(root.childCount) { find(root.getChildAt(it)) }
        }
        find(view)
    }

    private fun List<SemanticsNode>.named(label: String) = single { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true ||
            node.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(label)
    }

    @Test fun wrongAndBookmarkedActionsStayDistinctAcrossTheFiveSlotBoundary() {
        val labels = listOf("上一题", "题号", "已藏", "移出错题", "下一题")
        for (width in listOf(280, 295, 296, 297, 600)) {
            val sent = mutableListOf<String>()
            bar(width, font = if (width == 280) 2f else 1f, direction = LayoutDirection.Rtl) { sent += it }.use { ui ->
                val nodes = merged(ui.view)
                val areas = labels.map { nodes.named(it).boundsInRoot }
                areas.forEachIndexed { index, area ->
                    assertTrue("$width $area", area.width >= 48 && area.height >= 48)
                    assertTrue("$areas", areas.drop(index + 1).none { it.overlaps(area) })
                    ui.tap(area.center.x, area.center.y)
                }
                assertEquals(labels, sent)
                if (width < 296) assertTrue(areas.last().top > areas.first().top)
                assertTrue(nodes.named("题面").boundsInRoot.height >= 48)
            }
        }
    }

    @Test fun submitAndTestSaveExcludeRemovalAndRejectBusyClicks() {
        for ((mode, label) in listOf(PracticeMode.PRACTICE to "提交答案", PracticeMode.TEST to "保存答案")) {
            for (busy in listOf(false, true)) {
                val sent = mutableListOf<String>()
                bar(280, mode = mode, draft = "draft", busy = busy) { sent += it }.use { ui ->
                    val nodes = merged(ui.view)
                    assertEquals(4, nodes.count { it.config.getOrNull(SemanticsProperties.Role) == Role.Button })
                    assertFalse(nodes.any { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("移出错题") })
                    val button = nodes.named(label)
                    assertEquals(busy, SemanticsProperties.Disabled in button.config)
                    val center = button.boundsInRoot.center
                    ui.tap(center.x, center.y)
                    if (busy) button.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
                    assertEquals(if (busy) emptyList() else listOf("draft"), sent)
                }
            }
        }
    }

    @Test fun shortBodyKeepsThePrimaryFixedWhileTheOtherButtonsScroll() {
        for ((draft, label) in listOf("" to "下一题", "draft" to "提交答案")) {
            val sent = mutableListOf<String>()
            bar(280, height = 144, draft = draft) { sent += it }.use { ui ->
                val nodes = merged(ui.view)
                val primary = nodes.named(label).boundsInRoot
                assertTrue(primary.width >= 48 && primary.height >= 48)
                assertTrue(nodes.named("题面").boundsInRoot.height >= 48)
                val strip = nodes.single { SemanticsProperties.HorizontalScrollAxisRange in it.config }
                assertTrue(strip.config[SemanticsProperties.HorizontalScrollAxisRange].maxValue() > 0)
                assertTrue(strip.config[SemanticsActions.ScrollBy].action!!.invoke(1000f, 0f))
                ui.settle()
                val after = merged(ui.view)
                assertEquals(primary, after.named(label).boundsInRoot)
                val end = after.named(if (draft.isEmpty()) "移出错题" else "下一题").boundsInRoot
                assertTrue(end.width >= 48 && !end.overlaps(primary))
                ui.tap(primary.center.x, primary.center.y)
                assertEquals(listOf(draft.ifEmpty { label }), sent)
            }
        }
    }

    @Test fun shortSettingsDialogScrollsAllOptionsAndKeepsConfirmationOutsideTheViewport() {
        for (canEdit in listOf(false, true)) {
            val width = if (canEdit) 280 else 680
            val height = 280
            var settings by mutableStateOf(PracticeComfortSettings())
            var edits = 0
            var dismissed = 0
            renderKiyoriLayout(width, 2f, height = height) {
                PracticeComfortDialog(
                    settings, canEdit, onUpdate = { settings = it(settings) },
                    onEditCurrentQuestion = { edits++ }, onDismiss = { dismissed++ },
                )
            }.use { ui ->
                // Dialog 位于单独的窗口，按与宿主相同的短高重新测量。
                fun dialogNodes(): List<SemanticsNode> {
                    ui.settle()
                    val decor = requireNotNull(ShadowDialog.getLatestDialog().window).decorView
                    decor.forceLayout()
                    decor.measure(
                        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                    )
                    decor.layout(0, 0, width, height)
                    return merged(decor)
                }
                val initial = dialogNodes()
                val confirm = initial.named("完成").boundsInRoot
                assertTrue(confirm.height > 0 && confirm.bottom <= height)
                assertEquals(canEdit, initial.any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "编辑 / 勘误当前题目" } == true
                })
                fun reach(label: String): SemanticsNode {
                    val nodes = dialogNodes()
                    val body = nodes.single { SemanticsProperties.VerticalScrollAxisRange in it.config }
                    val item = nodes.filter { SemanticsActions.OnClick in it.config }.named(label)
                    val offset = item.positionInRoot.y + item.size.height / 2f - body.boundsInRoot.center.y
                    assertTrue(body.config[SemanticsActions.ScrollBy].action!!.invoke(0f, offset))
                    val after = dialogNodes()
                    val target = after.filter { SemanticsActions.OnClick in it.config }.named(label)
                    assertTrue("$label ${target.boundsInRoot}", target.boundsInRoot.height > 0)
                    assertEquals(confirm, after.named("完成").boundsInRoot)
                    assertTrue(!target.boundsInRoot.overlaps(confirm))
                    return target
                }
                for (label in listOf("小", "标准", "大", "特大", "立即", "0.35 秒", "0.8 秒", "允许左右滑动切题")) {
                    assertTrue(reach(label).config[SemanticsActions.OnClick].action!!.invoke())
                }
                assertEquals(3, settings.fontScaleLevel)
                assertEquals(800L, settings.speedAdvanceDelayMs)
                assertFalse(settings.swipeEnabled)
                if (canEdit) assertTrue(reach("编辑 / 勘误当前题目").config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(if (canEdit) 1 else 0, edits)
                assertTrue(dialogNodes().named("完成").config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(1, dismissed)
                assertTrue(dialogNodes().single { SemanticsActions.Dismiss in it.config }
                    .config[SemanticsActions.Dismiss].action!!.invoke())
                assertEquals(2, dismissed)
            }
        }
    }
}
