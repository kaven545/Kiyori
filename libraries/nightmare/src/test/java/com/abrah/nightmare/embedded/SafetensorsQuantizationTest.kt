package com.abrah.nightmare.embedded

import com.abrah.nightmare.SafetensorsGguf
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 实际 Q8_0 块必须保留 binary16 缩放位与有符号量化值，不能用数值转 Short 替代。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafetensorsQuantizationTest {
    @Test fun scaleIsWrittenAsLittleEndianHalfBits() {
        val input = FloatArray(32).apply { this[0] = 127f; this[1] = -127f; this[2] = 1f }
        val block = SafetensorsGguf.q8_0(input)
        assertEquals(34, block.size)
        assertArrayEquals(byteArrayOf(0, 0x3c, 127, -127, 1), block.copyOfRange(0, 5))
        assertArrayEquals(ByteArray(29), block.copyOfRange(5, 34))
    }

    @Test fun zeroBlockHasFiniteZeroScaleAndZeroValues() {
        assertArrayEquals(ByteArray(34), SafetensorsGguf.q8_0(FloatArray(32)))
    }
}
