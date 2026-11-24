package com.kiyori.runtime.tools.builtin

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class UiHierarchyXmlSelectorTest {

    private val bilibiliLikeHierarchy = """
        <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
        <hierarchy rotation="0">
          <node index="0" text="" resource-id="" class="android.widget.FrameLayout" bounds="[0,0][1440,3104]">
            <node index="0" text="" resource-id="" class="android.view.ViewGroup" bounds="[0,0][1440,3104]">
              <node index="0" text="" resource-id="" class="android.view.View" bounds="[0,0][0,0]" />
              <node index="1" text="    在公司修了个地铁…" resource-id="tv.danmaku.bili:id/title" class="android.widget.TextView" content-desc="" clickable="true" bounds="[0,0][0,0]" />
              <node index="2" text="    在公司修了个地铁…" resource-id="tv.danmaku.bili:id/title" class="android.widget.TextView" content-desc="" clickable="true" bounds="[48,960][1392,1080]" />
              <node index="3" text="点赞" resource-id="tv.danmaku.bili:id/like_button" class="android.widget.ImageView" content-desc="点赞 21.3万" clickable="true" bounds="[120,1200][240,1320]" />
            </node>
          </node>
        </hierarchy>
    """.trimIndent()

    @Test
    fun `text selector trims leading whitespace and filters out zero-area offscreen duplicates`() {
        val matches = UiHierarchyXmlSelector.findMatchingNodes(
            xml = bilibiliLikeHierarchy,
            query = UiHierarchyXmlSelector.ElementQuery(text = "在公司修了个地铁…"),
        )
        // 可见正面积节点保留，[0,0][0,0] 离屏幽灵副本被剔除
        assertEquals(1, matches.size)
        assertEquals("[48,960][1392,1080]", matches.first().bounds)
        assertEquals(720, matches.first().parsedBounds?.centerX)
        assertEquals(1020, matches.first().parsedBounds?.centerY)
    }

    @Test
    fun `supports partial text, contentDesc, short resourceId, and short className`() {
        val partialText = UiHierarchyXmlSelector.findMatchingNodes(
            xml = bilibiliLikeHierarchy,
            query = UiHierarchyXmlSelector.ElementQuery(text = "地铁", partialMatch = true),
        )
        assertTrue(partialText.isNotEmpty())
        assertEquals("[48,960][1392,1080]", partialText.first().bounds)

        val byDesc = UiHierarchyXmlSelector.findMatchingNodes(
            xml = bilibiliLikeHierarchy,
            query = UiHierarchyXmlSelector.ElementQuery(contentDesc = "21.3万", partialMatch = true),
        )
        assertEquals(1, byDesc.size)
        assertEquals("[120,1200][240,1320]", byDesc.first().bounds)

        val byShortId = UiHierarchyXmlSelector.findMatchingNodes(
            xml = bilibiliLikeHierarchy,
            query = UiHierarchyXmlSelector.ElementQuery(resourceId = "like_button"),
        )
        assertEquals(1, byShortId.size)

        val byShortClass = UiHierarchyXmlSelector.findMatchingNodes(
            xml = bilibiliLikeHierarchy,
            query = UiHierarchyXmlSelector.ElementQuery(className = "ImageView"),
        )
        assertEquals(1, byShortClass.size)
    }

    @Test
    fun `simplifyLayout prunes zero-area ghost leaves and honors detail levels`() {
        val minimal = UiHierarchyXmlSelector.simplifyLayout(bilibiliLikeHierarchy, detail = "minimal")
        val summary = UiHierarchyXmlSelector.simplifyLayout(bilibiliLikeHierarchy, detail = "summary")
        val full = UiHierarchyXmlSelector.simplifyLayout(bilibiliLikeHierarchy, detail = "full")

        assertNotNull(minimal)
        assertNotNull(summary)
        assertNotNull(full)

        fun collectBounds(node: com.ai.assistance.operit.core.tools.SimplifiedUINode): List<String> =
            listOfNotNull(node.bounds) + node.children.flatMap(::collectBounds)

        // minimal / summary 必须剔除无意义的 [0,0][0,0] 占位节点
        assertTrue(collectBounds(requireNotNull(minimal)).none { it == "[0,0][0,0]" })
        assertTrue(collectBounds(requireNotNull(summary)).none { it == "[0,0][0,0]" })
        // full 保留完整调试信息
        assertTrue(collectBounds(requireNotNull(full)).any { it == "[0,0][0,0]" })
    }

    @Test
    fun `parseBounds rejects invalid or negative dimensions cleanly`() {
        val valid = UiHierarchyXmlSelector.parseBounds("[10,20][110,220]")
        assertNotNull(valid)
        assertEquals(60, valid!!.centerX)
        assertEquals(120, valid.centerY)
        assertTrue(valid.isPositiveArea)

        val zero = UiHierarchyXmlSelector.parseBounds("[0,0][0,0]")
        assertNotNull(zero)
        assertEquals(false, zero!!.isPositiveArea)

        assertNull(UiHierarchyXmlSelector.parseBounds("invalid-bounds"))
    }
}
