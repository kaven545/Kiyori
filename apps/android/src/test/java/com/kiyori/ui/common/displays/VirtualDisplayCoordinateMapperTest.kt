package com.kiyori.ui.common.displays

import com.kiyori.runtime.tools.agent.session.FrameCoordinateSpace
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VirtualDisplayCoordinateMapperTest {

    @Test
    fun `FrameCoordinateSpace maps normalized 0-1000 accurately across full and cropped displays`() {
        val full = FrameCoordinateSpace(displayWidth = 1080, displayHeight = 2400)
        assertEquals(0 to 0, full.mapNormalizedToDisplay(0, 0))
        assertEquals(540 to 1200, full.mapNormalizedToDisplay(500, 500))
        assertEquals(1079 to 2399, full.mapNormalizedToDisplay(1000, 1000))
        assertNull(full.mapNormalizedToDisplay(-1, 500))
        assertNull(full.mapNormalizedToDisplay(1001, 500))

        // 带裁剪区映射：(0,0) -> (cropLeft, cropTop)，(1000,1000) -> (cropRight-1, cropBottom-1)
        val cropped = FrameCoordinateSpace(
            displayWidth = 1080,
            displayHeight = 2400,
            cropLeft = 100,
            cropTop = 200,
            cropRight = 900,
            cropBottom = 2200,
        )
        assertEquals(100 to 200, cropped.mapNormalizedToDisplay(0, 0))
        assertEquals(899 to 2199, cropped.mapNormalizedToDisplay(1000, 1000))
    }

    @Test
    fun `preview point mapping rejects letterbox and chrome touches without edge clamping`() {
        // 视图 400x400，显示内容 720x1440 (1:2) -> 等比缩放后 contentRect = left=100, top=0, width=200, height=400
        val rect = VirtualDisplayContentRect.computeAspectFit(
            viewWidth = 400f,
            viewHeight = 400f,
            displayWidth = 720,
            displayHeight = 1440,
        )
        assertEquals(100f, rect.left, 0.01f)
        assertEquals(0f, rect.top, 0.01f)
        assertEquals(200f, rect.width, 0.01f)
        assertEquals(400f, rect.height, 0.01f)

        // 左侧黑边触点直接拒绝返回 null
        assertNull(
            PhoneActionPolicy.mapPreviewPointToDisplay(
                previewX = 40f,
                previewY = 200f,
                contentLeft = rect.left,
                contentTop = rect.top,
                contentWidth = rect.width,
                contentHeight = rect.height,
                displayWidth = 720,
                displayHeight = 1440,
            ),
        )

        // 右侧黑边触点直接拒绝返回 null
        assertNull(
            PhoneActionPolicy.mapPreviewPointToDisplay(
                previewX = 320f,
                previewY = 200f,
                contentLeft = rect.left,
                contentTop = rect.top,
                contentWidth = rect.width,
                contentHeight = rect.height,
                displayWidth = 720,
                displayHeight = 1440,
            ),
        )

        // 内容区正中心 -> (359.5, 719.5)
        val center = PhoneActionPolicy.mapPreviewPointToDisplay(
            previewX = 200f,
            previewY = 200f,
            contentLeft = rect.left,
            contentTop = rect.top,
            contentWidth = rect.width,
            contentHeight = rect.height,
            displayWidth = 720,
            displayHeight = 1440,
        )
        assertNotNull(center)
        assertEquals(359.5f, center!!.first, 0.5f)
        assertEquals(719.5f, center.second, 0.5f)
    }
}
