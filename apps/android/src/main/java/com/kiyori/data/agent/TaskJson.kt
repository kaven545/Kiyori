package com.kiyori.data.agent

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import kotlinx.serialization.json.Json

/** 在反序列化覆盖重名键之前检查解码后的键、结构和深度。正文不进入错误消息。 */
internal fun requireUniqueJson(raw: String, maxDepth: Int, integersOnly: Boolean = false) {
    try {
        JsonReader(raw.reader()).use { input ->
            input.strictness = Strictness.STRICT
            fun value(depth: Int) {
                when (input.peek()) {
                    JsonToken.BEGIN_OBJECT -> {
                        require(depth < maxDepth)
                        input.beginObject()
                        val names = hashSetOf<String>()
                        while (input.hasNext()) {
                            require(names.add(input.nextName()))
                            value(depth + 1)
                        }
                        input.endObject()
                    }
                    JsonToken.BEGIN_ARRAY -> {
                        require(depth < maxDepth)
                        input.beginArray()
                        while (input.hasNext()) value(depth + 1)
                        input.endArray()
                    }
                    JsonToken.NUMBER -> {
                        val text = input.nextString()
                        if (integersOnly) require(text.toIntOrNull()?.toString() == text)
                    }
                    JsonToken.STRING -> {
                        val text = input.nextString()
                        require(text.toByteArray().toString(Charsets.UTF_8) == text)
                    }
                    JsonToken.BOOLEAN, JsonToken.NULL -> input.skipValue()
                    else -> throw IllegalArgumentException()
                }
            }
            require(input.peek() == JsonToken.BEGIN_OBJECT)
            value(0)
            require(input.peek() == JsonToken.END_DOCUMENT)
        }
    } catch (_: IOException) {
        throw IllegalArgumentException()
    }
}

internal fun migratedTaskGoal(raw: String): String? = try {
    requireUniqueJson(raw, maxDepth = 16)
    Json.decodeFromString<TaskCheckpoint>(raw).goal.takeIf { it.isNotBlank() && it.length <= 1200 }
} catch (_: IllegalArgumentException) {
    null
}
