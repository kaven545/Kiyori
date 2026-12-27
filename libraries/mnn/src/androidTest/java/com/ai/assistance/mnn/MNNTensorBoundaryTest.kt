package com.ai.assistance.mnn

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MNNTensorBoundaryTest {
    @Test
    fun rejectedFloatWritesLeaveTheEntirePreviousMappingIntact() {
        withVariable(MNNModule.DataType.FLOAT32) { handle ->
            val original = floatArrayOf(3f, -2f, 4f, 0f)
            assertTrue(MNNModuleNative.nativeSetVarFloatData(handle, original))
            assertArrayEquals(intArrayOf(1, 4), MNNModuleNative.nativeGetVarShape(handle))
            for (size in listOf(0, 3, 5)) {
                assertFalse(MNNModuleNative.nativeSetVarFloatData(handle, FloatArray(size) { 7f }))
                assertArrayEquals(original, MNNModuleNative.nativeGetVarFloatData(handle), 0f)
            }
            assertFalse(MNNModuleNative.nativeSetVarIntData(handle, IntArray(4)))
            assertArrayEquals(original, MNNModuleNative.nativeGetVarFloatData(handle), 0f)
        }
    }

    @Test
    fun intMappingRequiresTheRightTypeAndExactLength() {
        withVariable(MNNModule.DataType.INT32) { handle ->
            assertTrue(MNNModuleNative.nativeSetVarIntData(handle, intArrayOf(0, 1, -1, 3)))
            assertFalse(MNNModuleNative.nativeSetVarIntData(handle, IntArray(3)))
            assertFalse(MNNModuleNative.nativeSetVarIntData(handle, IntArray(5)))
            assertFalse(MNNModuleNative.nativeSetVarFloatData(handle, FloatArray(4)))
            assertNull(MNNModuleNative.nativeGetVarFloatData(handle))
        }
    }

    @Test
    fun invalidShapesAndFormatsAreRejectedBeforeAllocation() {
        val nchw = MNNModule.DataFormat.NCHW
        val float32 = MNNModule.DataType.FLOAT32
        for (shape in listOf(intArrayOf(-1), intArrayOf(0), intArrayOf(Int.MAX_VALUE, 2), IntArray(9) { 1 })) {
            assertEquals(0L, MNNModuleNative.nativeCreateInputVar(shape, nchw, float32))
        }
        assertEquals(0L, MNNModuleNative.nativeCreateInputVar(intArrayOf(1), -1, float32))
        assertEquals(0L, MNNModuleNative.nativeCreateInputVar(intArrayOf(1), nchw, -1))
    }

    @Test
    fun missingHandlesFailWithoutPublishingReadData() {
        assertFalse(MNNModuleNative.nativeSetVarFloatData(0L, FloatArray(1)))
        assertFalse(MNNModuleNative.nativeSetVarIntData(0L, IntArray(1)))
        assertNull(MNNModuleNative.nativeGetVarFloatData(0L))
        assertEquals(0, MNNNetNative.nativeTensorGetData(0L, null))
        val dest = intArrayOf(11)
        assertEquals(0, MNNNetNative.nativeTensorGetIntData(0L, dest))
        assertArrayEquals(intArrayOf(11), dest)
    }

    @Test(expected = IllegalArgumentException::class)
    fun voidTensorSetterReportsMissingTarget() {
        MNNNetNative.nativeSetInputFloatData(0L, 0L, floatArrayOf(1f))
    }

    private fun withVariable(type: Int, block: (Long) -> Unit) {
        val handle = MNNModuleNative.nativeCreateInputVar(intArrayOf(1, 4), MNNModule.DataFormat.NCHW, type)
        assertTrue(handle != 0L)
        try {
            block(handle)
        } finally {
            MNNModuleNative.nativeReleaseVar(handle)
        }
    }
}
