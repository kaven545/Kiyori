package com.kiyori.data.anima

import java.security.MessageDigest

/** 只允许源码中的固定原因进入日志；未知异常仅留摘要，不能泄漏 prompt/URI/路径。 */
internal data class AnimaFailure(val code: String, val reason: String, val type: String, val fingerprint: String) {
    companion object {
        val codePattern = Regex("ANIMA_[A-Z0-9_]{1,80}")
        val nativeReasons = setOf(
            "ANIMA_FLOAT_BOUNDARY_INVALID",
            "ANIMA_JNI_INPUT_FAILED",
            "ANIMA_JNI_OUTPUT_ALLOCATION_FAILED",
            "ANIMA_JNI_PATH_FAILED",
            "ANIMA_MODEL_PATH_INVALID",
            "ANIMA_NEGATIVE_TOKEN",
            "ANIMA_NEURON_NO_DEVICE",
            "ANIMA_OBSERVER_FAILED",
            "ANIMA_OBSERVER_INVALID",
            "ANIMA_OBSERVER_REQUIRED",
            "ANIMA_TASK_ALREADY_USED",
            "ANIMA_TASK_BUSY",
            "ANIMA_TASK_NOT_FOUND",
            "ANIMA_TASK_RELEASE_INVALID",
            "ANIMA_TOKEN_BOUNDARY_INVALID",
            "Anima block compiled assets exceed memory boundary",
            "Anima block host weight extent mismatch",
            "Anima block host weight open failed",
            "Anima compiled asset truncated",
            "Anima outer weight extent mismatch",
            "Anima outer weight open failed",
            "Anima package asset is not a regular owned file",
            "Anima package asset link rejected",
            "Anima package asset size mismatch",
            "Anima package block exceeds fixed 2B structure",
            "Anima package raw weight truncated",
            "Anima package requires little-endian host",
            "Anima package root must be an absolute directory",
            "CPU graph forward failed",
            "CPU graph host input allocation failed",
            "CPU graph host input copy failed",
            "CPU graph host output copy failed",
            "CPU graph load failed",
            "CPU graph named input missing",
            "CPU graph named inputs mismatch",
            "CPU graph named output mismatch",
            "CPU graph requires CPU implementation",
            "CPU graph session creation failed",
            "CPU graph session resize failed",
            "CPU graph tensor must be FP32",
            "CPU graph tensor shape mismatch",
            "DiT latent shape mismatch",
            "DiT outer weight shape mismatch",
            "DiT output aliases input",
            "DiT output aliases weight",
            "DiT prepared shape mismatch",
            "Flow output aliases input",
            "Flow recipe requires exactly 8 or 12 steps",
            "Flow velocity/latent shape mismatch",
            "MNN Qwen CPU forward failed",
            "MNN Qwen CPU session creation failed",
            "MNN Qwen layer load failed",
            "MNN Qwen must be FP32",
            "MNN Qwen named inputs mismatch",
            "MNN Qwen named output mismatch",
            "MNN Qwen session is not ready after resize",
            "MNN Qwen session must report CPU implementation",
            "MNN Qwen shape mismatch",
            "Neuron RoPE boundary mismatch",
            "Neuron adapter requires one explicit absolute library path",
            "Neuron block branches must execute once in order",
            "Neuron block index exceeds official 2B structure",
            "Neuron branch grid mismatch",
            "Neuron context boundary mismatch",
            "Neuron graph input count mismatch",
            "Neuron graph input mismatch or alias",
            "Neuron graph has low power or unknown preference",
            "Neuron input padding differs from audited boundary",
            "Neuron output padding differs from audited boundary",
            "Neuron returned no device",
            "Neuron returned no device name",
            "Neuron returned no execution",
            "Neuron runtime major must be 8",
            "QK weights differ from explicit profile",
            "Qwen embedding open failed",
            "Qwen embedding row read failed",
            "Qwen final norm read failed",
            "Qwen host input allocation failed",
            "Qwen host input copy failed",
            "Qwen host output copy failed",
            "Qwen host weight size mismatch",
            "T5 EOS required",
            "VAE CPU backend mismatch",
            "VAE CPU session creation failed",
            "VAE boundary shape mismatch",
            "VAE forward failed",
            "VAE input allocation failed",
            "VAE input copy failed",
            "VAE model load failed",
            "VAE named boundary mismatch",
            "VAE output copy failed",
            "VAE requires FP32 boundary",
            "adapter embedding open failed",
            "adapter embedding row read failed",
            "adapter embedding size mismatch",
            "adapter requires terminal EOS weight 1",
            "attention QK/weight shape mismatch",
            "attention RoPE shape mismatch",
            "attention output aliases input",
            "attention outputs alias",
            "backend returned no block session",
            "bad allocation",
            "cannot load explicitly selected Neuron adapter",
            "compiled Neuron graph must be nonempty and bounded",
            "compiled branches differ from explicit profile",
            "engine input shape mismatch",
            "host finish shape mismatch",
            "host output aliases input",
            "host outputs alias",
            "host prepare shape mismatch",
            "host tensor exceeds bound",
            "invalid Anima asset path",
            "invalid Anima asset segment",
            "invalid Anima generation request",
            "invalid Anima package root",
            "invalid CPU graph configuration",
            "invalid CPU graph dimensions",
            "invalid CPU graph input",
            "invalid CPU graph memory estimate",
            "invalid CPU graph model size",
            "invalid CPU graph rank",
            "invalid DiT flow timestep",
            "invalid Flow sigma transition",
            "invalid LayerNorm input/output",
            "invalid Neuron backend configuration",
            "invalid Neuron device count",
            "invalid Neuron device name",
            "invalid Neuron graph location",
            "invalid Qwen MNN memory estimate",
            "invalid Qwen layer file size",
            "invalid Qwen token",
            "invalid Qwen tokens or threads",
            "invalid SiLU input/output",
            "invalid T5 token",
            "invalid T5 weight",
            "invalid VAE configuration",
            "invalid VAE latent input/output",
            "invalid VAE memory estimate",
            "invalid VAE model file",
            "invalid adapter input lengths or threads",
            "invalid attention kind",
            "invalid attention rows",
            "invalid engine step",
            "invalid graph IO contract",
            "invalid graph input size",
            "invalid host dimensions",
            "invalid initial noise",
            "invalid linear output dimensions",
            "invalid loaded host weights",
            "invalid raw graph IO count",
            "invalid raw graph input size",
            "invalid raw graph output size",
            "linear output aliases input",
            "linear shape mismatch",
            "non-finite Anima package host weight",
            "non-finite CPU graph tensor",
            "non-finite DiT tensor",
            "non-finite Flow tensor",
            "non-finite Neuron graph input",
            "non-finite Qwen value",
            "non-finite VAE latent",
            "non-finite VAE output",
            "non-finite adapter source",
            "non-finite adapter weight",
            "non-finite attention host tensor",
            "non-finite engine input",
            "non-finite host tensor",
            "non-finite loaded QK weight",
            "non-finite or unwritten Neuron graph output",
            "non-finite weighted adapter output",
            "raw graph IO count mismatch",
            "raw graph input mismatch",
            "raw graph input/output alias",
            "raw graph output alias",
            "raw graph output mismatch",
            "restore returned incomplete Neuron handles",
            "split attention boundary mismatch",
            "std::bad_alloc",
            "unknown Neuron partition profile",
            "unsupported DiT latent grid",
            "unsupported Flow latent grid",
            "unsupported Qwen token ID",
            "unsupported adapter context length",
            "unsupported adapter token ID",
            "unsupported engine latent grid",
        )
        private val neuron = Regex("([A-Za-z][A-Za-z0-9]{0,40}) failed with Neuron status ([0-9]{1,6})")
        private val boundary = Regex("Neuron boundary (input|output) index=([0-9]{1,3}) expected=([0-9]{1,9}) actual=([0-9]{1,20}) block=(-1|[0-9]{1,2}) graph=(-1|[0-9])")
        private fun safeBoundary(message: String): Boolean {
            val values = boundary.matchEntire(message)?.groupValues ?: return false
            val index = values[2].toInt()
            val expected = values[3].toLong()
            val actual = values[4].toULongOrNull() ?: return false
            val block = values[5].toInt()
            val graph = values[6].toInt()
            return index in 0..127 && expected in 1..268_435_456L && actual != expected.toULong() &&
                ((block == -1 && graph in -1..4) || (block in 0..27 && graph in 0..4))
        }
        private val outputShape = Regex("Neuron output shape index=([0-9]{1,3}) axis=(-1|[0-9]) expected=([0-9]{1,4}) actual=([0-9]{1,10}) graph=(-1|[0-9])")
        private fun safeOutputShape(message: String): Boolean {
            val values = outputShape.matchEntire(message)?.groupValues ?: return false
            val expected = values[3].toLong()
            val actual = values[4].toLong()
            return values[1].toInt() in 0..7 && values[2].toInt() in -1..7 && expected in 1..4096 &&
                actual in 0..4_294_967_295L && actual != expected && values[5].toInt() in -1..4
        }
        private val operations = setOf("getVersion", "getDeviceCount", "getDevice", "getDeviceName", "getPreference", "setPreference", "setBoostHint",
            "restoreFromCompiledNetwork", "getInputPaddedSize", "getOutputPaddedSize", "createExecution",
            "setInput", "setOutput", "compute", "getOutputOperandRank", "getOutputOperandDimensions")

        fun classify(failure: Throwable, phase: String, cancelled: Boolean = false, thermal: Boolean = false): AnimaFailure {
            val chain = generateSequence(failure) { it.cause }.take(5).toList()
            val recognized = chain.firstOrNull { candidate ->
                val message = candidate.message.orEmpty()
                codePattern.matches(message) || message in nativeReasons || safeBoundary(message) || safeOutputShape(message) ||
                    neuron.matchEntire(message)?.groupValues?.get(1) in operations
            } ?: chain.last()
            val message = recognized.message.orEmpty()
            val status = neuron.matchEntire(message)?.takeIf { it.groupValues[1] in operations }
            val code = when {
                thermal -> "ANIMA_THERMAL_LIMIT"
                cancelled || chain.any { it is java.util.concurrent.CancellationException } -> "ANIMA_OPERATION_CANCELLED"
                codePattern.matches(message) -> message
                status != null -> "ANIMA_NEURON_STATUS_${status.groupValues[2]}"
                safeBoundary(message) -> "ANIMA_NEURON_BOUNDARY_MISMATCH"
                safeOutputShape(message) -> "ANIMA_NEURON_OUTPUT_SHAPE_MISMATCH"
                phase == "检查 NPU 运行时" || recognized is LinkageError -> "ANIMA_NEURON_RUNTIME_UNAVAILABLE"
                message in nativeReasons -> "ANIMA_NATIVE_FAILURE"
                else -> "ANIMA_GENERATION_FAILED"
            }
            val reason = when {
                status != null -> "${status.groupValues[1]} / ${status.groupValues[2]}"
                safeBoundary(message) -> message
                safeOutputShape(message) -> message
                message in nativeReasons -> message
                codePattern.matches(message) -> message
                else -> "unknown"
            }
            val fingerprint = (recognized as? com.kiyori.data.imagegeneration.LocalImageEngineFailure)?.sourceFingerprint
                ?: MessageDigest.getInstance("SHA-256").digest(message.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
            val type = recognized.javaClass.simpleName.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_$]{0,79}")) } ?: "Throwable"
            return AnimaFailure(code, reason, type, fingerprint)
        }

        fun safeReason(value: String): Boolean = value == "unknown" || value in nativeReasons || codePattern.matches(value) || safeBoundary(value) || safeOutputShape(value) ||
            value.split(" / ").let { it.size == 2 && it[0] in operations && it[1].matches(Regex("[0-9]{1,6}")) }
    }
}
