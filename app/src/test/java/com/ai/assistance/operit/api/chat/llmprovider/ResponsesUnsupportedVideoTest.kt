package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test

class ResponsesUnsupportedVideoTest {
    @Test fun unsupportedVideoCannotDisappearDuringConversion() {
        listOf("video_url", "input_video").forEach { type ->
            val request = JSONObject().put("model", "model").put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", JSONArray().put(
                    JSONObject().put("type", type).put("video_url", "https://example.test/video.mp4")
                ))
            ))
            assertThrows(IllegalStateException::class.java) { OpenAIResponsesPayloadAdapter.toResponsesRequest(request) }
        }
    }
}
