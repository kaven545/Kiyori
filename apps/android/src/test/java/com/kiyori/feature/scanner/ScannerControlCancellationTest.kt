package com.kiyori.feature.scanner

import androidx.camera.core.CameraControl
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import org.junit.Assert.*
import org.junit.Test

class ScannerControlCancellationTest {
    @Test fun `CameraX superseded commands and cancelled futures are not failures`() {
        assertTrue(scannerControlWasCancelled(ExecutionException(CameraControl.OperationCanceledException("superseded"))))
        assertTrue(scannerControlWasCancelled(CameraControl.OperationCanceledException("unbound")))
        assertTrue(scannerControlWasCancelled(CancellationException()))
        assertTrue(scannerControlWasCancelled(ExecutionException(CancellationException())))
    }
    @Test fun `invalid zoom and hardware failures stay observable`() {
        assertFalse(scannerControlWasCancelled(ExecutionException(IllegalArgumentException("zoom"))))
        assertFalse(scannerControlWasCancelled(IllegalStateException("camera")))
    }
}
