package com.kiyori.codexruntime

import android.os.ParcelFileDescriptor
import com.kiyori.engine.ipc.RuntimeChannel
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages the dedicated host<->companion tool channel descriptors so workspace tool requests
 * from trusted MCP helpers remain strictly separated from the model protocol stream and never
 * inherit auth tokens.
 */
internal class ToolChannelServer(
    private val hostToToolReadFd: ParcelFileDescriptor,
    private val toolToHostWriteFd: ParcelFileDescriptor,
) {
    private val closed = AtomicBoolean(false)

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        RuntimeChannel.closeQuietly(hostToToolReadFd)
        RuntimeChannel.closeQuietly(toolToHostWriteFd)
    }
}
