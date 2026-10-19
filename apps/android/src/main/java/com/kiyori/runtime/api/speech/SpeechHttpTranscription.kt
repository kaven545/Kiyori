package com.kiyori.runtime.api.speech

import java.io.File
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.Response
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 在线文件识别复用同一请求/解析路径；取消、重定向、失败均不重放录音。 */
internal object SpeechHttpTranscription {
    suspend fun transcribe(
        client: OkHttpClient,
        file: File,
        endpoint: String,
        apiKey: String,
        model: String,
        language: String?,
        deepgram: Boolean,
    ): String {
        val lang = language?.trim()?.takeIf(String::isNotBlank)?.substringBefore('-')?.lowercase()
        val request = if (deepgram) {
            val url = endpoint.toHttpUrl().newBuilder().addQueryParameter("model", model)
                .addQueryParameter("smart_format", "true").addQueryParameter("punctuate", "true")
                .apply { if (lang != null) addQueryParameter("language", lang) }.build()
            Request.Builder().url(url).header("Authorization", "Token $apiKey")
                .post(file.asRequestBody("audio/wav".toMediaType())).build()
        } else {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", file.name, file.asRequestBody("audio/wav".toMediaType()))
                .addFormDataPart("model", model).addFormDataPart("response_format", "json")
                .apply { if (lang != null) addFormDataPart("language", lang) }.build()
            Request.Builder().url(endpoint).header("Authorization", "Bearer $apiKey").post(body).build()
        }
        val body = readText(client, request)
        val text = parseText(body, deepgram)
        check(text.isNotBlank()) { "识别完成，但没有返回文字" }
        return text
    }

    internal fun parseText(body: String, deepgram: Boolean): String {
        // 请求明确使用 JSON；HTML 错误页或代理提示不能作为正文交付。
        check(body.trimStart().startsWith("{")) { "在线语音服务未返回有效 JSON 识别结果" }
        val json = JSONObject(body)
        if (!deepgram) {
            check(json.has("text") && json.get("text") is String) { "识别响应缺少 text 字段" }
            return json.getString("text")
        }
        val alternative = json.getJSONObject("results").getJSONArray("channels")
            .getJSONObject(0).getJSONArray("alternatives").getJSONObject(0)
        val transcript = alternative.get("transcript")
        check(transcript is String) { "识别响应缺少 transcript 字段" }
        return transcript
    }

    internal suspend fun readText(client: OkHttpClient, request: Request, maxBytes: Long = SpeechPcmAudio.MAX_RESPONSE_BYTES): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("在线语音请求失败，请检查网络与服务配置"))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val text = response.use {
                        check(it.isSuccessful) { "在线语音服务返回 HTTP ${it.code}" }
                        val source = checkNotNull(it.body).source()
                        // 限制实际读取量，不能只相信 Content-Length。
                        check(!source.request(maxBytes + 1)) { "在线语音响应超过大小上限" }
                        source.readUtf8()
                    }
                    if (continuation.isActive) continuation.resume(text)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        })
    }
}
