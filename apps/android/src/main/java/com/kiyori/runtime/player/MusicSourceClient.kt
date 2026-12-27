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
import org.json.JSONException
import org.json.JSONObject

internal class MusicSourceOutcomeUnknown :
    IllegalStateException("音源操作结果未知，请先核实操作是否已完成，避免重复请求。")

internal fun MusicSourceIpcAssembler.completedState(replyId: Int): String = try {
    consumeUtf8(replyId)
} catch (_: IllegalArgumentException) {
    throw MusicSourceException(MusicSourceFailure.RESPONSE)
}

internal class MusicSourceStateChunk(
    val replyId: Int,
    val index: Int,
    val total: Int,
    val bytes: ByteArray,
)

/** 单片由 MSG_STATE 传递。分片回复必须严格延续第一片，不能用新的第零片重置组装器。 */
internal suspend fun assembleMusicSourceState(
    first: MusicSourceStateChunk,
    pull: suspend (replyId: Int, index: Int) -> MusicSourceStateChunk,
): String {
    if (first.replyId <= 0 || first.total !in 2..MusicSourceIpc.MAX_CHUNKS) {
        throw MusicSourceException(MusicSourceFailure.RESPONSE)
    }
    val assembler = MusicSourceIpcAssembler()
    for (index in 0 until first.total) {
        currentCoroutineContext().ensureActive()
        val chunk = if (index == 0) first else pull(first.replyId, index)
        currentCoroutineContext().ensureActive()
        val last = index == first.total - 1
        if (chunk.replyId != first.replyId || chunk.index != index || chunk.total != first.total ||
            chunk.bytes.size !in 1..MusicSourceIpc.CHUNK_BYTES ||
            (!last && chunk.bytes.size != MusicSourceIpc.CHUNK_BYTES)
        ) throw MusicSourceException(MusicSourceFailure.RESPONSE)
        val complete = assembler.append(chunk.replyId, index, chunk.total, chunk.bytes)
        if (complete != last) throw MusicSourceException(MusicSourceFailure.RESPONSE)
    }
    return assembler.completedState(first.replyId)
}

/** lx_bridge 为每次网络调用分配独立正整数。重复状态不得再次进入网络回调。 */
internal class MusicSourceRequestIds {
    private val seen = HashSet<Int>()

    fun checked(state: JSONObject): JSONObject {
        if (!state.has("requests")) return state
        val requests = state.optJSONArray("requests") ?: throw MusicSourceException(MusicSourceFailure.RESPONSE)
        if (requests.length() > 64 - seen.size) throw MusicSourceException(MusicSourceFailure.RESPONSE)
        for (index in 0 until requests.length()) {
            val id = requests.optJSONObject(index)?.opt("id")
            if (id !is Int || id <= 0 || !seen.add(id)) throw MusicSourceException(MusicSourceFailure.RESPONSE)
        }
        return state
    }
}

/** 上传分片尚未派发动作。尝试发送 MSG_ACTION 后，即使 send 抛错，也不能认定对端没有执行。 */
internal suspend fun <S : Any> runMusicSourceOperation(
    warm: S?,
    importing: Boolean,
    bind: suspend () -> S,
    release: (S) -> Unit,
    canRetain: (S) -> Boolean,
    run: suspend (session: S, reused: Boolean, markDispatch: () -> Unit) -> JSONObject,
): JSONObject {
    var attempted = false
    var reuse = warm != null
    val timeout = if (importing) MusicSourceFailure.INITIALIZATION else MusicSourceFailure.TIMEOUT
    while (true) {
        var active = if (reuse) warm else null
        var retained = false
        try {
            val result = musicSourceCallWithin(failure = timeout) {
                currentCoroutineContext().ensureActive()
                val target = active ?: bind().also { active = it }
                currentCoroutineContext().ensureActive()
                run(target, reuse) {
                    check(!attempted && !importing) { "音源动作不能重复派发" }
                    attempted = true
                }
            }
            currentCoroutineContext().ensureActive()
            retained = !importing && canRetain(requireNotNull(active))
            return result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            val reason = (failure as? MusicSourceException)?.reason
            val interrupted = reason == MusicSourceFailure.CONNECTION || reason == MusicSourceFailure.RESPONSE
            if (attempted && (interrupted || reason == MusicSourceFailure.TIMEOUT || failure is JSONException)) {
                throw MusicSourceOutcomeUnknown()
            }
            // 仅旧会话在上传动作前断开或回执无效，可以走一次首次初始化路径。
            if (!reuse || attempted || !interrupted) throw failure
            reuse = false
        } finally {
            if (!retained) active?.let(release)
        }
    }
}

/**
 * 音源隔离进程客户端：同一脚本在活动期间复用已初始化的 QuickJS 会话，
 * 使需要初始化握手的脚本（如 ikun /lx/init）保持会话态并显著降低切歌延迟；
 * 脚本变更、校验导入或先前会话已断开时，在新调用中重建隔离会话。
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
        var released: Boolean = false,
    )

    private val sessionLock = Any()
    private var generation = 0L
    private var session: WarmSession? = null

    fun invalidate() {
        val old = synchronized(sessionLock) {
            generation++
            session.also { session = null }
        }
        old?.let(::releaseSession)
    }

    private fun releaseSession(target: WarmSession) {
        synchronized(sessionLock) {
            if (target.released) return
            target.released = true
            target.alive = false
            if (session === target) session = null
        }
        target.frames.close(MusicSourceException(MusicSourceFailure.CONNECTION))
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
                val failure = if (message.what == MusicSourceIpc.MSG_FAILURE) {
                    MusicSourceFailure.entries.firstOrNull { it.name == message.data.getString("failure") }
                } else null
                frames.close(MusicSourceException(failure ?: MusicSourceFailure.RESPONSE))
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
                val failure = MusicSourceException(MusicSourceFailure.CONNECTION)
                connected.completeExceptionally(failure)
                frames.close(failure)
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        currentCoroutineContext().ensureActive()
        if (!target.alive) throw MusicSourceException(MusicSourceFailure.CONNECTION)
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
                if (bytes.size !in 1..MusicSourceIpc.CHUNK_BYTES) throw MusicSourceException(MusicSourceFailure.RESPONSE)
                bytes.toString(Charsets.UTF_8)
            }
            MusicSourceIpc.MSG_STATE_CHUNK -> receiveChunkedState(target, first.data)
            else -> {
                target.alive = false
                throw MusicSourceException(MusicSourceFailure.RESPONSE)
            }
        }
        return try {
            JSONObject(stateText)
        } catch (_: JSONException) {
            target.alive = false
            throw MusicSourceException(MusicSourceFailure.RESPONSE)
        }
    }

    private suspend fun receiveChunkedState(target: WarmSession, firstChunkData: Bundle): String {
        fun Bundle.stateChunk() = MusicSourceStateChunk(
            getInt("replyId", -1),
            getInt("index", -1),
            getInt("total", -1),
            getByteArray("chunk") ?: throw MusicSourceException(MusicSourceFailure.RESPONSE),
        )
        return assembleMusicSourceState(firstChunkData.stateChunk()) { replyId, index ->
            val frame = transmit(
                target,
                MusicSourceIpc.MSG_PULL_STATE_CHUNK,
                Bundle().apply {
                    putInt("replyId", replyId)
                    putInt("index", index)
                },
            )
            if (frame.what != MusicSourceIpc.MSG_STATE_CHUNK) throw MusicSourceException(MusicSourceFailure.RESPONSE)
            frame.data.stateChunk()
        }
    }

    private suspend fun sendInit(target: WarmSession, script: String): JSONObject {
        val bundle = Bundle()
        attachUtf8Payload(target, bundle, "scriptBytes", script, maxBytes = MusicSourceIpc.MAX_SCRIPT_BYTES)
        return send(target, MusicSourceIpc.MSG_INIT, bundle)
    }

    private suspend fun sendAction(target: WarmSession, action: JSONObject, markDispatch: () -> Unit): JSONObject {
        val bundle = Bundle()
        attachUtf8Payload(target, bundle, "actionBytes", action.toString())
        currentCoroutineContext().ensureActive()
        if (!target.alive) throw MusicSourceException(MusicSourceFailure.CONNECTION)
        markDispatch()
        return send(target, MusicSourceIpc.MSG_ACTION, bundle)
    }

    private suspend fun sendReply(target: WarmSession, id: Int, result: JSONObject?): JSONObject {
        val bundle = Bundle().apply {
            putInt("id", id)
            if (result == null) putString("error", "音源网络请求失败")
        }
        if (result != null) {
            try {
                attachUtf8Payload(target, bundle, "responseBytes", result.toString())
            } catch (_: IllegalArgumentException) {
                throw MusicSourceException(MusicSourceFailure.RESPONSE)
            }
        }
        return send(target, MusicSourceIpc.MSG_REPLY, bundle)
    }

    suspend fun execute(script: String, action: JSONObject? = null): JSONObject = mutex.withLock {
        withContext(Dispatchers.IO) {
            val fp = fingerprintOf(script)
            val (cached, ticket) = synchronized(sessionLock) { session to generation }
            val warm = cached?.takeIf { action != null && it.alive && it.fingerprint == fp }
            if (warm == null) cached?.let(::releaseSession)
            runMusicSourceOperation(
                warm = warm,
                importing = action == null,
                bind = {
                    if (synchronized(sessionLock) { generation != ticket }) {
                        throw MusicSourceException(MusicSourceFailure.CONNECTION)
                    }
                    bindFreshSession(fp)
                },
                release = ::releaseSession,
                canRetain = { active -> synchronized(sessionLock) { session === active && active.alive } },
            ) { active, reused, markDispatch ->
                synchronized(sessionLock) {
                    if (generation != ticket || !active.alive) throw MusicSourceException(MusicSourceFailure.CONNECTION)
                    session = active
                }
                val initial = if (reused) {
                    sendAction(active, requireNotNull(action), markDispatch)
                } else {
                    sendInit(active, script)
                }
                val requests = MusicSourceRequestIds()
                driveMusicSource(
                    initial = requests.checked(initial),
                    action = action,
                    invoke = { requests.checked(sendAction(active, it, markDispatch)) },
                    poll = { requests.checked(send(active, MusicSourceIpc.MSG_POLL)) },
                    network = ::network,
                    reply = { id, result -> requests.checked(sendReply(active, id, result)) },
                    alreadyInvoked = reused,
                )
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
