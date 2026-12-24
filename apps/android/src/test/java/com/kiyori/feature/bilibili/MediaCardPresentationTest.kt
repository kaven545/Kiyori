package com.kiyori.feature.bilibili

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.bilibili.bangumi.BangumiCoverCard
import com.kiyori.platform.bilibili.BangumiCard
import com.kiyori.platform.bilibili.BiliItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaCardPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun whiteCardsOnGrayCanvasKeepSeparateActionsAndLargeText() {
        var openedVideo = 0
        var openedSeries = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                MaterialTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                    Row(Modifier.width(320.dp).background(kiyoriSurfaceColors().groupedPage).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            BiliVideoCard(BiliItem("fixture", "视频标题与卡片层级", "", "作者 · 投稿"), { openedVideo++ })
                        }
                        BangumiCoverCard(BangumiCard(1, "番剧标题与卡片层级", "", "更新至第十二集"),
                            Modifier.weight(1f), { openedSeries++ })
                    }
                }
            }
        }
        compose.onNodeWithText("视频标题与卡片层级").performClick()
        compose.onNodeWithText("番剧标题与卡片层级").performClick()
        compose.runOnIdle { assertEquals(1, openedVideo); assertEquals(1, openedSeries) }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val output = java.io.File("build/outputs/media-layout-qa/white-cards-gray-canvas-large-text.png")
        output.parentFile!!.mkdirs()
        output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        val gray = resolveKiyoriColorScheme(false).surfaceContainer
        val white = resolveKiyoriColorScheme(false).surface
        assertNotEquals(gray, white)
        val canvasPixel = bitmap.getPixel(2, 2)
        val cardPixel = bitmap.getPixel(20, 215)
        assertNotEquals(canvasPixel, cardPixel)
        assertTrue(Color(cardPixel).luminance() > Color(canvasPixel).luminance())
    }
}
