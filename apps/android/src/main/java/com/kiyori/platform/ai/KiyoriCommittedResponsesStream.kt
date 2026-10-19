package com.kiyori.platform.ai

import org.json.JSONObject

/**
 * 一个实际 provider execution 对应一个 Rust 投影。宿主必须 use/close；编号不是指针，
 * close 等待在途动作并释放会话，不借助 GC 决定业务生命周期。
 */
internal class KiyoriCommittedResponsesStream(localExecutionId: String) : AutoCloseable {
    private var handle = KiyoriResponsesCore.openCommittedStream(localExecutionId)

    @Synchronized
    fun prepare(payload: String): JSONObject = invoke(0, payload)

    /** 回执字段必须来自 Room writer 的返回事件，不能直接把 prepare 候选回填。 */
    @Synchronized
    fun confirm(receipt: JSONObject): JSONObject = invoke(1, receipt.toString())

    @Synchronized
    fun finish() { invoke(2, "") }

    @Synchronized
    fun replay(payload: String, receipt: JSONObject): JSONObject =
        invoke(3, JSONObject().put("payloadJson", payload).put("receipt", receipt).toString())

    @Synchronized
    fun snapshot(): JSONObject = invoke(4, "").getJSONObject("messageState")

    private fun invoke(operation: Int, payload: String): JSONObject {
        check(handle > 0L) { "RESPONSES_JNI_SESSION_CLOSED" }
        return JSONObject(KiyoriResponsesCore.committedStreamAction(handle, operation, payload))
    }

    @Synchronized
    override fun close() {
        val closing = handle
        handle = 0L
        if (closing > 0L) KiyoriResponsesCore.closeCommittedStream(closing)
    }
}
