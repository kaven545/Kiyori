package com.kiyori.runtime.tools.agent

import com.ai.assistance.showerclient.ShowerVideoRenderer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualDisplayPolicyAndDecoderTest {

    @Test
    fun `computeVirtualDisplaySpec scales high-DPI flagships proportionally with 16px alignment`() {
        // 荣耀等 1.5K/2K 屏 1440x3104@560dpi -> 缩放到 720 宽以兼容硬编码器且保持清晰比例
        val flagship = computeVirtualDisplaySpec(1440, 3104, 560)
        assertEquals(720, flagship.width)
        assertEquals(1552, flagship.height)
        assertEquals(280, flagship.dpi)
        assertEquals(0, flagship.width % 16)
        assertEquals(0, flagship.height % 16)

        // 常见 1080x2400@440dpi
        val fhd = computeVirtualDisplaySpec(1080, 2400, 440)
        assertEquals(720, fhd.width)
        assertEquals(1600, fhd.height)
        assertEquals(0, fhd.width % 16)
        assertEquals(0, fhd.height % 16)
        assertTrue(fhd.dpi in 240..320)

        // 本身 720p 不做不必要缩放
        val hd = computeVirtualDisplaySpec(720, 1600, 320)
        assertEquals(720, hd.width)
        assertEquals(1600, hd.height)
        assertEquals(320, hd.dpi)
    }

    @Test
    fun `splitAnnexBNalUnits separates combined SPS and PPS buffers from mobile hardware encoders`() {
        val sps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F, 0x95.toByte())
        val pps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte())
        val combined4Byte = sps + pps

        val split4 = ShowerVideoRenderer.splitAnnexBNalUnits(combined4Byte)
        assertEquals(2, split4.size)
        assertArrayEquals(sps, split4[0])
        assertArrayEquals(pps, split4[1])

        // 同时验证 3 字节起始码 00 00 01 合包场景（真实 H.264 NAL 以非零 RBSP 停止位结尾）
        val sps3 = byteArrayOf(0x00, 0x00, 0x01, 0x67, 0x42, 0x1F)
        val pps3 = byteArrayOf(0x00, 0x00, 0x01, 0x68, 0xCE.toByte())
        val split3 = ShowerVideoRenderer.splitAnnexBNalUnits(sps3 + pps3)
        assertEquals(2, split3.size)
        assertArrayEquals(sps3, split3[0])
        assertArrayEquals(pps3, split3[1])
    }
}
