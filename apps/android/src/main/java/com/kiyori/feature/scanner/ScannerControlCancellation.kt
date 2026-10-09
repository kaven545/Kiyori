package com.kiyori.feature.scanner

import androidx.camera.core.CameraControl
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException

/** CameraX 会用 ExecutionException 包装被后续缩放或解绑取消的命令；取消不是相机故障。 */
internal fun scannerControlWasCancelled(failure: Throwable): Boolean {
    val cause = if (failure is ExecutionException) failure.cause ?: failure else failure
    return cause is CancellationException || cause is CameraControl.OperationCanceledException
}
