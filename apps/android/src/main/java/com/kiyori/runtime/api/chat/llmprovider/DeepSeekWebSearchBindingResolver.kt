package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.kiyori.data.preferences.ToolPkgHostEnvironmentRepository
import java.net.URI

internal object DeepSeekWebSearchBindingCompiler {
    fun compilePackageEnvironment(environment: Map<String, String>): DeepSeekWebSearchBinding {
        val endpoint = compileEndpoint(environment)
        val apiKey =
            environment[DeepSeekWebSearchContract.ENV_API_KEY]
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?: throw DeepSeekWebSearchException(
                    code = DeepSeekWebSearchErrorCode.API_KEY_MISSING,
                    message = "DeepSeek Search API key is missing.",
                )
        DeepSeekWebSearchPolicy.validateCredential(apiKey)
        val defaultCount = compileDefaultCount(environment)
        val needContent = compileNeedContent(environment)
        val timeoutSeconds = compileTimeoutSeconds(environment)
        return DeepSeekWebSearchBinding(
            toolPkgId = DeepSeekWebSearchContract.TOOLPKG_ID,
            endpoint = endpoint,
            apiKey = apiKey,
            defaultCount = defaultCount,
            needContent = needContent,
            timeoutSeconds = timeoutSeconds,
        ).also(DeepSeekWebSearchPolicy::validateBinding)
    }

    fun compileEndpoint(environment: Map<String, String>): String =
        DeepSeekWebSearchPolicy.normalizeEndpoint(
            environment[DeepSeekWebSearchContract.ENV_ENDPOINT].orEmpty(),
        )

    fun compileDefaultCount(environment: Map<String, String>): Int {
        val value =
            environment.strictInt(
                DeepSeekWebSearchContract.ENV_DEFAULT_COUNT,
                DeepSeekWebSearchContract.DEFAULT_COUNT.toString(),
            )
        DeepSeekWebSearchPolicy.validateDefaultCount(value)
        return value
    }

    fun compileNeedContent(environment: Map<String, String>): Boolean =
        environment.strictBoolean(
            DeepSeekWebSearchContract.ENV_NEED_CONTENT,
            "false",
        )

    fun compileTimeoutSeconds(environment: Map<String, String>): Int {
        val value =
            environment.strictInt(
                DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS,
                DeepSeekWebSearchContract.DEFAULT_TIMEOUT_SECONDS.toString(),
            )
        DeepSeekWebSearchPolicy.validateTimeoutSeconds(value)
        return value
    }

    private fun Map<String, String>.valueOrDefault(name: String, defaultValue: String): String =
        this[name]?.trim()?.takeIf(String::isNotEmpty) ?: defaultValue

    private fun Map<String, String>.strictInt(name: String, defaultValue: String): Int =
        valueOrDefault(name, defaultValue).toIntOrNull()
            ?: throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID,
                message = "$name must be an integer.",
            )

    private fun Map<String, String>.strictBoolean(name: String, defaultValue: String): Boolean =
        when (valueOrDefault(name, defaultValue).lowercase()) {
            "true" -> true
            "false" -> false
            else ->
                throw DeepSeekWebSearchException(
                    code = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID,
                    message = "$name must be true or false.",
                )
        }
}

internal object DeepSeekWebSearchReadinessEvaluator {
    fun evaluate(environment: Map<String, String>): DeepSeekWebSearchBindingInspection {
        var endpointHost: String? = null
        val endpointCheck =
            readinessCheck {
                val normalized = DeepSeekWebSearchBindingCompiler.compileEndpoint(environment)
                endpointHost = URI(normalized).host
            }

        val apiKeyRaw = environment[DeepSeekWebSearchContract.ENV_API_KEY]?.trim().orEmpty()
        var apiKeyRevision: String? = null
        val credentialCheck =
            if (apiKeyRaw.isEmpty()) {
                DeepSeekWebSearchReadinessCheck(
                    state = "missing",
                    errorCode = DeepSeekWebSearchErrorCode.API_KEY_MISSING.name,
                    message = "DeepSeek Search API key is missing.",
                )
            } else {
                readinessCheck {
                    DeepSeekWebSearchPolicy.validateCredential(apiKeyRaw)
                    apiKeyRevision = deepSeekWebSearchCredentialRevision(apiKeyRaw)
                }
            }

        var defaultCount: Int? = null
        var needContent: Boolean? = null
        val searchOptionsCheck =
            readinessCheck {
                defaultCount = DeepSeekWebSearchBindingCompiler.compileDefaultCount(environment)
                needContent = DeepSeekWebSearchBindingCompiler.compileNeedContent(environment)
            }

        var timeoutSeconds: Int? = null
        val timeoutCheck =
            readinessCheck {
                timeoutSeconds = DeepSeekWebSearchBindingCompiler.compileTimeoutSeconds(environment)
            }

        val checks =
            linkedMapOf(
                "endpoint" to endpointCheck,
                "credential" to credentialCheck,
                "search_options" to searchOptionsCheck,
                "timeout" to timeoutCheck,
            )
        return DeepSeekWebSearchBindingInspection(
            localValid = checks.values.all { check -> check.state == "ready" },
            apiKeyConfigured = apiKeyRaw.isNotEmpty(),
            apiKeyRevision = apiKeyRevision,
            defaultCount = defaultCount,
            needContent = needContent,
            timeoutSeconds = timeoutSeconds,
            readiness = checks,
            endpointHost = endpointHost,
        )
    }

    private inline fun readinessCheck(block: () -> Unit): DeepSeekWebSearchReadinessCheck =
        try {
            block()
            DeepSeekWebSearchReadinessCheck(state = "ready")
        } catch (error: DeepSeekWebSearchException) {
            DeepSeekWebSearchReadinessCheck(
                state = "invalid",
                errorCode = error.code.name,
                message = error.message,
            )
        } catch (_: Exception) {
            DeepSeekWebSearchReadinessCheck(
                state = "invalid",
                errorCode = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID.name,
                message = "DeepSeek Search configuration is invalid.",
            )
        }
}

internal class DeepSeekWebSearchBindingResolver(
    context: Context,
) {
    private val environmentRepository =
        ToolPkgHostEnvironmentRepository.getInstance(context.applicationContext)

    suspend fun inspect(): DeepSeekWebSearchBindingInspection =
        DeepSeekWebSearchReadinessEvaluator.evaluate(readEnvironment())

    suspend fun resolve(): DeepSeekWebSearchBinding {
        val binding =
            DeepSeekWebSearchBindingCompiler.compilePackageEnvironment(readEnvironment())
        DeepSeekWebSearchPolicy.validateBinding(binding)
        return binding
    }

    private fun readEnvironment(): Map<String, String> =
        DeepSeekWebSearchContract.ENVIRONMENT_NAMES.associateWith { name ->
            environmentRepository
                .getValue(DeepSeekWebSearchContract.TOOLPKG_ID, name)
                .orEmpty()
        }
}
