package com.kiyori.runtime.api.chat.llmprovider

/**
 * Keeps the DeepSeek Search ToolPkg's serialized JSON inert inside the chat XML tool-result
 * envelope while preserving decoded values and link fidelity.
 */
internal object DeepSeekWebSearchToolResultMarkupCodec {
    fun encodeSerializedJson(serializedJson: String): String =
        serializedJson
            .replace("&", "\\u0026")
            .replace("<", "\\u003c")
            .replace(">", "\\u003e")
}
