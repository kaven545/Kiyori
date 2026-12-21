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

    private data class IpcFrame(val what: Int, val data: Bundle)

    private class WarmSession(
        val fingerprint: String,
        val remote: Messenger,
        val receiver: Messenger,
        val frames: Channel<IpcFrame>,
        val connection: ServiceConnection,
        var nextPayloadId: Int = 1,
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
        target.frames.close()
        runCatching { context.unbindService(target.connection) }
    }

    private fun fingerprintOf(script: String): String =
        MessageDigest.getInstance("SHA-256").digest(script.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private suspend fun bindFreshSession(fingerprint: String): WarmSession {
        val connected = CompletableDeferred<Messenger>()
        val frames = Channel<IpcFrame>(16)
        var holder: WarmSession? = null
        val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what == MusicSourceIpc.MSG_STATE ||
                message.what == MusicSourceIpc.MSG_UPLOAD_ACK ||
                message.what == MusicSourceIpc.MSG_STATE_CHUNK
            ) {
                if (frames.trySend(IpcFrame(message.what, Bundle(message.data))).isFailure) {
                    holder?.alive = false
                    frames.close(MusicSourceException(MusicSourceFailure.RESPONSE))
                }
            } else {
                holder?.alive = false
                frames.close(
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
                frames.close(failure)
            }
            override fun onNullBinding(name: ComponentName) {
                holder?.alive = false
                connected.completeExceptionally(MusicSourceException(MusicSourceFailure.CONNECTION))
            }
            override fun onBindingDied(name: ComponentName) {
                holder?.alive = false
                val failure = MusicSourceException(MusicSourceFailure.CONNECTION)
                connected.completeExceptionally(failure)
                frames.close(failure)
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
            frames.close()
            runCatching { context.unbindService(connection) }
            throw t
        }
        return WarmSession(fingerprint, remote, receiver, frames, connection).also { holder = it }
    }

    private suspend fun transmit(target: WarmSession, kind: Int, data: Bundle): IpcFrame {
        try {
            target.remote.send(Message.obtain(null, kind).apply {
                this.data = data
                replyTo = target.receiver
            })
        } catch (_: RemoteException) {
            target.alive = false
            throw MusicSourceException(MusicSourceFailure.CONNECTION)
        }
        return musicSourceCallWithin(15_000, MusicSourceFailure.RESPONSE) { target.frames.receive() }
    }

    /** 超过 64 KiB 的 UTF-8 载荷逐片传输并等待确认，避免触发 Android oneway Binder 异步缓冲区上限。 */
    private suspend fun attachUtf8Payload(
        target: WarmSession,
        bundle: Bundle,
        inlineKey: String,
        text: String,
        maxBytes: Int = MusicSourceIpc.MAX_PAYLOAD_BYTES,
    ) {
        val chunks = MusicSourceIpc.splitUtf8(text, maxBytes = maxBytes)
        if (chunks.size == 1) {
            bundle.putByteArray(inlineKey, chunks[0])
            return
        }
        val payloadId = target.nextPayloadId++
        for (index in chunks.indices) {
            val ack = transmit(
                target,
                MusicSourceIpc.MSG_UPLOAD_CHUNK,
                Bundle().apply {
                    putInt("payloadId", payloadId)
                    putInt("index", index)
                    putInt("total", chunks.size)
                    putByteArray("chunk", chunks[index])
                },
            )
            if (ack.what != MusicSourceIpc.MSG_UPLOAD_ACK ||
                ack.data.getInt("payloadId", -1) != payloadId ||
                ack.data.getInt("index", -1) != index
            ) {
                target.alive = false
                throw MusicSourceException(MusicSourceFailure.RESPONSE)
            }
        }
        bundle.putInt("payloadId", payloadId)
    }

    private suspend fun send(target: WarmSession, kind: Int, data: Bundle = Bundle()): JSONObject {
        val first = transmit(target, kind, data)
        val stateText = when (first.what) {
            MusicSourceIpc.MSG_STATE -> {
                val bytes = first.data.getByteArray("stateBytes") ?: run {
                    target.alive = false
                    throw MusicSourceException(MusicSourceFailure.RESPONSE)
                }
                bytes.toString(Charsets.UTF_8)
            }
            MusicSourceIpc.MSG_STATE_CHUNK -> receiveChunkedState(target, first.data)
            else -> {
                target.alive = false
                throw MusicSourceException(MusicSourceFailure.RESPONSE)
            }
        }
        return runCatching { JSONObject(stateText) }.getOrElse {
            target.alive = false
            throw MusicSourceException(MusicSourceFailure.RESPONSE)
        }
    }

    private suspend fun receiveChunkedState(target: WarmSession, firstChunkData: Bundle): String {
        val replyId = firstChunkData.getInt("replyId", -1)
        val total = firstChunkData.getInt("total", -1)
        val firstIndex = firstChunkData.getInt("index", -1)
        val firstBytes = firstChunkData.getByteArray("chunk") ?: throw MusicSourceException(MusicSourceFailure.RESPONSE)
        val assembler = MusicSourceIpcAssembler()
        val doneFirst = runCatching { assembler.append(replyId, firstIndex, total, firstBytes) }.getOrElse {
            target.alive = false
            throw MusicSourceException(MusicSourceFailure.RESPONSE)
        }
        if (!doneFirst) {
            for (index in 1 until total) {
                val frame = transmit(
                    target,
                    MusicSourceIpc.MSG_PULL_STATE_CHUNK,
                    Bundle().apply {
                        putInt("replyId", replyId)
                        putInt("index", index)
                    },
                )
                if (frame.what != MusicSourceIpc.MSG_STATE_CHUNK) {
                    target.alive = false
                    throw MusicSourceException(MusicSourceFailure.RESPONSE)
                }
                val chunkBytes = frame.data.getByteArray("chunk") ?: run {
                    target.alive = false
                    throw MusicSourceException(MusicSourceFailure.RESPONSE)
                }
                runCatching {
                    assembler.append(
                        frame.data.getInt("replyId", -1),
                        frame.data.getInt("index", -1),
                        frame.data.getInt("total", -1),
                        chunkBytes,
                    )
                }.getOrElse {
                    target.alive = false
                    throw MusicSourceException(MusicSourceFailure.RESPONSE)
                }
            }
        }
        return runCatching { assembler.consumeUtf8(replyId) }.getOrElse {
            target.alive = false
            throw MusicSourceException(MusicSourceFailure.RESPONSE)
        }
    }

    private suspend fun sendInit(target: WarmSession, script: String): JSONObject {
        val bundle = Bundle()
        attachUtf8Payload(target, bundle, "scriptBytes", script, maxBytes = MusicSourceIpc.MAX_SCRIPT_BYTES)
        return send(target, MusicSourceIpc.MSG_INIT, bundle)
    }

    private suspend fun sendAction(target: WarmSession, action: JSONObject): JSONObject {
        val bundle = Bundle()
        attachUtf8Payload(target, bundle, "actionBytes", action.toString())
        return send(target, MusicSourceIpc.MSG_ACTION, bundle)
    }

    private suspend fun sendReply(target: WarmSession, id: Int, result: JSONObject?): JSONObject {
        val bundle = Bundle().apply {
            putInt("id", id)
            if (result == null) putString("error", "音源网络请求失败")
        }
        if (result != null) {
            attachUtf8Payload(target, bundle, "responseBytes", result.toString())
        }
        return send(target, MusicSourceIpc.MSG_REPLY, bundle)
    }

    suspend fun execute(script: String, action: JSONObject? = null): JSONObject = mutex.withLock {
        withContext(Dispatchers.IO) {
            val fp = fingerprintOf(script)
            val reuse = action != null && session?.let { it.alive && it.fingerprint == fp } == true
            if (reuse) {
                val active = session!!
                try {
                    return@withContext musicSourceCallWithin(failure = MusicSourceFailure.TIMEOUT) {
                        val initial = sendAction(active, action)
                        driveMusicSource(
                            initial = initial,
                            action = action,
                            invoke = { sendAction(active, it) },
                            poll = { send(active, MusicSourceIpc.MSG_POLL) },
                            network = ::network,
                            reply = { id, result -> sendReply(active, id, result) },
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
                        initial = sendInit(fresh, script),
                        action = action,
                        invoke = { sendAction(fresh, it) },
                        poll = { send(fresh, MusicSourceIpc.MSG_POLL) },
                        network = ::network,
                        reply = { id, result -> sendReply(fresh, id, result) },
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
