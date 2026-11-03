package com.kiyori.platform.storage

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class BoundedInputTest {
    @Test fun oversizedInputLeavesBytesAfterTheBudgetUnread() {
        val input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3), input.readAtMostBytes(3))
        assertEquals(4, input.read())
    }

    @Test fun shortAndEmptyInputsPreserveTheirExactLength() {
        assertArrayEquals(byteArrayOf(1, 2), ByteArrayInputStream(byteArrayOf(1, 2)).readAtMostBytes(3))
        val input = ByteArrayInputStream(byteArrayOf(7))
        assertArrayEquals(byteArrayOf(), input.readAtMostBytes(0))
        assertEquals(7, input.read())
        assertThrows(IllegalArgumentException::class.java) { input.readAtMostBytes(-1) }
    }

    @Test fun providerReturningZeroFromBulkReadDoesNotSpinOrExceedTheBudget() {
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertArrayEquals(byteArrayOf(1, 2), input.readAtMostBytes(2))
        assertEquals(3, input.read())
    }
}
