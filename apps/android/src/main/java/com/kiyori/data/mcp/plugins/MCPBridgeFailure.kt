package com.kiyori.data.mcp.plugins

import org.json.JSONObject

/** 仅撤销连接缓存，不推断工具是否执行，也不授权重发命令。 */
internal fun JSONObject?.invalidatesMcpConnection(serviceName: String): Boolean {
    if (this == null) return true
    if (optBoolean("success", false)) return false
    val error = optJSONObject("error") ?: return false
    val message = error.optString("message", "")
    if (error.opt("code") == -32603) {
        when (error.optJSONObject("data")?.opt("bridgeState")) {
            "INACTIVE", "NOT_READY", "HELPER_STOPPED" -> return true
        }
        // 旧 bridge 没有结构化状态；只识别自身的完整错误，不拿普通工具文本猜服务身份。
        if (message == "Service '$serviceName' is not active" ||
            message == "Service '$serviceName' is not ready" ||
            message == "MCP helper stopped; tool outcome unknown"
        ) return true
    }
    return message.contains("not available") || message.contains("not connected") ||
        message.contains("connection closed") || message.contains("timeout")
}
