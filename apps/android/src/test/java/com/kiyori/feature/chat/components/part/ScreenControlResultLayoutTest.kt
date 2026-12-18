package com.kiyori.feature.chat.components.part

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.feature.chat.components.ManagedVirtualDisplayCard
import com.kiyori.runtime.tools.agent.session.*
import com.kiyori.ui.common.displays.VirtualDisplayFloatingWindowChrome
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w420dp-h960dp-mdpi")
class ScreenControlResultLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test fun narrowUnconfirmedCardKeepsRecoveryAndBothActionsReachable() = inspect(false, 272, 1.55f)
    @Test fun darkVerifiedCardSeparatesAcceptedActionsFromKeys() = inspect(true, 368, 1f)

    @Test fun pausedWindowShowsItsActualChannelAndDestructiveActionNeedsConfirmation() {
        var stopped = 0
        var closed = 0
        var shown = 0
        var resumed = 0
        val display = ManagedVirtualDisplay("win", 169, "hosted", 4, 720, 1120, true,
            packageName = "example.calc", appLabel = "计算器", activeRunId = "run", isDocked = true)
        val snapshot = AutomationSessionSnapshot(
            runId = "run", stateRevision = 1, controlEpoch = 3,
            owner = OwnerIdentity("chat:a", AutomationSource.CHAT, "a", "turn", "win"),
            intentSummary = "按键", targetAppPackage = display.packageName, targetAppLabel = display.appLabel,
            isHostedDisplay = true, displayId = 169, taskState = TaskState.OBSERVING,
            controlState = ControlState.PAUSED, displayState = DisplayState.READY, previewState = PreviewState.DOCKED,
            outcomeState = OutcomeState.PENDING, cleanupState = CleanupState.NOT_NEEDED,
            capabilities = UiCapabilities(inspectTree = true), executedSteps = 8, maxSteps = 31, currentStatusText = "",
            observationChannel = "HOSTED_VISUAL", confirmedKeys = "6/11",
        )
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.45f)) {
                KiyoriTheme(lightColorScheme()) {
                    Box(Modifier.width(272.dp).testTag("window")) {
                        ManagedVirtualDisplayCard(display, snapshot, false, { shown++ }, {}, {}, { stopped++ }, { closed++ }) {
                            check(it == snapshot)
                            resumed++
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("已暂停", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("仅画面", substring = true, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("已确认按键 6/11").assertIsDisplayed()
        rule.onNodeWithText("换应用").assertDoesNotExist()
        save("window", "window-272")
        rule.onNodeWithText("继续").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("停止任务").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("显示").assertHasClickAction().performClick()
        rule.onNodeWithContentDescription("销毁小窗").assertIsDisplayed().assertWidthIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("保留小窗").performClick()
        rule.runOnIdle { check(resumed == 1 && stopped == 1 && shown == 1 && closed == 0) }
        rule.onNodeWithContentDescription("销毁小窗").performClick()
        rule.onNodeWithText("销毁小窗").performClick()
        rule.runOnIdle { check(closed == 1) }
    }

    @Test fun floatingSmallWindowConfirmationsRenderInlineWithoutAndroidDialog() {
        var closed = 0
        val snapshot = AutomationSessionSnapshot(
            runId = "run_overlay", stateRevision = 1, controlEpoch = 2,
            owner = OwnerIdentity("chat:a", AutomationSource.CHAT, "a", "turn", "win"),
            intentSummary = "测试小窗", targetAppPackage = "tv.danmaku.bili", targetAppLabel = "哔哩哔哩",
            isHostedDisplay = true, displayId = 169, taskState = TaskState.ACTING,
            controlState = ControlState.AI, displayState = DisplayState.READY, previewState = PreviewState.FLOATING,
            outcomeState = OutcomeState.PENDING, cleanupState = CleanupState.NOT_NEEDED,
            capabilities = UiCapabilities(inspectTree = true), executedSteps = 2, maxSteps = 20, currentStatusText = "点击投稿",
        )
        rule.setContent {
            KiyoriTheme(lightColorScheme()) {
                Box(Modifier.size(280.dp, 460.dp)) {
                    VirtualDisplayFloatingWindowChrome(
                        snapshot = snapshot,
                        appDisplayName = "哔哩哔哩",
                        currentPackageName = "tv.danmaku.bili",
                        displayId = 169,
                        isExpanded = false,
                        showAuraGlow = false,
                        blockedTouchHintVisible = false,
                        onDragStart = { _, _ -> },
                        onDragMove = { _, _ -> },
                        onDragEnd = {},
                        onResizeStart = { _, _, _ -> },
                        onResizeMove = { _, _ -> },
                        onResizeEnd = {},
                        onCollapseToDocked = {},
                        onToggleExpand = {},
                        onMoveToMainConfirmed = {},
                        onStopAndClose = { closed++ },
                        onCancelAutoFinish = {},
                        onLaunchAppInThisWindow = { _, _, done -> done() },
                        onPause = {},
                        onResumeOrHandBack = {},
                        onTakeOver = {},
                        onOpenSupplement = {},
                        onSubmitSupplement = {},
                        onCancelSupplement = {},
                        onVirtualBack = {},
                        previewContent = {},
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("关闭并销毁小窗").performClick()
        rule.onNodeWithText("关闭并销毁小窗 #169？").assertIsDisplayed()
        // 严禁使用 Android Dialog（无 Activity token 的 TYPE_APPLICATION_OVERLAY 会触发 BadTokenException）
        rule.onAllNodes(isDialog()).assertCountEquals(0)
        rule.onNodeWithText("保留小窗").performClick()
        rule.onNodeWithText("关闭并销毁小窗 #169？").assertDoesNotExist()
        rule.runOnIdle { check(closed == 0) }
        rule.onNodeWithContentDescription("关闭并销毁小窗").performClick()
        rule.onNodeWithText("销毁小窗").performClick()
        rule.runOnIdle { check(closed == 1) }
    }

    private fun inspect(verified: Boolean, width: Int, fontScale: Float) {
        val data = PhoneAutomationResultData(
            toolName = "screen_control_run", runId = null, status = if (verified) "verified" else "unverified",
            screen = "小窗接管", targetApp = "计算器", intent = "核对百分数运算",
            conclusion = if (verified) "按比例计算，提交后屏幕显示 663。" else "等号已受理，尚未读到最终结果。",
            lastVerifiedFact = if (verified) "已确认按比例计算和全部按键。" else null,
            reasonCode = if (verified) null else "KEYPAD_EFFECT_PENDING",
            nextAction = if (verified) null else "请先核对屏幕，避免重复提交。",
            cleanup = null, stepsExecuted = 17, maxSteps = 31, roundsUsed = 18,
            recentTrace = "进入设置 -> 确认模式 -> 输入算式",
            confirmedKeys = if (verified) "11/11" else "10/11", channel = "HOSTED_SEMANTIC",
        )
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                KiyoriTheme(if (verified) darkColorScheme() else lightColorScheme()) {
                    Box(Modifier.width(width.dp).testTag("result")) { PhoneAutomationResultCard(data) }
                }
            }
        }
        rule.onNodeWithText(if (verified) "已核验完成" else "未确认完成", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("已确认按键 " + data.confirmedKeys).assertIsDisplayed()
        rule.onNodeWithText("核验依据").assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("步骤 3").assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("复制摘要").assertIsDisplayed().assertHasClickAction()
        if (!verified) rule.onNodeWithText(requireNotNull(data.nextAction)).assertIsDisplayed()
        save("result", "result-$width")
    }

    private fun save(tag: String, name: String) {
        val bitmap = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val file = File("build/outputs/ui-design/screen-control/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
