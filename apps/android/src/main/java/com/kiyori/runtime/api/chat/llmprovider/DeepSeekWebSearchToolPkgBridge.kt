package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal object ToolPkgDeepSeekWebSearchBridgePolicy {
    private val SEARCH_REQUEST_FIELDS =
        setOf(
            "query",
            "count",
            "need_content",
            "ori_question",
            "localization",
        )

    fun ownsBridge(boundToolPkgContainerName: String?): Boolean =
        boundToolPkgContainerName == DeepSeekWebSearchContract.TOOLPKG_ID

    fun requireAuthorizedCaller(
        boundToolPkgContainerName: String?,
        callId: String,
        isExecutionCallActive: (String) -> Boolean,
    ): String {
        if (!ownsBridge(boundToolPkgContainerName)) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
                message = "DeepSeek Search is only available to its bound ToolPkg container.",
            )
        }
        val normalizedCallId = callId.trim()
        if (normalizedCallId.isEmpty() || !isExecutionCallActive(normalizedCallId)) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
                message = "DeepSeek Search requires an active bound ToolPkg execution call.",
            )
        }
        return normalizedCallId
    }

    fun requireSettingsUiCaller(
        boundToolPkgContainerName: String?,
        callId: String,
        isExecutionCallActive: (String) -> Boolean,
        resolveExecutionRuntimeKind: (String) -> String?,
    ): String {
        val normalizedCallId =
            requireAuthorizedCaller(
                boundToolPkgContainerName = boundToolPkgContainerName,
                callId = callId,
                isExecutionCallActive = isExecutionCallActive,
            )
        val runtimeKind =
            resolveExecutionRuntimeKind(normalizedCallId)
                ?.trim()
                ?.lowercase()
        if (runtimeKind != "ui") {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
                message =
                    "DeepSeek Search settings actions are only available from the " +
                        "plugin settings UI.",
            )
        }
        return normalizedCallId
    }

    fun parseSearchRequest(
        requestId: String,
        requestJson: String,
    ): DeepSeekWebSearchRequest {
        val parsed =
            runCatching { JSONTokener(requestJson.trim()).nextValue() }.getOrElse { error ->
                throw deepSeekWebSearchInvalidArgument(
                    field = "request",
                    reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                    message = "DeepSeek Search request must be a JSON object.",
                    cause = error,
                )
            }
        val requestObject =
            parsed as? JSONObject
                ?: throw deepSeekWebSearchInvalidArgument(
                    field = "request",
                    reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                    message = "DeepSeek Search request must be a JSON object.",
                )
        val keys = requestObject.keys().asSequence().toSet()
        val unsupportedFields = keys - SEARCH_REQUEST_FIELDS
        if (unsupportedFields.isNotEmpty()) {
            throw deepSeekWebSearchInvalidArgument(
                field = "request",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message =
                    "DeepSeek Search request contains unsupported fields: " +
                        unsupportedFields.sorted().joinToString(", "),
            )
        }
        if (!requestObject.has("query") || requestObject.isNull("query")) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.MISSING,
                message = "DeepSeek Search request query is required.",
            )
        }
        val rawQuery =
            requestObject.opt("query") as? String
                ?: throw deepSeekWebSearchInvalidArgument(
                    field = "query",
                    reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                    message = "DeepSeek Search request query must be a string.",
                )
        val query = DeepSeekWebSearchPolicy.normalizeQuery(rawQuery)
        val count =
            if (!requestObject.has("count") || requestObject.isNull("count")) {
                null
            } else {
                val parsedCount =
                    requestObject.readIntegralInt(
                        key = "count",
                        field = "count",
                        missingMessage = "DeepSeek Search request count must be an integer.",
                    )
                DeepSeekWebSearchPolicy.validateRequestCount(parsedCount)
                parsedCount
            }
        val needContent =
            if (!requestObject.has("need_content") || requestObject.isNull("need_content")) {
                null
            } else {
                requestObject.opt("need_content") as? Boolean
                    ?: throw deepSeekWebSearchInvalidArgument(
                        field = "need_content",
                        reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                        message = "DeepSeek Search request need_content must be a boolean.",
                    )
            }
        val oriQuestion =
            if (!requestObject.has("ori_question") || requestObject.isNull("ori_question")) {
                null
            } else {
                val rawQuestion =
                    requestObject.opt("ori_question") as? String
                        ?: throw deepSeekWebSearchInvalidArgument(
                            field = "ori_question",
                            reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                            message = "DeepSeek Search request ori_question must be a string.",
                        )
                DeepSeekWebSearchPolicy.normalizeOriQuestion(rawQuestion)
            }
        val localization =
            if (!requestObject.has("localization") || requestObject.isNull("localization")) {
                null
            } else {
                val rawLocalization =
                    requestObject.opt("localization") as? String
                        ?: throw deepSeekWebSearchInvalidArgument(
                            field = "localization",
                            reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                            message = "DeepSeek Search request localization must be a string.",
                        )
                DeepSeekWebSearchPolicy.normalizeLocalization(rawLocalization)
            }
        return DeepSeekWebSearchRequest(
            requestId = requestId,
            query = query,
            count = count,
            needContent = needContent,
            oriQuestion = oriQuestion,
            localization = localization,
        )
    }

    private fun JSONObject.readIntegralInt(
        key: String,
        field: String,
        missingMessage: String,
    ): Int {
        val value = opt(key) as? Number
            ?: throw deepSeekWebSearchInvalidArgument(
                field = field,
                reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                message = "DeepSeek Search request $field must be an integer.",
            )
        val doubleValue = value.toDouble()
        if (!doubleValue.isFinite() || doubleValue != Math.rint(doubleValue) ||
            doubleValue < Int.MIN_VALUE.toDouble() || doubleValue > Int.MAX_VALUE.toDouble()
        ) {
            throw deepSeekWebSearchInvalidArgument(
                field = field,
                reason = DeepSeekWebSearchArgumentReason.INVALID_TYPE,
                message = missingMessage,
            )
        }
        return doubleValue.toInt()
    }
}

internal class DeepSeekWebSearchRequestOwnershipRegistry {
    private data class OwnedRequest(
        val callId: String,
        val lifecycle: DeepSeekWebSearchRequestLifecycle,
        val cancel: (String) -> Unit,
    )

    private val requests = ConcurrentHashMap<String, OwnedRequest>()

    fun register(
        requestId: String,
        callId: String,
        lifecycle: DeepSeekWebSearchRequestLifecycle,
        cancel: (String) -> Unit,
    ) {
        val previous =
            requests.putIfAbsent(
                requestId,
                OwnedRequest(callId = callId, lifecycle = lifecycle, cancel = cancel),
            )
        check(previous == null) { "DeepSeek Search request ID is already active" }
    }

    fun requestCancellation(
        requestId: String,
        reason: String,
        owner: DeepSeekWebSearchCancellationOwner = DeepSeekWebSearchCancellationOwner.TOOLPKG,
    ): Boolean {
        val request = requests[requestId.trim()] ?: return false
        if (!request.lifecycle.requestCancellation(owner = owner, reason = reason)) {
            return false
        }
        request.cancel(reason)
        return true
    }

    fun settle(
        requestId: String,
        proposedOutcome: DeepSeekWebSearchTerminalOutcome,
    ): DeepSeekWebSearchRequestSettlement? {
        val normalizedRequestId = requestId.trim()
        val request = requests[normalizedRequestId] ?: return null
        val settlement = request.lifecycle.settle(proposedOutcome) ?: return null
        requests.remove(normalizedRequestId, request)
        return settlement
    }

    fun requestCancellationForCall(callId: String, reason: String): Int {
        val normalizedCallId = callId.trim()
        val owned =
            requests.entries
                .filter { entry -> entry.value.callId == normalizedCallId }
                .map { entry -> entry.key }
        return owned.count { requestId ->
            requestCancellation(
                requestId = requestId,
                reason = reason,
                owner = DeepSeekWebSearchCancellationOwner.EXECUTION_OWNER,
            )
        }
    }

    fun cancelAll(reason: String): Int {
        val requestIds = requests.keys.toList()
        return requestIds.count { requestId ->
            requestCancellation(
                requestId = requestId,
                reason = reason,
                owner = DeepSeekWebSearchCancellationOwner.BRIDGE,
            )
        }
    }

    fun lifecycle(requestId: String): DeepSeekWebSearchRequestLifecycle? =
        requests[requestId.trim()]?.lifecycle
}

private data class DeepSeekWebSearchOperationResult(
    val json: JSONObject,
    val outcome: DeepSeekWebSearchTerminalOutcome,
)

private fun DeepSeekWebSearchRequestSettlement.applyTo(
    result: DeepSeekWebSearchOperationResult,
    requestId: String,
    lifecycle: DeepSeekWebSearchRequestLifecycle,
): JSONObject =
    if (outcome == DeepSeekWebSearchTerminalOutcome.CANCELLED) {
        cancellationException().toJson(requestId)
    } else {
        result.json.apply {
            if (result.outcome == DeepSeekWebSearchTerminalOutcome.SUCCESS) {
                put("execution_diagnostics", lifecycle.executionDiagnostics().toJson())
            }
        }
    }

internal class ToolPkgDeepSeekWebSearchBridge(
    context: Context,
    private val boundToolPkgContainerName: String?,
    private val isExecutionCallActive: (String) -> Boolean,
    private val resolveExecutionRuntimeKind: (String) -> String?,
    private val bindingResolver: DeepSeekWebSearchBindingResolver =
        DeepSeekWebSearchBindingResolver(context.applicationContext),
    private val gateway: DeepSeekWebSearchGateway = DeepSeekWebSearchGateway(),
    private val requestRegistry: DeepSeekWebSearchRequestOwnershipRegistry =
        DeepSeekWebSearchRequestOwnershipRegistry(),
    private val bridgeScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val openConfigurationAction: () -> Unit = {},
) {
    fun getStatus(
        callId: String,
        deliverResult: (String) -> Unit,
    ) {
        launchLocalOperation(callId, deliverResult) {
            buildStatusEnvelope(bindingResolver.inspect())
        }
    }

    fun validateLocalConfiguration(
        callId: String,
        deliverResult: (String) -> Unit,
    ) {
        launchLocalOperation(callId, deliverResult) {
            val inspection = bindingResolver.inspect()
            JSONObject()
                .put("success", true)
                .put("valid", inspection.localValid)
                .put("status", buildSanitizedStatus(inspection))
        }
    }

    fun openConfiguration(callId: String): String =
        try {
            ToolPkgDeepSeekWebSearchBridgePolicy.requireSettingsUiCaller(
                boundToolPkgContainerName = boundToolPkgContainerName,
                callId = callId,
                isExecutionCallActive = isExecutionCallActive,
                resolveExecutionRuntimeKind = resolveExecutionRuntimeKind,
            )
            openConfigurationAction()
            JSONObject()
                .put("success", true)
                .put("opened", true)
                .toString()
        } catch (error: Throwable) {
            error.toDeepSeekSearchEnvelope(requestId = null).toString()
        }

    fun search(
        callId: String,
        requestJson: String,
        deliverResult: (String) -> Unit,
    ): String {
        val normalizedCallId =
            runCatching {
                ToolPkgDeepSeekWebSearchBridgePolicy.requireAuthorizedCaller(
                    boundToolPkgContainerName = boundToolPkgContainerName,
                    callId = callId,
                    isExecutionCallActive = isExecutionCallActive,
                )
            }.getOrElse { error ->
                return error.toDeepSeekSearchEnvelope(requestId = null).toString()
            }
        val requestId = nextRequestId("dss")
        val lifecycle = DeepSeekWebSearchRequestLifecycle(requestId)
        val request =
            runCatching {
                ToolPkgDeepSeekWebSearchBridgePolicy.parseSearchRequest(
                    requestId = requestId,
                    requestJson = requestJson,
                )
            }.getOrElse { error ->
                return error.toDeepSeekSearchEnvelope(requestId = requestId).toString()
            }
        lateinit var job: Job
        job =
            bridgeScope.launch(start = CoroutineStart.LAZY) {
                val operationResult =
                    try {
                        val binding = bindingResolver.resolve()
                        val effectiveRequest =
                            DeepSeekWebSearchPolicy.compileEffectiveRequest(
                                binding = binding,
                                request = request,
                            )
                        val execution =
                            gateway.execute(
                                binding = binding,
                                request = effectiveRequest,
                                lifecycle = lifecycle,
                            )
                        DeepSeekWebSearchOperationResult(
                            json = execution.result.toJson(),
                            outcome = DeepSeekWebSearchTerminalOutcome.SUCCESS,
                        )
                    } catch (error: Throwable) {
                        DeepSeekWebSearchOperationResult(
                            json = error.toDeepSeekSearchEnvelope(requestId, lifecycle),
                            outcome = error.deepSeekSearchTerminalOutcome(),
                        )
                    }
                val callbackEligible = isExecutionCallActive(normalizedCallId)
                if (callbackEligible) {
                    lifecycle.markPhase(DeepSeekWebSearchRequestPhase.DELIVERING_CALLBACK)
                }
                val settlement =
                    requestRegistry.settle(
                        requestId = requestId,
                        proposedOutcome = operationResult.outcome,
                    )
                if (
                    settlement != null &&
                        callbackEligible &&
                        isExecutionCallActive(normalizedCallId)
                ) {
                    deliverResult(
                        settlement
                            .applyTo(operationResult, requestId, lifecycle)
                            .toString(),
                    )
                }
            }
        requestRegistry.register(
            requestId = requestId,
            callId = normalizedCallId,
            lifecycle = lifecycle,
            cancel = { reason ->
                gateway.cancelTransport(requestId)
                job.cancel(CancellationException(reason))
            },
        )
        if (!isExecutionCallActive(normalizedCallId)) {
            requestRegistry.requestCancellationForCall(
                callId = normalizedCallId,
                reason = "DeepSeek Search execution call ended before request dispatch.",
            )
            requestRegistry.settle(
                requestId = requestId,
                proposedOutcome = DeepSeekWebSearchTerminalOutcome.CANCELLED,
            )
            return DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.REQUEST_CANCELLED,
                message = "DeepSeek Search execution call ended before request dispatch.",
                submissionState = DeepSeekWebSearchSubmissionState.NOT_SENT.wireValue,
            ).toJson(requestId).toString()
        }
        job.start()
        return buildStartedEnvelope(requestId).toString()
    }

    fun cancel(
        callId: String,
        requestId: String,
    ): String {
        return try {
            ToolPkgDeepSeekWebSearchBridgePolicy.requireAuthorizedCaller(
                boundToolPkgContainerName = boundToolPkgContainerName,
                callId = callId,
                isExecutionCallActive = isExecutionCallActive,
            )
            val normalizedRequestId = requestId.trim()
            if (normalizedRequestId.isEmpty()) {
                throw deepSeekWebSearchInvalidArgument(
                    field = "request_id",
                    reason = DeepSeekWebSearchArgumentReason.MISSING,
                    message = "DeepSeek Search request ID must not be blank.",
                )
            }
            val cancelled =
                requestRegistry.requestCancellation(
                    requestId = normalizedRequestId,
                    reason = "DeepSeek Search request was cancelled by its ToolPkg.",
                )
            JSONObject()
                .put("success", true)
                .put("request_id", normalizedRequestId)
                .put("cancelled", cancelled)
                .toString()
        } catch (error: Throwable) {
            error.toDeepSeekSearchEnvelope(requestId.trim().ifEmpty { null }).toString()
        }
    }

    fun cancelForCall(callId: String, reason: String): Int =
        requestRegistry.requestCancellationForCall(callId = callId, reason = reason)

    fun close(reason: String) {
        requestRegistry.cancelAll(reason)
        bridgeScope.cancel(reason)
    }

    private fun launchLocalOperation(
        callId: String,
        deliverResult: (String) -> Unit,
        operation: suspend () -> JSONObject,
    ) {
        val normalizedCallId =
            runCatching {
                ToolPkgDeepSeekWebSearchBridgePolicy.requireAuthorizedCaller(
                    boundToolPkgContainerName = boundToolPkgContainerName,
                    callId = callId,
                    isExecutionCallActive = isExecutionCallActive,
                )
            }.getOrElse { error ->
                deliverResult(error.toDeepSeekSearchEnvelope(requestId = null).toString())
                return
            }
        bridgeScope.launch {
            val resultJson =
                try {
                    operation()
                } catch (error: Throwable) {
                    error.toDeepSeekSearchEnvelope(requestId = null)
                }
            if (isExecutionCallActive(normalizedCallId)) {
                deliverResult(resultJson.toString())
            }
        }
    }

    private fun buildStatusEnvelope(
        inspection: DeepSeekWebSearchBindingInspection,
    ): JSONObject =
        JSONObject()
            .put("success", true)
            .put("status", buildSanitizedStatus(inspection))

    private fun buildSanitizedStatus(
        inspection: DeepSeekWebSearchBindingInspection,
    ): JSONObject =
        JSONObject()
            .put("toolpkg_id", DeepSeekWebSearchContract.TOOLPKG_ID)
            .put("tool_name", DeepSeekWebSearchContract.TOOL_NAME)
            .put("local_valid", inspection.localValid)
            .put(
                "endpoint_host",
                inspection.endpointHost
                    ?: runCatching { URI(DeepSeekWebSearchContract.ENDPOINT).host }.getOrNull()
                    ?: JSONObject.NULL,
            )
            .put("default_count", inspection.defaultCount ?: JSONObject.NULL)
            .put("need_content", inspection.needContent ?: JSONObject.NULL)
            .put("timeout_seconds", inspection.timeoutSeconds ?: JSONObject.NULL)
            .put("api_key_configured", inspection.apiKeyConfigured)
            .put("api_key_revision", inspection.apiKeyRevision ?: JSONObject.NULL)
            .put("chat_provider_independent", true)
            .put(
                "readiness",
                JSONObject().apply {
                    inspection.readiness.forEach { (name, readinessCheck) ->
                        put(
                            name,
                            JSONObject()
                                .put("state", readinessCheck.state)
                                .put("error_code", readinessCheck.errorCode ?: JSONObject.NULL)
                                .put("message", readinessCheck.message ?: JSONObject.NULL),
                        )
                    }
                },
            )

    private fun buildStartedEnvelope(requestId: String): JSONObject =
        JSONObject()
            .put("success", true)
            .put("request_id", requestId)

    private fun nextRequestId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "")}"
}

private fun Throwable.deepSeekSearchTerminalOutcome(): DeepSeekWebSearchTerminalOutcome =
    if (
        this is CancellationException ||
            (
                this is DeepSeekWebSearchException &&
                    code == DeepSeekWebSearchErrorCode.REQUEST_CANCELLED
            )
    ) {
        DeepSeekWebSearchTerminalOutcome.CANCELLED
    } else {
        DeepSeekWebSearchTerminalOutcome.FAILURE
    }

private fun Throwable.toDeepSeekSearchEnvelope(
    requestId: String?,
    lifecycle: DeepSeekWebSearchRequestLifecycle? = null,
): JSONObject =
    when (this) {
        is DeepSeekWebSearchException -> toJson(requestId)
        is CancellationException -> {
            val snapshot = lifecycle?.snapshot()
            DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.REQUEST_CANCELLED,
                message = "DeepSeek Search request was cancelled.",
                attempts = snapshot?.attempts ?: 0,
                retryWaitMs = snapshot?.retryWaitMs,
                phase = snapshot?.phase?.wireValue,
                cancelOwner = snapshot?.cancelOwner,
                submissionState = snapshot?.submissionState?.wireValue,
                elapsedMs = snapshot?.elapsedMs,
                configuredTimeoutMs = snapshot?.configuredTimeoutMs,
                providerRequestId = snapshot?.providerRequestId,
                cause = this,
            ).toJson(requestId)
        }
        else ->
            DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.INTERNAL_ERROR,
                message = "DeepSeek Search host operation failed.",
                attempts = lifecycle?.snapshot()?.attempts ?: 0,
                retryWaitMs = lifecycle?.snapshot()?.retryWaitMs,
                phase = lifecycle?.snapshot()?.phase?.wireValue,
                submissionState = lifecycle?.snapshot()?.submissionState?.wireValue,
                elapsedMs = lifecycle?.snapshot()?.elapsedMs,
                providerRequestId = lifecycle?.snapshot()?.providerRequestId,
                cause = this,
            ).toJson(requestId)
    }
