package com.kiyori.runtime.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

/** 同一轮 poll 会清空脚本待发队列，发送 action 前必须保存初始化期间产生的请求。 */
internal suspend fun driveMusicSource(
    initial: JSONObject,
    action: JSONObject?,
    invoke: suspend (JSONObject) -> JSONObject,
    poll: suspend () -> JSONObject,
    network: suspend (JSONObject) -> JSONObject,
    reply: suspend (Int, JSONObject?) -> JSONObject,
    alreadyInvoked: Boolean = false,
): JSONObject {
    var state = initial
    var invoked = alreadyInvoked
    var count = 0
    val pending = ArrayDeque<JSONObject>()
    while (true) {
        currentCoroutineContext().ensureActive()
        val failureMessage = state.optString("failure", "").takeIf { it.isNotBlank() && it != "null" }
        check(failureMessage == null) { failureMessage ?: "音源解析失败，请核对音源权限或所选音质" }
        state.optJSONArray("requests")?.let { requests ->
            for (i in 0 until requests.length()) {
                check(++count <= 64) { "音源网络请求超限" }
                pending.addLast(requests.getJSONObject(i))
            }
        }
        val initialized = state.optJSONObject("initialized")
        if (initialized != null) {
            if (!initialized.optBoolean("status")) throw MusicSourceException(MusicSourceFailure.INITIALIZATION)
            // 导入只校验初始化信息；不为更新提示或其他无关初始化请求主动联网。
            if (action == null) return initialized
            if (!invoked) { invoked = true; state = invoke(action); continue }
        }
        state.optJSONObject("result")?.let { return it }
        if (pending.isEmpty()) { delay(30); state = poll() }
        else {
            val request = pending.removeFirst()
            val response = try { network(request) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            state = reply(request.getInt("id"), response)
        }
    }
}
