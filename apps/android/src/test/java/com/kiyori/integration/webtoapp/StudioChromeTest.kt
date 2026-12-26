package com.kiyori.integration.webtoapp

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.webtoapp.R as WtaR
import com.webtoapp.embedded.StudioBuildBottomBar
import com.webtoapp.embedded.StudioCreateAppBottomBar
import com.webtoapp.embedded.StudioGuardedDrawer
import com.webtoapp.embedded.StudioQuickActionItem
import com.webtoapp.embedded.StudioResponsiveQuickActions
import com.webtoapp.embedded.StudioStartupLanguage
import com.webtoapp.embedded.StudioSwitchControl
import com.webtoapp.embedded.StudioToolRow
import com.webtoapp.embedded.WebToAppDesign
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
class StudioChromeTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        WebToAppDesign.resetForTest()
        WebToAppDesign.install(KiyoriWebToAppChrome)
        WebToAppDesign.accept(
            Intent().apply {
                putExtra("kiyori.appearance.dark", false)
                putExtra("kiyori.appearance.revision", 1L)
                putExtra(WebToAppDesign.EXTRA_HOST_LANGUAGE, "zh")
            },
        )
    }

    @After
    fun tearDown() {
        WebToAppDesign.resetForTest()
    }

    @Test
    fun guardedDrawerSwitchAndRtlRows() {
        var dismissCount = 0
        var dismissEnabled by mutableStateOf(false)
        var switchChecked by mutableStateOf(false)
        var rowClicks = 0

        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                WebToAppDesign.Theme {
                    Box(Modifier.fillMaxSize()) {
                        StudioToolRow(
                            icon = Icons.Outlined.Build,
                            title = "工坊工具行",
                            subtitle = "RTL 镜像导航测试",
                            onClick = { rowClicks++ },
                        )
                        val interaction = remember { MutableInteractionSource() }
                        StudioSwitchControl(
                            checked = switchChecked,
                            onCheckedChange = { switchChecked = it },
                            thumbContent = { Text("T") },
                            interactionSource = interaction,
                        )
                        StudioGuardedDrawer(
                            onDismiss = { dismissCount++ },
                            dismissEnabled = dismissEnabled,
                        ) { dismiss ->
                            Text("ProtectedPanel")
                            TextButton(onClick = dismiss) { Text("ClosePanel") }
                        }
                    }
                }
            }
        }

        // 受保护抽屉在 dismissEnabled=false 时拦截关闭回调
        rule.onNodeWithText("ProtectedPanel").assertIsDisplayed()
        rule.onNodeWithText("ClosePanel").performClick()
        rule.waitForIdle()
        assertEquals(0, dismissCount)

        // 恢复可关闭后，点击关闭按钮正常放行
        rule.runOnIdle { dismissEnabled = true }
        rule.onNodeWithText("ClosePanel").performClick()
        rule.waitForIdle()
        assertEquals(1, dismissCount)

        // 自定义 thumb 内容优先保留且 RTL 工具行可点击
        rule.onNodeWithText("T").assertIsDisplayed()
        rule.onNodeWithText("工坊工具行").performClick()
        assertEquals(1, rowClicks)
    }

    @Test
    fun narrowActionsKeepIdentity() {
        val clicked = mutableListOf<String>()
        var buildClicks = 0
        var aabClicks = 0
        var saveClicks = 0

        rule.setContent {
            WebToAppDesign.Theme {
                Box(Modifier.width(300.dp)) {
                    androidx.compose.foundation.layout.Column {
                        StudioResponsiveQuickActions(
                            items = listOf(
                                StudioQuickActionItem(Icons.Outlined.PlayArrow, "Preview App", { clicked += "preview" }),
                                StudioQuickActionItem(Icons.Outlined.Build, "Build Android APK", { clicked += "build" }),
                                StudioQuickActionItem(Icons.Outlined.Edit, "Edit Project", { clicked += "edit" }),
                                StudioQuickActionItem(Icons.Outlined.AutoAwesome, "AI Assistant", { clicked += "ai" }),
                            ),
                        )
                        StudioBuildBottomBar(
                            isBuilding = false,
                            isCancelling = false,
                            hasBuiltApk = false,
                            isFailed = false,
                            targetInstalled = true,
                            onCancelBuild = {},
                            onExportAab = { aabClicks++ },
                            onOpenInstalled = {},
                            onPrimaryAction = { buildClicks++ },
                        )
                        StudioCreateAppBottomBar(
                            canPreview = true,
                            isPreviewSaving = false,
                            isSaving = false,
                            onPreview = {},
                            onSave = { saveClicks++ },
                        )
                    }
                }
            }
        }

        rule.onNodeWithText("Build Android APK").assertIsDisplayed().performClick()
        rule.onNodeWithText("AI Assistant").assertIsDisplayed().performClick()
        assertEquals(listOf("build", "ai"), clicked)

        val startBuildLabel = StudioStartupLanguage.studioString(app, WtaR.string.wta_studio_build_start_apk)
        val aabLabel = StudioStartupLanguage.studioString(app, WtaR.string.wta_studio_build_aab)
        rule.onNodeWithText(startBuildLabel).assertIsDisplayed().performClick()
        rule.onNodeWithText(aabLabel).assertIsDisplayed().performClick()
        assertEquals(1, buildClicks)
        assertEquals(1, aabClicks)
        assertTrue(saveClicks == 0)
    }
}
