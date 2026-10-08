package com.kiyori.runtime.player

import android.content.*
import android.os.*
import com.ai.assistance.operit.core.player.MusicSourceService
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal class MusicSourceClient(private val context: Context) {
    private val mutex = Mutex()
    suspend fun execute(script: String, action: JSONObject? = null): JSONObject = mutex.withLock {
        withContext(Dispatchers.IO) {
            musicSourceCallWithin(failure = if (action == null) MusicSourceFailure.INITIALIZATION else MusicSourceFailure.TIMEOUT) {
                val connected = CompletableDeferred<Messenger>()
                val responses = Channel<JSONObject>(8)
                val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
                    if (message.what == 10) {
                        val state = runCatching { JSONObject(message.data.getString("state") ?: "{}") }.getOrNull()
                        if (state == null || responses.trySend(state).isFailure) responses.close(MusicSourceException(MusicSourceFailure.RESPONSE))
                    } else responses.close(MusicSourceException(
                        MusicSourceFailure.entries.firstOrNull { it.name == message.data.getString("failure") }
                            ?: MusicSourceFailure.SCRIPT
                    ))
                    true
                })
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) { connected.complete(Messenger(binder)) }
                    override fun onServiceDisconnected(name: ComponentName) {
                        val failure = MusicSourceException(MusicSourceFailure.CONNECTION)
                        connected.completeExceptionally(failure); responses.close(failure)
                    }
                    override fun onNullBinding(name: ComponentName) { connected.completeExceptionally(MusicSourceException(MusicSourceFailure.CONNECTION)) }
                    override fun onBindingDied(name: ComponentName) {
                        val failure = MusicSourceException(MusicSourceFailure.CONNECTION)
                        connected.completeExceptionally(failure); responses.close(failure)
                    }
                }
                var bound = false
                try {
                    try { bound = context.bindService(Intent(context, MusicSourceService::class.java), connection, Context.BIND_AUTO_CREATE) }
                    catch (_: Exception) { throw MusicSourceException(MusicSourceFailure.CONNECTION) }
                    if (!bound) throw MusicSourceException(MusicSourceFailure.CONNECTION)
                    val remote = musicSourceCallWithin(10_000, MusicSourceFailure.CONNECTION) { connected.await() }
                    suspend fun send(kind: Int, data: Bundle = Bundle()): JSONObject {
                        try { remote.send(Message.obtain(null, kind).apply { this.data = data; replyTo = receiver }) }
                        catch (_: RemoteException) { throw MusicSourceException(MusicSourceFailure.CONNECTION) }
                        return musicSourceCallWithin(5_000, MusicSourceFailure.RESPONSE) { responses.receive() }
                    }
                    driveMusicSource(
                        initial = send(1, Bundle().apply { putString("script", script) }), action = action,
                        invoke = { send(3, Bundle().apply { putString("action", it.toString()) }) },
                        poll = { send(4) }, network = ::network,
                        reply = { id, result -> send(2, Bundle().apply {
                            putInt("id", id); putString("response", result?.toString())
                            if (result == null) putString("error", "音源网络请求失败")
                        }) },
                    )
                } finally { responses.close(); if (bound) context.unbindService(connection) }
            }
        }
    }
    private suspend fun network(data: JSONObject): JSONObject {
        val url = data.getString("url").toHttpUrl()
        require(url.scheme == "https" && url.username.isEmpty() && url.password.isEmpty()) { "音源只允许公开 HTTPS 请求" }
        val options = data.optJSONObject("options") ?: JSONObject()
        val method = options.optString("method", "GET").uppercase()
        require(method in setOf("GET", "POST"))
        val builder = Request.Builder().url(url)
        options.optJSONObject("headers")?.let { headers -> headers.keys().forEach { key ->
            require(key.lowercase() !in setOf("host", "connection", "content-length", "proxy-authorization"))
            builder.header(key, headers.getString(key))
        } }
        if (method == "POST") {
            val form = options.optJSONObject("form")
            builder.post(if (form != null) FormBody.Builder().apply { form.keys().forEach { add(it, form.getString(it)) } }.build()
                else options.opt("body")?.toString().orEmpty().toRequestBody("application/json".toMediaType()))
        }
        val response = MusicHttp.sourceResponse(builder.build(), 256 * 1024)
        val body = response.body.toString(Charsets.UTF_8)
        val parsed = runCatching { org.json.JSONTokener(body).nextValue() }.getOrNull()
        return JSONObject().put("statusCode", response.code).put("headers", JSONObject().apply {
            response.headers.names().forEach { name -> put(name.lowercase(), response.headers[name]) }
        }).put("body", parsed ?: body)
    }
}
