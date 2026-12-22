package com.kiyori.platform.engines

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Separate opt-in billing. No plan credentials, provider redirects, custom endpoints or automatic retries. */
class CodexImageGeneration(context: Context) {
    private val root = File(context.noBackupFilesDir, "codex_images")
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()
    private val client by lazy {
        OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
            .readTimeout(180, TimeUnit.SECONDS).callTimeout(200, TimeUnit.SECONDS).build()
    }

    internal class Credentials(val apiProviderType: String, val apiEndpoint: String, val apiKey: String, val useMultipleApiKeys: Boolean)

    internal fun accepts(config: Credentials) = !config.useMultipleApiKeys && config.apiKey.isNotBlank() &&
        official(config.apiProviderType, config.apiEndpoint)

    private fun folder(chatId: String) = File(root, UUID.nameUUIDFromBytes(chatId.toByteArray()).toString())
    fun gallery(chatId: String): List<File> = folder(chatId).listFiles().orEmpty()
        .filter { it.extension == "png" }.sortedByDescending(File::lastModified)

    internal fun generate(chatId: String, config: Credentials, prompt: String) {
        require(accepts(config) && prompt.length in 1..4000)
        val body = JSONObject().put("model", MODEL).put("prompt", prompt).put("n", 1).put("output_format", "png")
        val req = Request.Builder().url("https://api.openai.com/v1/images/generations")
            .header("Authorization", "Bearer " + config.apiKey.trim())
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        // Prevent even protocol-level follow-ups (including Retry-After: 0) for a paid request.
        val sent = java.util.concurrent.atomic.AtomicBoolean()
        val once = client.newBuilder().addNetworkInterceptor { chain ->
            if (!sent.compareAndSet(false, true)) throw java.io.IOException("IMAGE_ALREADY_SENT")
            chain.proceed(chain.request())
        }.build()
        val bytes = once.newCall(req).execute().use { res ->
            check(res.isSuccessful)
            val stream = requireNotNull(res.body).source()
            check(!stream.request(24L * 1024 * 1024))
            val encoded = JSONObject(stream.readUtf8()).getJSONArray("data").getJSONObject(0).getString("b64_json")
            Base64.decode(encoded, Base64.DEFAULT)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        check(bounds.outMimeType == "image/png" && bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096)
        val dir = folder(chatId).apply { mkdirs() }
        val temp = File.createTempFile("generated", ".tmp", dir)
        try {
            temp.writeBytes(bytes)
            check(temp.renameTo(File(dir, UUID.randomUUID().toString() + ".png")))
            changes.update { it + 1 }
        } finally { temp.delete() }
    }

    companion object {
        const val MODEL = "gpt-image-2.5-sunburst"
        fun official(type: String, endpoint: String) = type in setOf("OPENAI", "OPENAI_RESPONSES") &&
            endpoint.trimEnd('/') in setOf("https://api.openai.com/v1", "https://api.openai.com/v1/chat/completions",
                "https://api.openai.com/v1/responses", "https://api.openai.com/v1/images/generations")
    }
}
