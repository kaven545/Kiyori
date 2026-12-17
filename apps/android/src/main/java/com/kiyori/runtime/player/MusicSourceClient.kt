package com.kiyori.runtime.player

import android.content.*
import android.os.*
import android.util.Base64
import com.ai.assistance.operit.core.player.MusicSourceService
import java.security.MessageDigest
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

/**
 * 音源隔离进程客户端：同一脚本在活动期间复用已初始化的 QuickJS 会话，
 * 使需要初始化握手的脚本（如 ikun /lx/init）保持会话态并显著降低切歌延迟；
 * 脚本变更、校验导入或连接中断时自动重建隔离会话。
 */
internal class MusicSourceClient(private val context: Context) {
    private val mutex = Mutex()

    private class WarmSession(
        val fingerprint: String,
        val remote: Messenger,
        val receiver: Messenger,
        val responses: Channel<JSONObject>,
        val connection: ServiceConnection,
        @Volatile var alive: Boolean = true,
    )

    private var session: WarmSession? = null

    fun invalidate() {
        val old = session
        session = null
        old?.let(::releaseSession)
    }

    private fun releaseSession(target: WarmSession) {
        target.alive = false
        target.responses.close()
        runCatching { context.unbindService(target.connection) }
    }

    private fun fingerprintOf(script: String): String =
        MessageDigest.getInstance("SHA-256").digest(script.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private suspend fun bindFreshSession(fingerprint: String): WarmSession {
        val connected = CompletableDeferred<Messenger>()
        val responses = Channel<JSONObject>(16)
        var holder: WarmSession? = null
        val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what == 10) {
                val state = runCatching { JSONObject(message.data.getString("state") ?: "{}") }.getOrNull()
                if (state == null || responses.trySend(state).isFailure) {
                    holder?.alive = false
                    responses.close(MusicSourceException(MusicSourceFailure.RESPONSE))
                }
            } else {
                holder?.alive = false
                responses.close(
                    MusicSourceException(
                        MusicSourceFailure.entries.firstOrNull { it.name == message.data.getString("failure") }
                            ?: MusicSourceFailure.SCRIPT
                    )
                )
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                connected.complete(Messenger(binder))
            }
            override fun onServiceDisconnected(name: ComponentName) {
                holder?.alive = false
                val failure = MusicSourceException(MusicSourceFailure.CONNECTION)
                connected.completeExceptionally(failure)
                responses.close(failure)
            }
            override fun onNullBinding(name: ComponentName) {
                holder?.alive = false
                connected.completeExceptionally(MusicSourceException(MusicSourceFailure.CONNECTION))
            }
            override fun onBindingDied(name: ComponentName) {
                holder?.alive = false
                val failure = MusicSourceException(MusicSourceFailure.CONNECTION)
                connected.completeExceptionally(failure)
                responses.close(failure)
            }
        }
        val bound = try {
            context.bindService(Intent(context, MusicSourceService::class.java), connection, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) {
            throw MusicSourceException(MusicSourceFailure.CONNECTION)
        }
        if (!bound) throw MusicSourceException(MusicSourceFailure.CONNECTION)
        val remote = try {
            musicSourceCallWithin(10_000, MusicSourceFailure.CONNECTION) { connected.await() }
        } catch (t: Throwable) {
            responses.close()
            runCatching { context.unbindService(connection) }
            throw t
        }
        return WarmSession(fingerprint, remote, receiver, responses, connection).also { holder = it }
    }

    private suspend fun send(target: WarmSession, kind: Int, data: Bundle = Bundle()): JSONObject {
        try {
            target.remote.send(Message.obtain(null, kind).apply {
                this.data = data
                replyTo = target.receiver
            })
        } catch (_: RemoteException) {
            target.alive = false
            throw MusicSourceException(MusicSourceFailure.CONNECTION)
        }
        return musicSourceCallWithin(8_000, MusicSourceFailure.RESPONSE) { target.responses.receive() }
    }

    suspend fun execute(script: String, action: JSONObject? = null): JSONObject = mutex.withLock {
        withContext(Dispatchers.IO) {
            val fp = fingerprintOf(script)
            val reuse = action != null && session?.let { it.alive && it.fingerprint == fp } == true
            if (reuse) {
                val active = session!!
                try {
                    return@withContext musicSourceCallWithin(failure = MusicSourceFailure.TIMEOUT) {
                        val initial = send(active, 3, Bundle().apply { putString("action", action.toString()) })
                        driveMusicSource(
                            initial = initial,
                            action = action,
                            invoke = { send(active, 3, Bundle().apply { putString("action", it.toString()) }) },
                            poll = { send(active, 4) },
                            network = ::network,
                            reply = { id, result ->
                                send(active, 2, Bundle().apply {
                                    putInt("id", id)
                                    putString("response", result?.toString())
                                    if (result == null) putString("error", "音源网络请求失败")
                                })
                            },
                            alreadyInvoked = true,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    invalidate()
                    throw cancelled
                } catch (failure: Exception) {
                    // 仅当隔离连接失效或超时才自动重建重试一次；业务/权限错误直接返回。
                    if (failure is MusicSourceException && failure.reason in setOf(MusicSourceFailure.CONNECTION, MusicSourceFailure.RESPONSE)) {
                        invalidate()
                    } else {
                        if (!active.alive) invalidate()
                        throw failure
                    }
                }
            }

            // 全新初始化（导入校验或首次/切换脚本）
            invalidate()
            musicSourceCallWithin(failure = if (action == null) MusicSourceFailure.INITIALIZATION else MusicSourceFailure.TIMEOUT) {
                val fresh = bindFreshSession(fp)
                try {
                    val result = driveMusicSource(
                        initial = send(fresh, 1, Bundle().apply { putString("script", script) }),
                        action = action,
                        invoke = { send(fresh, 3, Bundle().apply { putString("action", it.toString()) }) },
                        poll = { send(fresh, 4) },
                        network = ::network,
                        reply = { id, result ->
                            send(fresh, 2, Bundle().apply {
                                putInt("id", id)
                                putString("response", result?.toString())
                                if (result == null) putString("error", "音源网络请求失败")
                            })
                        },
                    )
                    if (action != null && fresh.alive) {
                        session = fresh
                    } else {
                        releaseSession(fresh)
                    }
                    result
                } catch (t: Throwable) {
                    releaseSession(fresh)
                    throw t
                }
            }
        }
    }

    private suspend fun network(data: JSONObject): JSONObject {
        val url = data.getString("url").toHttpUrl()
        require(url.scheme == "https" && url.username.isEmpty() && url.password.isEmpty()) { "音源只允许公开 HTTPS 请求" }
        val options = data.optJSONObject("options") ?: JSONObject()
        val method = options.optString("method", "GET").uppercase()
        require(method in setOf("GET", "POST", "PUT", "HEAD"))
        val builder = Request.Builder().url(url)
        var explicitContentType: String? = null
        options.optJSONObject("headers")?.let { headers ->
            headers.keys().forEach { key ->
                val lower = key.lowercase()
                require(lower !in setOf("host", "connection", "content-length", "proxy-authorization"))
                val value = headers.opt(key)?.toString().orEmpty()
                if (lower == "content-type") explicitContentType = value
                builder.header(key, value)
            }
        }
        if (method == "POST" || method == "PUT") {
            val form = options.optJSONObject("form")
            val body = if (form != null) {
                FormBody.Builder().apply {
                    form.keys().forEach { add(it, form.opt(it)?.toString().orEmpty()) }
                }.build()
            } else {
                val rawBody = options.opt("body")?.takeUnless { it == JSONObject.NULL }?.toString().orEmpty()
                val mediaType = (explicitContentType?.takeIf { it.isNotBlank() } ?: "application/json").toMediaType()
                rawBody.toRequestBody(mediaType)
            }
            if (method == "POST") builder.post(body) else builder.put(body)
        } else if (method == "HEAD") {
            builder.head()
        }
        val followMax = options.optInt("follow_max", 0).coerceIn(0, 5)
        val binary = options.optBoolean("binary", false)
        val response = MusicHttp.sourceResponse(builder.build(), 512 * 1024, maxRedirects = followMax)
        val headersJson = JSONObject().apply {
            response.headers.names().forEach { name -> put(name.lowercase(), response.headers[name]) }
        }
        return if (binary) {
            JSONObject()
                .put("statusCode", response.code)
                .put("headers", headersJson)
                .put("bodyBase64", Base64.encodeToString(response.body, Base64.NO_WRAP))
        } else {
            val bodyText = response.body.toString(Charsets.UTF_8)
            val parsed = runCatching { org.json.JSONTokener(bodyText).nextValue() }.getOrNull()
            JSONObject()
                .put("statusCode", response.code)
                .put("headers", headersJson)
                .put("body", parsed ?: bodyText)
        }
    }
}
