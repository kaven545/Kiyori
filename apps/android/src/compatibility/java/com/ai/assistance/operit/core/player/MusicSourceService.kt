package com.ai.assistance.operit.core.player

import android.app.Service
import android.content.Intent
import android.os.*
import android.util.Base64
import com.ai.assistance.operit.core.tools.javascript.QuickJsNativeRuntime
import com.kiyori.runtime.player.MusicSourceFailure
import com.kiyori.runtime.player.MusicSourceIpc
import com.kiyori.runtime.player.MusicSourceIpcAssembler
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/** isolatedProcess：脚本崩溃与应用隔离。网络只由宿主校验并代理，不加载通用 JsEngine。 */
class MusicSourceService : Service() {
    private val worker = HandlerThread("MusicSource").apply { start() }
    private val watchdog = Executors.newSingleThreadScheduledExecutor()
    private val random = SecureRandom()
    private var runtime: QuickJsNativeRuntime? = null
    private val uploadAssembler = MusicSourceIpcAssembler()
    private var outgoingReplySeq = 0
    private var outgoingReplyId = -1
    private var outgoingReplyChunks: List<ByteArray> = emptyList()

    /** 纯计算加密/编码/压缩桥，仅服务 lx.utils；严禁暴露网络、文件、系统或宿主工具。 */
    private val cryptoBridge = object : QuickJsNativeRuntime.HostBridge {
        override fun onCall(method: String, argsJson: String?): String {
            val args = JSONObject(argsJson ?: "{}")
            return when (method) {
                "md5" -> {
                    val text = args.getString("text")
                    require(text.length <= 1_048_576)
                    MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }
                }
                "randomBytes" -> {
                    val size = args.getInt("size")
                    require(size in 1..65_536)
                    ByteArray(size).also(random::nextBytes).let { Base64.encodeToString(it, Base64.NO_WRAP) }
                }
                "aesEncrypt" -> {
                    val data = decodeLimited(args.getString("dataB64"))
                    val key = decodeLimited(args.getString("keyB64"), 64)
                    val ivStr = args.optString("ivB64")
                    val mode = args.getString("mode").lowercase()
                    val transformation = when (mode) {
                        "aes-128-cbc", "aes-256-cbc" -> "AES/CBC/PKCS5Padding"
                        "aes-128-ecb", "aes-256-ecb" -> "AES/ECB/PKCS5Padding"
                        "aes-128-ecb-nopadding", "aes-ecb-nopadding" -> "AES/ECB/NoPadding"
                        "aes-128-cbc-nopadding", "aes-cbc-nopadding" -> "AES/CBC/NoPadding"
                        else -> error("Unsupported AES mode")
                    }
                    val cipher = Cipher.getInstance(transformation)
                    val keySpec = SecretKeySpec(key, "AES")
                    if (transformation.contains("/CBC/")) {
                        val iv = decodeLimited(ivStr, 32)
                        cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv))
                    } else {
                        cipher.init(Cipher.ENCRYPT_MODE, keySpec)
                    }
                    Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
                }
                "rsaEncrypt" -> {
                    val data = decodeLimited(args.getString("dataB64"), 4096)
                    val pem = args.getString("keyPem")
                        .replace("-----BEGIN PUBLIC KEY-----", "")
                        .replace("-----END PUBLIC KEY-----", "")
                        .replace(Regex("\\s+"), "")
                    val keyBytes = decodeLimited(pem, 4096)
                    val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
                    val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, pubKey)
                    Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
                }
                "zlibInflate" -> {
                    val input = decodeLimited(args.getString("dataB64"))
                    val inflater = Inflater()
                    try {
                        inflater.setInput(input)
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (!inflater.finished()) {
                            val count = inflater.inflate(buf)
                            if (count == 0) {
                                if (inflater.needsInput() || inflater.needsDictionary()) break
                            } else {
                                require(out.size() + count <= 2 * 1024 * 1024) { "Inflate limit exceeded" }
                                out.write(buf, 0, count)
                            }
                        }
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    } finally {
                        inflater.end()
                    }
                }
                "zlibDeflate" -> {
                    val input = decodeLimited(args.getString("dataB64"))
                    val deflater = Deflater()
                    try {
                        deflater.setInput(input)
                        deflater.finish()
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (!deflater.finished()) {
                            val count = deflater.deflate(buf)
                            if (count <= 0) break
                            require(out.size() + count <= 2 * 1024 * 1024) { "Deflate limit exceeded" }
                            out.write(buf, 0, count)
                        }
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    } finally {
                        deflater.end()
                    }
                }
                else -> error("Host access denied")
            }
        }

        private fun decodeLimited(b64: String, maxBytes: Int = 1_048_576): ByteArray {
            require(b64.length <= maxBytes * 2)
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            require(bytes.size <= maxBytes)
            return bytes
        }
    }

    private val messenger = Messenger(Handler(worker.looper) { message ->
        val reply = message.replyTo ?: return@Handler true
        // native 死循环也受期限约束；隔离进程退出令主进程收到连接断开，不能无限占线程。
        // VM 混淆音源（如 ikun v5）在解释执行的 QuickJS 中单步可能达数秒，12 秒上限兼顾低端机与防卡死。
        val deadline = watchdog.schedule({ Process.killProcess(Process.myPid()) }, 12, TimeUnit.SECONDS)
        var failure = MusicSourceFailure.RUNTIME
        fun fail() = reply.send(Message.obtain(null, MusicSourceIpc.MSG_FAILURE).apply {
            data = Bundle().apply { putString("failure", failure.name) }
        })
        try {
            val data = message.data
            when (message.what) {
                MusicSourceIpc.MSG_UPLOAD_CHUNK -> {
                    failure = MusicSourceFailure.RESPONSE
                    val payloadId = data.getInt("payloadId", -1)
                    val index = data.getInt("index", -1)
                    val total = data.getInt("total", -1)
                    val chunk = data.getByteArray("chunk") ?: error("Missing chunk")
                    uploadAssembler.append(payloadId, index, total, chunk)
                    reply.send(Message.obtain(null, MusicSourceIpc.MSG_UPLOAD_ACK).apply {
                        this.data = Bundle().apply {
                            putInt("payloadId", payloadId)
                            putInt("index", index)
                        }
                    })
                    return@Handler true
                }
                MusicSourceIpc.MSG_PULL_STATE_CHUNK -> {
                    failure = MusicSourceFailure.RESPONSE
                    val replyId = data.getInt("replyId", -1)
                    val index = data.getInt("index", -1)
                    require(replyId > 0 && replyId == outgoingReplyId && index in outgoingReplyChunks.indices)
                    val chunk = outgoingReplyChunks[index]
                    val total = outgoingReplyChunks.size
                    if (index == total - 1) {
                        outgoingReplyId = -1
                        outgoingReplyChunks = emptyList()
                    }
                    reply.send(Message.obtain(null, MusicSourceIpc.MSG_STATE_CHUNK).apply {
                        this.data = Bundle().apply {
                            putInt("replyId", replyId)
                            putInt("index", index)
                            putInt("total", total)
                            putByteArray("chunk", chunk)
                        }
                    })
                    return@Handler true
                }
                MusicSourceIpc.MSG_INIT -> {
                    outgoingReplyId = -1
                    outgoingReplyChunks = emptyList()
                    runtime?.close()
                    runtime = QuickJsNativeRuntime.create(cryptoBridge, 48L * 1024 * 1024, 1024L * 1024)
                    eval(assets.open("music/lx_bridge.js").bufferedReader().use { it.readText() })
                    failure = MusicSourceFailure.SCRIPT
                    val script = readIncomingUtf8(data, "scriptBytes") ?: error("Missing source")
                    require(script.toByteArray(Charsets.UTF_8).size <= MusicSourceIpc.MAX_SCRIPT_BYTES)
                    val meta = parseScriptMeta(script)
                    callJs("__musicConfigure", JSONArray().put(meta).toString())
                    callJs("__musicLockdown")
                    eval(script)
                }
                MusicSourceIpc.MSG_REPLY -> {
                    failure = MusicSourceFailure.SCRIPT
                    val id = data.getInt("id")
                    val responseText = readIncomingUtf8(data, "responseBytes")
                    val responseValue: Any = responseText?.let(::JSONObject) ?: JSONObject.NULL
                    val errorText = data.getString("error").orEmpty()
                    callJs("__musicReply", JSONArray().put(id).put(responseValue).put(errorText).toString())
                }
                MusicSourceIpc.MSG_ACTION -> {
                    failure = MusicSourceFailure.SCRIPT
                    val action = readIncomingUtf8(data, "actionBytes") ?: error("Missing action")
                    callJs("__musicAction", JSONArray().put(JSONObject(action)).toString())
                }
                MusicSourceIpc.MSG_POLL -> {
                    failure = MusicSourceFailure.SCRIPT
                }
                else -> error("Unsupported message")
            }
            runtime!!.executePendingJobs(1024)
            failure = MusicSourceFailure.RESPONSE
            val state = callJs("__musicPoll")
            val stateChunks = MusicSourceIpc.splitUtf8(state, maxBytes = MusicSourceIpc.MAX_PAYLOAD_BYTES)
            if (stateChunks.size == 1) {
                outgoingReplyId = -1
                outgoingReplyChunks = emptyList()
                reply.send(Message.obtain(null, MusicSourceIpc.MSG_STATE).apply {
                    this.data = Bundle().apply { putByteArray("stateBytes", stateChunks[0]) }
                })
            } else {
                val replyId = ++outgoingReplySeq
                outgoingReplyId = replyId
                outgoingReplyChunks = stateChunks
                reply.send(Message.obtain(null, MusicSourceIpc.MSG_STATE_CHUNK).apply {
                    this.data = Bundle().apply {
                        putInt("replyId", replyId)
                        putInt("index", 0)
                        putInt("total", stateChunks.size)
                        putByteArray("chunk", stateChunks[0])
                    }
                })
            }
        } catch (_: Exception) {
            // 隔离脚本可能包含私有地址、Key 或服务端错误；只回传固定阶段文案。
            fail()
        } catch (_: LinkageError) {
            // 缺失或 ABI 不匹配的 native 库属于环境失败，不能让绑定一直等到总超时。
            failure = MusicSourceFailure.RUNTIME
            fail()
        } finally { deadline.cancel(false) }
        true
    })

    private fun readIncomingUtf8(data: Bundle, inlineKey: String): String? {
        val payloadId = data.getInt("payloadId", -1)
        if (payloadId > 0) return uploadAssembler.consumeUtf8(payloadId)
        val inline = data.getByteArray(inlineKey) ?: return null
        require(inline.size <= MusicSourceIpc.CHUNK_BYTES) { "Inline payload exceeds chunk limit" }
        return inline.toString(Charsets.UTF_8)
    }

    private fun parseScriptMeta(script: String): JSONObject {
        fun field(key: String, limit: Int = 200) = Regex("(?m)^\\s*\\*?\\s*@$key[ \\t]+([^\\r\\n]+)")
            .find(script)?.groupValues?.get(1)?.trim()?.take(limit).orEmpty()
        return JSONObject()
            .put("name", field("name"))
            .put("description", field("description", 1000))
            .put("version", field("version"))
            .put("author", field("author"))
            .put("homepage", field("homepage", 300))
            .put("rawScript", script)
    }

    private fun eval(script: String): String {
        val result = runtime!!.eval(script, "<music-source>")
        check(result.success) { "音乐脚本执行失败" }
        return if (result.valueJson == null) "" else JSONArray("[${result.valueJson}]").optString(0)
    }

    private fun callJs(name: String, argsJson: String = "[]"): String {
        val result = runtime!!.callFunction(name, argsJson, "<music:$name>")
        check(result.success) { "音乐脚本执行失败" }
        return if (result.valueJson == null) "" else JSONArray("[${result.valueJson}]").optString(0)
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        // 仅在此服务实例销毁时释放，避免旧 onUnbind 清理新绑定初始化的 runtime。
        Handler(worker.looper).post {
            uploadAssembler.reset()
            outgoingReplyId = -1
            outgoingReplyChunks = emptyList()
            runtime?.close()
            runtime = null
        }
        worker.quitSafely(); watchdog.shutdown(); super.onDestroy()
    }
}
