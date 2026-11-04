package com.kiyori.data.imagegeneration

import org.json.JSONObject

/** Native 数值协议的唯一允许清单；绝不接收 stderr、模型路径或任意字符串。 */
internal class LocalImageEngineDiagnostic private constructor(data: Map<String, Long>) {
    val values: Map<String, Long> = java.util.Collections.unmodifiableMap(data.toMap())
    init {
        val allowed = ranges(values.getValue("operation"))
        require(values.keys == allowed.keys && values.all { (name, value) -> value in allowed.getValue(name) })
        // QNN仅公开低16位错误码；process_exit为Java进程的独立整数状态。
        require(values.getValue("operation") in setOf(15L, 27L, 28L, 29L) || values.getValue("status") <= 0xffffL) { "ANIMA_LOCAL_DIAGNOSTIC_INVALID" }
    }
    val operation get() = operations.getValue(values.getValue("operation").toInt())
    val component get() = components.getValue(values.getValue("component").toInt())
    val graph get() = values.getValue("graph")
    val state get() = values.getValue("state")
    fun json() = JSONObject().also { json -> values.forEach { (name, value) -> json.put(name, value) } }

    companion object {
        val operations = mapOf(1 to "runtime_init", 2 to "backend_init", 3 to "device_create", 4 to "profile_init",
            5 to "op_packages", 6 to "model_map", 7 to "binary_info", 8 to "context_create", 9 to "graph_retrieve",
            10 to "performance_mode", 11 to "io_allocate", 12 to "shape_check", 13 to "graph_execute", 14 to "model_release",
            15 to "process_exit", 16 to "graph_switch_policy", 17 to "mapped_page_reclaim", 18 to "tensor_finite",
            19 to "flexible_load", 20 to "flexible_execute", 21 to "flexible_release", 22 to "flexible_attention", 23 to "flexible_cache_hit",
            24 to "flexible_io_validation", 25 to "flexible_cache_budget", 26 to "flexible_cache_resident",
            27 to "flexible_attention_open", 28 to "flexible_attention_execute", 29 to "flexible_attention_close")
        val components = mapOf(0 to "unknown", 1 to "text_encoder", 2 to "dit_part1", 3 to "dit_part2", 4 to "vae_decoder")
        val failureCodes = setOf("ANIMA_QNN_MODEL_MAP_FAILED", "ANIMA_QNN_RUNTIME_API_MISSING",
            "ANIMA_QNN_BINARY_INFO_FAILED", "ANIMA_QNN_METADATA_INVALID", "ANIMA_QNN_CONTEXT_CREATE_FAILED",
            "ANIMA_QNN_GRAPH_RETRIEVE_FAILED", "ANIMA_QNN_GRAPH_INDEX_INVALID", "ANIMA_QNN_IO_ALLOCATION_FAILED",
            "ANIMA_QNN_GRAPH_EXECUTE_FAILED", "ANIMA_QNN_TENSOR_SHAPE_INVALID", "ANIMA_QNN_INPUT_BINDING_FAILED", "ANIMA_QNN_INITIALIZATION_FAILED",
            "ANIMA_QNN_CONTEXT_POLICY_INVALID", "ANIMA_QNN_PERSISTENT_BINARY_REQUIRED",
            "ANIMA_QNN_GRAPH_SWITCH_UNSUPPORTED", "ANIMA_QNN_CONTEXT_ALLOCATION_FAILED",
            "ANIMA_QNN_NONFINITE_INPUT", "ANIMA_QNN_NONFINITE_OUTPUT",
            "ANIMA_NATIVE_NONFINITE_INPUT", "ANIMA_NATIVE_NONFINITE_OUTPUT") +
            setOf("ANIMA_FLEXIBLE_CACHE_MEMORY_LOW", "ANIMA_FLEXIBLE_CACHE_BUDGET_EXCEEDED",
                "ANIMA_FLEXIBLE_QNN_PERFORMANCE_API_MISSING", "ANIMA_FLEXIBLE_HMX_RPC_BUSY",
                "ANIMA_FLEXIBLE_HMX_OPEN_FAILED", "ANIMA_FLEXIBLE_HMX_EXECUTE_FAILED", "ANIMA_FLEXIBLE_HMX_CLOSE_FAILED")
        private val bounds = mapOf("schema" to 1L..1L, "operation" to 1L..29L, "component" to 0L..4L,
            "graph" to -1L..6L, "state" to 0L..2L, "sampling_step" to 0L..50L, "status" to 0L..0xffff_ffffL,
            "microseconds" to 0L..86_400_000_000L, "bytes" to 0L..(16L * 1024 * 1024 * 1024),
            "rss_bytes" to 0L..(16L * 1024 * 1024 * 1024), "peak_rss_bytes" to 0L..(16L * 1024 * 1024 * 1024))
        private val policyBounds = mapOf("graph_switching" to 1L..1L, "persistent_binary" to 1L..1L,
            "graph_count" to 7L..7L, "read_budget_mb" to 25L..25L, "capability" to 0L..3L,
            "removed_shared_group" to 0L..1L)
        private fun ranges(operation: Long) = when (operation) {
            16L -> bounds + policyBounds
            // 聚合阶段内累计加载/执行字节，可能超过单个映射或进程的 16 GiB 上限。
            in 19L..29L -> bounds + ("bytes" to 0L..(256L * 1024 * 1024 * 1024))
            else -> bounds
        }

        fun parse(json: JSONObject): LocalImageEngineDiagnostic {
            val operation = json.opt("operation")
            require(operation is Int || operation is Long) { "ANIMA_LOCAL_DIAGNOSTIC_INVALID" }
            val values = ranges((operation as Number).toLong()).mapValues { (name, range) ->
                val value = json.opt(name)
                require((value is Int || value is Long) && (value as Number).toLong() in range) { "ANIMA_LOCAL_DIAGNOSTIC_INVALID" }
                (value as Number).toLong()
            }
            return LocalImageEngineDiagnostic(values)
        }

        fun errorCode(message: String): String {
            // 仅解析固定前缀及有界整数；原始消息（可能含私有数据）仍只留下摘要。
            val rpc = Regex("(ANIMA_FLEXIBLE_HMX_(?:OPEN|EXECUTE|CLOSE)_FAILED):(-?[0-9]{1,10})").matchEntire(message)
            val status = rpc?.groupValues?.get(2)?.toLongOrNull()?.takeIf { it in Int.MIN_VALUE.toLong()..0xffff_ffffL }
            if (rpc != null && status != null) return if ((status and 0xffff_ffffL) == 0x80000583L)
                "ANIMA_FLEXIBLE_HMX_RPC_BUSY" else rpc.groupValues[1]
            return when (message) {
            in failureCodes -> message
            "ANIMA_LOCAL_PROCESS_EXITED" -> message
            "Anima UNet part1 failed", "Anima UNet part2 failed", "Anima clip (text encoder) failed",
            "Anima VAE decode failed" -> "ANIMA_QNN_GRAPH_EXECUTE_FAILED"
            "Failed init QNN model: unet_part1", "Failed init QNN model: unet_part2",
            "Failed init QNN model: clip", "Failed init QNN model: vae_decoder" -> "ANIMA_QNN_INITIALIZATION_FAILED"
            "std::bad_alloc", "bad allocation" -> "ANIMA_LOCAL_ALLOCATION_FAILED"
            else -> "ANIMA_LOCAL_INFERENCE_FAILED"
            }
        }

        fun processExit(code: Int) = LocalImageEngineDiagnostic(mapOf("schema" to 1L, "operation" to 15L,
            "component" to 0L, "graph" to -1L, "state" to 2L, "sampling_step" to 0L,
            "status" to (code.toLong() and 0xffff_ffffL), "microseconds" to 0L, "bytes" to 0L,
            "rss_bytes" to 0L, "peak_rss_bytes" to 0L))
    }
}

/** 原始引擎文字仅在此处计算摘要，不放进异常message/cause或诊断正文。 */
internal class LocalImageEngineFailure(message: String) : IllegalStateException(LocalImageEngineDiagnostic.errorCode(message)) {
    val sourceFingerprint: String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
