package com.kiyori.runtime.api.speech

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONObject

/** VoiceGenie 信封。移植自 kuxiaowo/wechat-asr-bridge (MIT)，许可见 assets/licenses/asr-bridge-MIT.txt。 */
internal object DoubaoAsrProtocol {
    fun request(event: String, appKey: String, taskId: String = "", payload: JSONObject = JSONObject(),
        audio: ByteArray? = null, sequence: Int? = null): ByteArray {
        val output = ByteArrayOutputStream()
        fun field(number: Int, bytes: ByteArray) {
            output.write(varint((number shl 3 or 2).toLong()))
            output.write(varint(bytes.size.toLong()))
            output.write(bytes)
        }
        fun text(number: Int, value: String) = field(number, value.toByteArray(Charsets.UTF_8))
        text(2, appKey); text(3, "VoiceGenie"); text(5, event); text(6, payload.toString())
        if (taskId.isNotEmpty()) text(8, taskId)
        if (audio != null) field(7, audio)
        if (sequence != null) {
            require(sequence > 0)
            output.write(varint(9L shl 3)); output.write(varint(sequence.toLong()))
        }
        return output.toByteArray()
    }

    internal fun varint(value: Long): ByteArray {
        require(value >= 0)
        var remaining = value
        val output = ByteArrayOutputStream()
        while (remaining > 127) {
            output.write((remaining.toInt() and 127) or 128)
            remaining = remaining ushr 7
        }
        output.write(remaining.toInt())
        return output.toByteArray()
    }

    fun response(data: ByteArray): JSONObject {
        require(data.size <= SpeechPcmAudio.MAX_RESPONSE_BYTES) { "语音响应超过大小上限" }
        val names = mapOf(1 to "task_id", 2 to "message_id", 3 to "namespace", 4 to "event",
            5 to "status_code", 6 to "status_text", 7 to "payload", 8 to "data", 9 to "seq_id",
            10 to "session_id", 11 to "log_id")
        val result = JSONObject()
        var offset = 0
        fun number(): Long {
            var value = 0L
            repeat(10) { index ->
                require(offset < data.size) { "语音协议整数被截断" }
                val byte = data[offset++].toInt() and 255
                require(index != 9 || byte <= 1) { "语音协议整数溢出" }
                value = value or ((byte and 127).toLong() shl (index * 7))
                if (byte and 128 == 0) return value
            }
            error("语音协议整数无效")
        }
        while (offset < data.size) {
            val tag = number()
            require(tag > 0 && tag ushr 3 <= Int.MAX_VALUE) { "语音协议字段无效" }
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7).toInt()
            val integer = field == 5 || field == 9
            if (field in names) require(wire == if (integer) 0 else 2) { "语音协议字段类型无效" }
            if (wire == 0) {
                val value = number()
                names[field]?.let { result.put(it, value) }
                continue
            }
            val length = when (wire) { 1 -> 8L; 2 -> number(); 5 -> 4L; else -> error("语音协议 wire type 无效") }
            require(length >= 0 && length <= data.size - offset) { "语音协议字段被截断" }
            val end = offset + length.toInt()
            if (field in names && field != 8) {
                val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                result.put(names.getValue(field), decoder.decode(ByteBuffer.wrap(data, offset, length.toInt())).toString())
            }
            offset = end
        }
        return result
    }
}
