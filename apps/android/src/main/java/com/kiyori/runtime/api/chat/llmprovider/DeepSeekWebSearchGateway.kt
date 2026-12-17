package com.kiyori.runtime.api.chat.llmprovider

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject

internal data class DeepSeekWebSearchExecution(
    val result: DeepSeekWebSearchResult,
)

internal class DeepSeekWebSearchGateway(
    private val baseHttpClient: OkHttpClient = SharedHttpClient.instance,
    private val endpoint: String? = null,
    private val retrySleeper: suspend (Long) -> Unit = { waitMs -> delay(waitMs) },
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private data class ActiveCall(
        val call: Call,
        val lifecycle: DeepSeekWebSearchRequestLifecycle,
    )

    private sealed interface AttemptOutcome {
        data class Success(
            val json: JSONObject,
            val providerRequestId: String?,
        ) : AttemptOutcome

        data class HttpFailure(
            val statusCode: Int,
            val failure: DeepSeekWebSearchException,
            val retryAfterMs: Long?,
            val providerRequestId: String?,
        ) : AttemptOutcome
    }

    private val activeCalls = ConcurrentHashMap<String, ActiveCall>()

    suspend fun execute(
        binding: DeepSeekWebSearchBinding,
        request: DeepSeekWebSearchEffectiveRequest,
        lifecycle: DeepSeekWebSearchRequestLifecycle =
            DeepSeekWebSearchRequestLifecycle(request.requestId),
    ): DeepSeekWebSearchExecution {
        DeepSeekWebSearchPolicy.validateBinding(binding)
        DeepSeekWebSearchPolicy.validateEffectiveRequest(request)
        val payload = DeepSeekWebSearchRequestCompiler.compile(binding, request)
        val timeoutMs = TimeUnit.SECONDS.toMillis(binding.timeoutSeconds.toLong())
        lifecycle.configureHttpTimeout(timeoutMs)
        val httpClient =
            baseHttpClient
                .newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .callTimeout(binding.timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .connectTimeout(
                    minOf(binding.timeoutSeconds, MAX_CONNECT_TIMEOUT_SECONDS).toLong(),
                    TimeUnit.SECONDS,
                )
                .readTimeout(binding.timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .writeTimeout(
                    minOf(binding.timeoutSeconds, MAX_WRITE_TIMEOUT_SECONDS).toLong(),
                    TimeUnit.SECONDS,
                )
                .build()
        val requestBody = payload.toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON_MEDIA_TYPE)
        var attempt = 0
        while (attempt < DeepSeekWebSearchContract.MAX_ATTEMPTS) {
            if (lifecycle.isCancellationRequested()) {
                throw cancellationFailure(lifecycle)
            }
            attempt += 1
            lifecycle.markAttemptStarted(attempt)
            val attemptStartedAtNs = nanoTime()
            val outcome =
                try {
                    executeAttempt(
                        httpClient = httpClient,
                        requestBody = requestBody,
                        binding = binding,
                        requestId = request.requestId,
                        lifecycle = lifecycle,
                    )
                } catch (cancelled: CancellationException) {
                    lifecycle.requestCancellation(
                        owner = DeepSeekWebSearchCancellationOwner.COROUTINE,
                        reason =
                            cancelled.message?.trim()?.takeIf(String::isNotEmpty)
                                ?: "DeepSeek Search request was cancelled.",
                    )
                    throw cancelled
                } catch (error: DeepSeekWebSearchException) {
                    lifecycle.recordHttpElapsed(elapsedMillis(attemptStartedAtNs))
                    val snapshot = lifecycle.snapshot()
                    throw error.withAttempts(
                        attempts = attempt,
                        retryWaitMs = snapshot.retryWaitMs,
                        providerRequestId = snapshot.providerRequestId,
                        elapsedMs = snapshot.elapsedMs,
                        phase = snapshot.phase.wireValue,
                        submissionState = snapshot.submissionState.wireValue,
                    )
                } catch (error: Exception) {
                    lifecycle.recordHttpElapsed(elapsedMillis(attemptStartedAtNs))
                    val snapshot = lifecycle.snapshot()
                    throw DeepSeekWebSearchException(
                        code = DeepSeekWebSearchErrorCode.INTERNAL_ERROR,
                        message = "DeepSeek Search host transport failed.",
                        providerRequestId = snapshot.providerRequestId,
                        phase = snapshot.phase.wireValue,
                        submissionState = snapshot.submissionState.wireValue,
                        cause = error,
                    ).withAttempts(
                        attempts = attempt,
                        retryWaitMs = snapshot.retryWaitMs,
                        elapsedMs = snapshot.elapsedMs,
                    )
                }
            lifecycle.recordHttpElapsed(elapsedMillis(attemptStartedAtNs))
            when (outcome) {
                is AttemptOutcome.Success -> {
                    lifecycle.markPhase(DeepSeekWebSearchRequestPhase.PARSING_RESPONSE)
                    val results =
                        try {
                            DeepSeekWebSearchResponseParser.parse(outcome.json, request)
                        } catch (error: DeepSeekWebSearchException) {
                            val snapshot = lifecycle.snapshot()
                            throw error.withAttempts(
                                attempts = attempt,
                                retryWaitMs = snapshot.retryWaitMs,
                                providerRequestId = snapshot.providerRequestId,
                                elapsedMs = snapshot.elapsedMs,
                                phase = snapshot.phase.wireValue,
                                submissionState = snapshot.submissionState.wireValue,
                            )
                        } catch (error: Exception) {
                            val snapshot = lifecycle.snapshot()
                            throw DeepSeekWebSearchResponseParser
                                .schemaFailure(
                                    "response",
                                    "DeepSeek Search returned an invalid response.",
                                ).withAttempts(
                                    attempts = attempt,
                                    retryWaitMs = snapshot.retryWaitMs,
                                    providerRequestId = snapshot.providerRequestId,
                                    elapsedMs = snapshot.elapsedMs,
                                    phase = snapshot.phase.wireValue,
                                    submissionState = snapshot.submissionState.wireValue,
                                )
                        }
                    return DeepSeekWebSearchExecution(
                        DeepSeekWebSearchResult(
                            requestId = request.requestId,
                            query = request.query,
                            count = request.count,
                            needContent = request.needContent,
                            results = results,
                            warnings = emptyList(),
                            executionDiagnostics = lifecycle.executionDiagnostics(),
                        ),
                    )
                }

                is AttemptOutcome.HttpFailure -> {
                    val statusCode = outcome.statusCode
                    val retryable =
                        statusCode == 408 ||
                            statusCode == 429 ||
                            statusCode in 500..599
                    if (retryable && attempt < DeepSeekWebSearchContract.MAX_ATTEMPTS) {
                        val waitMs = retryWaitMillis(outcome.retryAfterMs, attempt)
                        lifecycle.markRetryWait(waitMs)
                        try {
                            retrySleeper(waitMs)
                        } catch (cancelled: CancellationException) {
                            lifecycle.requestCancellation(
                                owner = DeepSeekWebSearchCancellationOwner.COROUTINE,
                                reason =
                                    cancelled.message?.trim()?.takeIf(String::isNotEmpty)
                                        ?: "DeepSeek Search retry wait was cancelled.",
                            )
                            throw cancelled
                        }
                        continue
                    }
                    val snapshot = lifecycle.snapshot()
                    throw outcome.failure.withAttempts(
                        attempts = attempt,
                        retryWaitMs = snapshot.retryWaitMs,
                        providerRequestId = outcome.providerRequestId ?: snapshot.providerRequestId,
                        elapsedMs = snapshot.elapsedMs,
                        phase = snapshot.phase.wireValue,
                        submissionState = snapshot.submissionState.wireValue,
                    )
                }
            }
        }
        throw DeepSeekWebSearchException(
            code = DeepSeekWebSearchErrorCode.HTTP_FAILURE,
            message = "DeepSeek Search failed after bounded retries.",
            attempts = attempt,
            phase = DeepSeekWebSearchRequestPhase.TERMINAL.wireValue,
            submissionState = lifecycle.snapshot().submissionState.wireValue,
        )
    }

    fun cancelTransport(requestId: String): Boolean =
        activeCalls[requestId.trim()]?.let { active ->
            active.call.cancel()
            true
        } ?: false

    private suspend fun executeAttempt(
        httpClient: OkHttpClient,
        requestBody: RequestBody,
        binding: DeepSeekWebSearchBinding,
        requestId: String,
        lifecycle: DeepSeekWebSearchRequestLifecycle,
    ): AttemptOutcome {
        val resolvedEndpoint = endpoint ?: binding.endpoint
        val request =
            Request.Builder()
                .url(resolvedEndpoint)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer ${binding.apiKey}")
                .post(requestBody)
                .build()
        val call = httpClient.newCall(request)
        try {
            return suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { cause ->
                    lifecycle.requestCancellation(
                        owner = DeepSeekWebSearchCancellationOwner.COROUTINE,
                        reason =
                            cause?.message?.trim()?.takeIf(String::isNotEmpty)
                                ?: "DeepSeek Search coroutine was cancelled.",
                    )
                    call.cancel()
                }
                activeCalls[requestId] = ActiveCall(call = call, lifecycle = lifecycle)
                call.enqueue(
                    object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (!continuation.isActive) return
                            continuation.resumeWithException(
                                classifyTransportFailure(e, lifecycle),
                            )
                        }

                        override fun onResponse(call: Call, response: Response) {
                            response.use { closedResponse ->
                                if (!continuation.isActive) return
                                val providerRequestId = providerRequestId(closedResponse)
                                lifecycle.markResponseReceived(providerRequestId)
                                if (!closedResponse.isSuccessful) {
                                    val details =
                                        try {
                                            DeepSeekWebSearchHttpFailurePolicy.parseDetails(
                                                responseBody = readErrorResponseBody(closedResponse),
                                                providerRequestId = providerRequestId,
                                            )
                                        } catch (_: Exception) {
                                            DeepSeekWebSearchHttpFailureDetails(
                                                providerErrorType = null,
                                                providerErrorCode = null,
                                                providerRequestId =
                                                    DeepSeekWebSearchHttpFailurePolicy
                                                        .sanitizeRequestId(providerRequestId),
                                            )
                                        }
                                    val failure =
                                        DeepSeekWebSearchHttpFailurePolicy.exception(
                                            statusCode = closedResponse.code,
                                            details = details,
                                        )
                                    continuation.resume(
                                        AttemptOutcome.HttpFailure(
                                            statusCode = closedResponse.code,
                                            failure = failure,
                                            retryAfterMs =
                                                parseRetryAfterMillis(
                                                    closedResponse.header("Retry-After"),
                                                ),
                                            providerRequestId =
                                                details.providerRequestId ?: providerRequestId,
                                        ),
                                    )
                                    return
                                }
                                try {
                                    val responseText =
                                        readResponseBody(
                                            response = closedResponse,
                                            requestId = lifecycle.requestId,
                                        )
                                    val trimmedBody = responseText.trimStart()
                                    if (trimmedBody.startsWith("<", ignoreCase = true)) {
                                        throw DeepSeekWebSearchResponseParser.schemaFailure(
                                            "response",
                                            "DeepSeek Search endpoint returned HTML instead of JSON; verify that the relay supports /v1/tools/search.",
                                        )
                                    }
                                    val json = JSONObject(responseText)
                                    continuation.resume(
                                        AttemptOutcome.Success(
                                            json = json,
                                            providerRequestId = providerRequestId,
                                        ),
                                    )
                                } catch (exception: Exception) {
                                    if (!continuation.isActive) return
                                    val failure =
                                        when (exception) {
                                            is DeepSeekWebSearchException -> exception
                                            is JSONException ->
                                                DeepSeekWebSearchResponseParser.schemaFailure(
                                                    "response",
                                                    "DeepSeek Search returned invalid JSON.",
                                                )
                                            else ->
                                                DeepSeekWebSearchResponseParser.schemaFailure(
                                                    "response",
                                                    "DeepSeek Search response could not be read.",
                                                )
                                        }
                                    continuation.resumeWithException(failure)
                                }
                            }
                        }
                    },
                )
            }
        } finally {
            val active = activeCalls[requestId]
            if (active != null && active.call === call) {
                activeCalls.remove(requestId, active)
            }
        }
    }

    private fun classifyTransportFailure(
        exception: IOException,
        lifecycle: DeepSeekWebSearchRequestLifecycle,
    ): DeepSeekWebSearchException {
        val snapshot = lifecycle.snapshot()
        val timedOut =
            exception is SocketTimeoutException ||
                (
                    exception is InterruptedIOException &&
                        exception.message.orEmpty().contains("timeout", ignoreCase = true)
                )
        return when {
            timedOut ->
                DeepSeekWebSearchException(
                    code = DeepSeekWebSearchErrorCode.REQUEST_TIMEOUT,
                    message = "DeepSeek Search request timed out.",
                    retryWaitMs = snapshot.retryWaitMs,
                    phase = snapshot.phase.wireValue,
                    submissionState = snapshot.submissionState.wireValue,
                    elapsedMs = snapshot.elapsedMs,
                    configuredTimeoutMs = snapshot.configuredTimeoutMs,
                    providerRequestId = snapshot.providerRequestId,
                    cause = exception,
                )
            lifecycle.isCancellationRequested() ->
                DeepSeekWebSearchException(
                    code = DeepSeekWebSearchErrorCode.REQUEST_CANCELLED,
                    message = "DeepSeek Search request was cancelled.",
                    retryWaitMs = snapshot.retryWaitMs,
                    phase = snapshot.phase.wireValue,
                    cancelOwner = snapshot.cancelOwner,
                    submissionState = snapshot.submissionState.wireValue,
                    elapsedMs = snapshot.elapsedMs,
                    configuredTimeoutMs = snapshot.configuredTimeoutMs,
                    providerRequestId = snapshot.providerRequestId,
                    cause = exception,
                )
            else ->
                DeepSeekWebSearchException(
                    code = DeepSeekWebSearchErrorCode.NETWORK_FAILURE,
                    message = "DeepSeek Search network request failed.",
                    retryWaitMs = snapshot.retryWaitMs,
                    phase = snapshot.phase.wireValue,
                    submissionState = snapshot.submissionState.wireValue,
                    elapsedMs = snapshot.elapsedMs,
                    configuredTimeoutMs = snapshot.configuredTimeoutMs,
                    providerRequestId = snapshot.providerRequestId,
                    cause = exception,
                )
        }
    }

    private fun cancellationFailure(
        lifecycle: DeepSeekWebSearchRequestLifecycle,
    ): DeepSeekWebSearchException {
        val snapshot = lifecycle.snapshot()
        return DeepSeekWebSearchException(
            code = DeepSeekWebSearchErrorCode.REQUEST_CANCELLED,
            message = "DeepSeek Search request was cancelled.",
            attempts = snapshot.attempts,
            retryWaitMs = snapshot.retryWaitMs,
            phase = snapshot.phase.wireValue,
            cancelOwner = snapshot.cancelOwner,
            submissionState = snapshot.submissionState.wireValue,
            elapsedMs = snapshot.elapsedMs,
            configuredTimeoutMs = snapshot.configuredTimeoutMs,
            providerRequestId = snapshot.providerRequestId,
        )
    }

    private fun readResponseBody(response: Response, requestId: String): String {
        val body = response.body
        val declaredLength = body.contentLength()
        if (declaredLength > DeepSeekWebSearchContract.MAX_RESPONSE_BYTES) {
            throw responseTooLarge(requestId)
        }
        val output = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var totalBytes = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                totalBytes += read
                if (totalBytes > DeepSeekWebSearchContract.MAX_RESPONSE_BYTES) {
                    throw responseTooLarge(requestId)
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun readErrorResponseBody(response: Response): String {
        val body = response.body
        val output = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var totalBytes = 0L
            while (totalBytes < DeepSeekWebSearchContract.MAX_ERROR_RESPONSE_BYTES) {
                val maximumRead =
                    minOf(
                        buffer.size.toLong(),
                        DeepSeekWebSearchContract.MAX_ERROR_RESPONSE_BYTES - totalBytes,
                    ).toInt()
                val read = input.read(buffer, 0, maximumRead)
                if (read < 0) break
                totalBytes += read
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun responseTooLarge(requestId: String): DeepSeekWebSearchException =
        DeepSeekWebSearchException(
            code = DeepSeekWebSearchErrorCode.RESPONSE_TOO_LARGE,
            message = "DeepSeek Search response exceeded the 4 MiB limit for $requestId.",
            submissionState = DeepSeekWebSearchSubmissionState.RESPONSE_STARTED.wireValue,
        )

    private fun providerRequestId(response: Response): String? =
        PROVIDER_REQUEST_ID_HEADERS
            .asSequence()
            .mapNotNull { headerName -> response.header(headerName)?.trim() }
            .firstOrNull(String::isNotEmpty)

    private fun parseRetryAfterMillis(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val seconds = value.toLongOrNull()
        if (seconds != null) {
            if (seconds <= 0L) return 0L
            return if (seconds > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else seconds * 1000L
        }
        return try {
            val dateMillis =
                ZonedDateTime
                    .parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
            (dateMillis - nowMs()).coerceAtLeast(0L)
        } catch (_: Exception) {
            null
        }
    }

    private fun retryWaitMillis(retryAfterMs: Long?, failedAttempt: Int): Long {
        val requested =
            retryAfterMs
                ?: (
                    DeepSeekWebSearchContract.DEFAULT_RETRY_BACKOFF_MS *
                        (1L shl (failedAttempt - 1).coerceIn(0, 10))
                )
        return requested.coerceIn(0L, DeepSeekWebSearchContract.MAX_RETRY_AFTER_WAIT_MS)
    }

    private fun elapsedMillis(startedAtNs: Long): Long =
        ((nanoTime() - startedAtNs).coerceAtLeast(0L)) / 1_000_000L

    companion object {
        private const val MAX_CONNECT_TIMEOUT_SECONDS = 30
        private const val MAX_WRITE_TIMEOUT_SECONDS = 60
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val PROVIDER_REQUEST_ID_HEADERS =
            listOf(
                "x-request-id",
                "request-id",
                "x-trace-id",
                "trace-id",
                "cf-ray",
            )
    }
}
