package com.kiyori.feature.anime

import android.content.Context
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.runtime.player.PlayerSession
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.math.abs

internal data class AnimeSyncplayState(val connecting: Boolean = false,val connected: Boolean = false,val room: String = "",
    val rtt: Int = 0,val error: String? = null,val messages: List<String> = emptyList())

/** Syncplay 只发送/接收控制事实，所有播放命令仍交给同一个 PlayerSession。 */
internal class AnimeSyncplay private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(AnimeSyncplayState())
    val state = mutable.asStateFlow()
    private var connection: Job? = null
    private var socket: Socket? = null
    private var outgoing: Channel<JSONObject>? = null
    private var revision = 0
    private val player = PlayerSession.getInstance(context)
    private val playback get() = AnimePlayback.getInstance(context)
    fun disconnect() {
        revision++; socket?.close(); socket = null; connection?.cancel(); connection = null
        outgoing?.close(); outgoing = null; mutable.value = mutable.value.copy(connecting = false,connected = false,room = "")
    }
    fun connect(host: String,port: Int,room: String,username: String,tls: Boolean) {
        disconnect()
        val current = revision
        mutable.value = AnimeSyncplayState(connecting = true)
        connection = scope.launch {
            try {
                require(port in 1..65535 && host.isNotBlank() && host.none { it.isWhitespace() || it in "/@?#" }) { "服务器或端口无效" }
                require(host.lowercase() != "syncplay.pl" || tls) { "syncplay.pl 要求 STARTTLS" }
                val identity = requireNotNull(playback.currentIdentity()) { "请先播放一集番剧" }
                val protocol = AnimeSyncplayProtocol()
                val hello = protocol.hello(username,room)
                val endpoint = URI("https",null,host,port,null,null,null)
                val proxy = KiyoriNetworkProxyManager.getInstance(context).selectProxyForRequest(KiyoriNetworkModule.APP_SERVICES,endpoint).first()
                val plain = if(proxy.type() == Proxy.Type.SOCKS) Socket(proxy) else Socket()
                socket = plain
                var transport = plain
                // 取消/超时主动关闭 socket，阻断 connect/read/write/TLS；不依赖线程中断关闭网络。
                coroutineScope {
                    val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { plain.close(); transport.close() } }
                    try {
                        withContext(Dispatchers.IO) {
                            plain.soTimeout = 10_000
                            if(proxy.type() == Proxy.Type.HTTP) {
                                plain.connect(proxy.address(),10_000)
                                val authority = if(host.contains(':')) "[$host]:$port" else "$host:$port"
                                plain.getOutputStream().write("CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n\r\n".toByteArray(Charsets.US_ASCII))
                                plain.getOutputStream().flush()
                                val status = readAnimeSyncplayLine(plain.getInputStream())
                                check(Regex("^HTTP/1\\.[01] 200(?: .*)?$").matches(status)) { "应用代理拒绝 Syncplay CONNECT" }
                                var headerBytes = 0
                                while(true) { val line = readAnimeSyncplayLine(plain.getInputStream()); if(line.isEmpty()) break; headerBytes += line.length; require(headerBytes <= 64*1024) }
                            } else plain.connect(InetSocketAddress(host,port),10_000)
                            if(tls) {
                                plain.getOutputStream().write("{\"TLS\":{\"startTLS\":\"send\"}}\r\n".toByteArray(Charsets.UTF_8)); plain.getOutputStream().flush()
                                val response = JSONObject(readAnimeSyncplayLine(plain.getInputStream()))
                                check(response.optJSONObject("TLS")?.optString("startTLS") == "true") { "Syncplay 服务器拒绝 STARTTLS" }
                                val secure = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain,host,port,true) as SSLSocket
                                transport = secure
                                secure.sslParameters = secure.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                                secure.soTimeout = 10_000; secure.startHandshake()
                            }
                        }
                        check(current == revision)
                        val messages = Channel<JSONObject>(64); outgoing = messages
                        val writer = launch {
                            for(message in messages) {
                                val timeout = launch { delay(10_000); transport.close() }
                                try { withContext(Dispatchers.IO) { transport.getOutputStream().write((message.toString()+"\r\n").toByteArray(Charsets.UTF_8)); transport.getOutputStream().flush() } }
                                finally { timeout.cancel() }
                            }
                        }
                        messages.send(hello)
                        var joined = false
                        var announced = ""
                        val controls = launch {
                            player.controlChanges.collect { seek ->
                                if(joined && playback.currentIdentity()?.subject?.id == identity.subject.id) {
                                    val state = player.state.value
                                    messages.send(protocol.state(state.pendingSeekTargetSeconds ?: state.positionSeconds,state.paused,change = true,seek = seek))
                                }
                            }
                        }
                        val ticker = launch {
                            while(true) {
                                delay(1000)
                                val active = playback.currentIdentity()
                                check(active != null && active.subject.id == identity.subject.id) { "当前番剧已关闭或切换，Syncplay 已断开" }
                                if(!joined) continue
                                val state = player.state.value
                                if(!state.loading && state.durationSeconds > 0) {
                                    val fileName = "${active.subject.id}[${active.episode+1}]"
                                    if(announced != fileName) {
                                        messages.send(JSONObject().put("Set",JSONObject().put("file",JSONObject().put("name",fileName).put("duration",state.durationSeconds).put("size",0))))
                                        announced = fileName
                                    }
                                    messages.send(protocol.state(state.pendingSeekTargetSeconds ?: state.positionSeconds,state.paused))
                                } else messages.send(protocol.state(state.positionSeconds.coerceAtLeast(0.0),true))
                            }
                        }
                        try {
                            while(current == revision) {
                                val message = JSONObject(withContext(Dispatchers.IO) { readAnimeSyncplayLine(transport.getInputStream()) })
                                message.optJSONObject("Error")?.let { error(it.optString("message","Syncplay 协议错误")) }
                                when {
                                    message.has("Hello") -> {
                                        protocol.joined(message); joined = true
                                        mutable.value = mutable.value.copy(connecting = false,connected = true,room = protocol.room)
                                        messages.send(JSONObject().put("Set",JSONObject().put("ready",JSONObject().put("isReady",true).put("manuallyInitiated",false))))
                                    }
                                    message.has("State") -> {
                                        val target = protocol.receive(message)
                                        mutable.value = mutable.value.copy(rtt = (protocol.rtt*1000).toInt())
                                        val state = player.state.value
                                        if(joined && target != null && !state.loading && state.durationSeconds > 0 && !state.seeking && state.pendingSeekTargetSeconds == null) {
                                            val pauseChanged = target.paused != state.paused
                                            val seekChanged = target.seek || abs(target.position-state.positionSeconds) > 1
                                            if(pauseChanged || seekChanged) {
                                                player.applyRemoteControl(target.paused,target.position.takeIf { seekChanged })
                                            }
                                        }
                                        if(joined) messages.send(protocol.state(player.state.value.positionSeconds,player.state.value.paused))
                                    }
                                    message.has("Set") -> {
                                        val users = message.getJSONObject("Set").optJSONObject("user")
                                        users?.keys()?.forEach { name ->
                                            val entry = users.getJSONObject(name)
                                            entry.optJSONObject("event")?.let { append("$name：${it.keys().asSequence().joinToString()}") }
                                            if(name != protocol.username) entry.optJSONObject("file")?.optString("name")?.let { file ->
                                                val episode = animeSyncplayEpisode(file,identity.subject.id)
                                                if(episode != null && episode != playback.currentIdentity()?.episode) {
                                                    check(playback.selectEpisode(episode)) { "房间选择的剧集不在当前线路中" }
                                                }
                                            }
                                        }
                                    }
                                    message.has("Chat") -> message.optJSONObject("Chat")?.let {
                                        val text = "${it.optString("username")}：${it.optString("message")}"
                                        append(text)
                                        if(text.length in 1..100 && playback.currentIdentity()?.subject?.id == identity.subject.id) player.companions.addLocal(text,player.state.value.positionSeconds.coerceAtLeast(0.0),0xffa500)
                                    }
                                }
                            }
                        } finally { controls.cancel(); ticker.cancel(); messages.close(); writer.cancel() }
                    } finally { closer.cancel() }
                }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { if(current == revision) mutable.value = mutable.value.copy(error = e.message ?: "Syncplay 连接失败") }
            finally { if(current == revision) { socket?.close(); socket = null; outgoing = null; mutable.value = mutable.value.copy(connecting = false,connected = false) } }
        }
    }
    fun chat(value: String) {
        require(value.isNotBlank() && value.length <= 500) { "聊天内容需要 1–500 字符" }
        check(mutable.value.connected && outgoing?.trySend(JSONObject().put("Chat",value))?.isSuccess == true) { "Syncplay 尚未连接或发送队列已满" }
    }
    private fun append(value: String) { mutable.value = mutable.value.copy(messages = (mutable.value.messages + value).takeLast(100)) }
    companion object {
        @Volatile private var instance: AnimeSyncplay? = null
        fun getInstance(context: Context): AnimeSyncplay = instance ?: synchronized(this) { instance ?: AnimeSyncplay(context.applicationContext).also { instance = it } }
    }
}
