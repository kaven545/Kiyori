package com.kiyori.capability.engines

/** Expiring in-memory turn input, never serialized into the engine binding or diagnostic logs. */
class InlineEngineImage(val dataUrl: String) {
    init {
        require(dataUrl.startsWith("data:image/jpeg;base64,"))
        require(dataUrl.length <= 3 * 1024 * 1024)
    }
    override fun toString(): String = "[image]"
}
