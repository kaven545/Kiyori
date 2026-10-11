package com.kiyori.feature.anime

import org.json.JSONObject
import java.io.InputStream
import kotlin.math.max

internal data class AnimeSyncplayPosition(val position: Double,val paused: Boolean,val seek: Boolean)

/** 单一连接内的 ACK 和延迟状态；调用方在一个协程上串行使用。 */
internal class AnimeSyncplayProtocol(private val now: () -> Double = { System.currentTimeMillis()/1000.0 }) {
    var username = ""; private set
    var room = ""; private set
    var rtt = 0.0; private set
    private var averageRtt = 0.0
    private var serverRtt = 0.0
    private var latency: Double? = null
    private var clientAck = 0
    private var serverAck = 0
    fun hello(name: String,room: String): JSONObject {
        require(name.isNotBlank() && name.length <= 100 && room.isNotBlank() && room.length <= 100) { "用户名和房间名需要 1–100 字符" }
        return JSONObject().put("Hello",JSONObject().put("username",name).put("room",JSONObject().put("name",room)).put("version","1.7.0")
            .put("features",JSONObject().put("chat",true).put("readiness",true).put("featureList",true).put("sharedPlaylists",false).put("managedRooms",false)))
    }
    fun joined(message: JSONObject) {
        val hello = message.getJSONObject("Hello")
        username = hello.getString("username"); room = hello.getJSONObject("room").getString("name")
    }
    fun receive(message: JSONObject): AnimeSyncplayPosition? {
        val state = message.getJSONObject("State")
        state.optJSONObject("ping")?.let { ping ->
            if(ping.has("latencyCalculation")) latency = ping.getDouble("latencyCalculation").also { require(it.isFinite()) }
            serverRtt = ping.optDouble("serverRtt",0.0).coerceAtLeast(0.0)
            if(ping.has("clientLatencyCalculation")) {
                rtt = (now()-ping.getDouble("clientLatencyCalculation")).coerceAtLeast(0.0)
                require(rtt.isFinite() && serverRtt.isFinite()) { "服务器延迟值无效" }
                averageRtt = if(averageRtt == 0.0) rtt else averageRtt*0.85+rtt*0.15
            }
        }
        state.optJSONObject("ignoringOnTheFly")?.let { ack ->
            if(ack.has("server")) { serverAck = ack.getInt("server"); clientAck = 0 }
            else if(ack.optInt("client",-1) == clientAck) clientAck = 0
        }
        if(clientAck != 0) return null
        val play = state.optJSONObject("playstate") ?: return null
        val position = play.getDouble("position"); require(position.isFinite() && position >= 0) { "服务器进度无效" }
        val paused = play.getBoolean("paused")
        return AnimeSyncplayPosition(position + if(paused) 0.0 else max(0.0,(averageRtt-serverRtt)/2),paused,play.optBoolean("doSeek"))
    }
    fun state(position: Double,paused: Boolean,change: Boolean = false,seek: Boolean = false): JSONObject {
        require(position.isFinite() && position >= 0)
        if(change) clientAck++
        val ping = JSONObject().put("clientRtt",rtt).put("clientLatencyCalculation",now())
        latency?.let { ping.put("latencyCalculation",it) }
        val value = JSONObject().put("ping",ping).put("playstate",JSONObject().put("position",position).put("paused",paused).put("doSeek",seek))
        if(clientAck > 0 || serverAck > 0) {
            value.put("ignoringOnTheFly",JSONObject().apply { if(clientAck > 0) put("client",clientAck); if(serverAck > 0) put("server",serverAck) })
            serverAck = 0
        }
        return JSONObject().put("State",value)
    }
}

/** 逐字节读取避免 STARTTLS 前预读 TLS 字节；错误/过长/截断数据不被忽略。 */
internal fun readAnimeSyncplayLine(input: InputStream): String {
    val bytes = java.io.ByteArrayOutputStream()
    while(true) {
        val value = input.read(); check(value >= 0) { "Syncplay 连接已关闭" }
        if(value == 10) break
        require(bytes.size() < 64*1024) { "Syncplay 消息超过 64 KB" }; bytes.write(value)
    }
    return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString().removeSuffix("\r")
}
internal fun animeSyncplayEpisode(name: String,subjectId: Long): Int? {
    val match = Regex("^(\\d+)\\[(\\d+)\\]$").matchEntire(name) ?: return null
    if(match.groupValues[1].toLongOrNull() != subjectId) return null
    return match.groupValues[2].toIntOrNull()?.takeIf { it > 0 }?.minus(1)
}
