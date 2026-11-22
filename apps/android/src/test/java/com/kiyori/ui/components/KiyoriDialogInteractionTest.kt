package com.kiyori.ui.components

import android.app.Application
import androidx.activity.ComponentDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** 直接操作生产弹窗，覆盖任务进行中误关闭与整行选择，避免只验证源码形状。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriDialogInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun busyConfirmationBlocksButtonsAndBackUntilTaskFinishes() {
        val busy = mutableStateOf(true)
        var confirms = 0
        var dismisses = 0
        compose.setContent {
            DialogTestTheme {
                KiyoriConfirmDialog("清理数据", "删除后不可恢复", { confirms++ }, { dismisses++ },
                    confirmText = "执行清理", dismissText = "取消清理", busy = busy.value, destructive = true)
            }
        }
        compose.onNodeWithText("执行清理").assertIsNotEnabled()
        compose.onNodeWithText("取消清理").assertIsNotEnabled()
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
            assertEquals(0, dismisses)
            busy.value = false
        }
        compose.onNodeWithText("执行清理").performClick()
        compose.onNodeWithText("取消清理").performClick()
        compose.runOnIdle { assertEquals(1, confirms); assertEquals(1, dismisses) }
    }

    @Test fun choiceRowHasOneRadioTargetAndDeliversTheSelectedValue() {
        var selected: String? = null
        compose.setContent {
            DialogTestTheme {
                KiyoriChoiceDialog("选择模式", listOf("默认", "自定义"), "默认", { it }, { selected = it }, {})
            }
        }
        compose.onNodeWithText("默认").assertIsSelected()
        compose.onNodeWithText("自定义").assertIsNotSelected().performClick()
        compose.runOnIdle { assertEquals("自定义", selected) }
    }

    @Composable
    private fun DialogTestTheme(content: @Composable () -> Unit) {
        MaterialTheme(content = content)
    }
}
