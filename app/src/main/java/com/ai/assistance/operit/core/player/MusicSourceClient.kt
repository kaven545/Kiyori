package com.ai.assistance.operit.core.player

import android.content.*
import android.os.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

internal class MusicSourceClient(private val context: Context) {
    private val mutex = Mutex()
    suspend fun execute(script: String, action: JSONObject? = null): JSONObject = mutex.withLock {
        withContext(Dispatchers.IO) {
            musicSourceCallWithin {
                val connected = CompletableDeferred<Messenger>()
                val responses = Channel<JSONObject>(8)
                val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
                    if (message.what == 10) {
                        val state = runCatching { JSONObject(message.data.getString("state") ?: "{}") }.getOrNull()
                        if (state == null || responses.trySend(state).isFailure) responses.close(IllegalStateException("音源响应异常"))
                    } else responses.close(IllegalStateException("音源脚本执行失败或不兼容"))
                    true
                })
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) { connected.complete(Messenger(binder)) }
                    override fun onServiceDisconnected(name: ComponentName) {
                        val failure = IllegalStateException("音源进程已退出（执行超时或崩溃）")
                        connected.completeExceptionally(failure); responses.close(failure)
                    }
                    override fun onNullBinding(name: ComponentName) { connected.completeExceptionally(IllegalStateException("音源进程不可用")) }
                    override fun onBindingDied(name: ComponentName) {
                        val failure = IllegalStateException("音源绑定失效，请重试")
                        connected.completeExceptionally(failure); responses.close(failure)
                    }
                }
                var bound = false
                try {
                    bound = context.bindService(Intent(context, MusicSourceService::class.java), connection, Context.BIND_AUTO_CREATE)
                    check(bound) { "无法启动音源进程" }
                    val remote = connected.await()
                    suspend fun send(kind: Int, data: Bundle = Bundle()): JSONObject {
                        remote.send(Message.obtain(null, kind).apply { this.data = data; replyTo = receiver })
                        return responses.receive()
                    }
                    var state = send(1, Bundle().apply { putString("script", script) })
                    var invoked = false
                    while (true) {
                        ensureActive()
                        check(state.optString("failure", "").let { it.isBlank() || it == "null" }) { "音源解析失败，请核对音源权限或所选音质" }
                        val initialized = state.optJSONObject("initialized")
                        if (initialized != null) {
                            check(initialized.optBoolean("status")) { "音源初始化失败" }
                            if (action == null) return@musicSourceCallWithin initialized
                            if (!invoked) { invoked = true; state = send(3, Bundle().apply { putString("action", action.toString()) }); continue }
                        }
                        state.optJSONObject("result")?.let { return@musicSourceCallWithin it }
                        val requests = state.optJSONArray("requests")
                        if (requests != null && requests.length() > 0) {
                            // 一个 JS 回合可能产生多个请求；合并每次回复新产生的请求，不能丢回调。
                            val queue = ArrayDeque<JSONObject>()
                            for (i in 0 until requests.length()) queue.addLast(requests.getJSONObject(i))
                            var count = 0
                            while (queue.isNotEmpty()) {
                                check(++count <= 64) { "音源网络请求超限" }
                                val request = queue.removeFirst()
                                val result = try { network(request) } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { null }
                                state = send(2, Bundle().apply { putInt("id", request.getInt("id")); putString("response", result?.toString())
                                    if (result == null) putString("error", "音源网络请求失败") })
                                state.optJSONArray("requests")?.let { pending -> for (i in 0 until pending.length()) queue.addLast(pending.getJSONObject(i)) }
                            }
                        } else { delay(30); state = send(4) }
                    }
                    @Suppress("UNREACHABLE_CODE") error("音源未在限制内完成")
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
