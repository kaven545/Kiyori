package com.kiyori.integration.http

import android.content.Context
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.integrations.externalchat.ExternalChatAcceptedResponse
import com.ai.assistance.operit.integrations.externalchat.ExternalChatHealthResponse
import com.ai.assistance.operit.integrations.externalchat.ExternalChatHttpRequest
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResponseMode
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.ai.assistance.operit.integrations.externalchat.ExternalChatStreamEnvelope
import com.kiyori.data.backup.DataMaintenanceInProgressException
import com.kiyori.data.preferences.ExternalHttpApiPreferences
import com.kiyori.integration.externalchat.ExternalChatRequestExecutor
import com.kiyori.integration.externalchat.ExternalChatResponseSanitizer
import com.kiyori.integration.externalchat.ExternalChatStreamingStartResult
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatTrace
import com.kiyori.platform.util.stream.collectRevisionAppliedText
import fi.iki.elonen.NanoHTTPD
import java.io.BufferedWriter
import java.io.FilterInputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ExternalChatHttpServer(
    context: Context,
    private val preferences: ExternalHttpApiPreferences,
    private val serviceScope: CoroutineScope,
    private val allowLanAccess: Boolean = preferences.getAllowLanAccess()
) : NanoHTTPD(if (allowLanAccess) LAN_LISTEN_HOST else LOOPBACK_LISTEN_HOST, preferences.getPort()) {

    private val appContext = context.applicationContext
    private val executor = ExternalChatRequestExecutor(appContext)
    private val webChatBridge = WebChatHttpBridge(appContext, preferences, serviceScope)
    // 使用进程级唯一 owner，防止切端口/切 LAN 重建 HTTP server 时产生多个竞争 store 并误把在途协程标为 interrupted。
    private val asyncJobStore = ExternalChatAsyncJobStore.getSharedInstance(appContext)
    private val callbackClient = OkHttpClient.Builder()
        .applyKiyoriNetworkProxy(KiyoriNetworkModule.AI_SERVICES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
    private val running = AtomicBoolean(false)
    private val pendingCommitFlushRunning = AtomicBoolean(false)

    fun startServer() {
        if (running.get()) {
            return
        }
        start(SOCKET_READ_TIMEOUT, false)
        running.set(true)
        val bindHost = if (allowLanAccess) LAN_LISTEN_HOST else LOOPBACK_LISTEN_HOST
        AppLogger.i(TAG, "External HTTP chat server started on $bindHost:$listeningPort")
        // 进程重启后若有已完成或中断待投递回调的任务，走单飞持久化 outbox 调度重投，绝不重新生成。
        serviceScope.launch(Dispatchers.IO) {
            if (asyncJobStore.hasPendingCommits()) {
                schedulePendingCommitFlush()
            }
            val pending = runCatching { asyncJobStore.pendingRedeliveryJobs(includeFutureScheduled = true) }
                .onFailure { err -> AppLogger.e(TAG, "Failed to inspect pending async callback outbox", err) }
                .getOrDefault(emptyList())
            pending.forEach { record ->
                scheduleOutboxDelivery(record.requestId)
            }
        }
    }

    fun stopServer() {
        if (!running.get()) {
            return
        }
        stop()
        running.set(false)
        AppLogger.i(TAG, "External HTTP chat server stopped")
    }

    override fun serve(session: IHTTPSession): Response {
        return when {
            session.method == Method.OPTIONS -> handleOptions(session)
            session.uri == HEALTH_PATH && session.method == Method.GET -> handleHealth(session)
            session.uri == CHAT_PATH && session.method == Method.POST -> handleChat(session)
            session.uri.startsWith("$ASYNC_JOB_STATUS_PREFIX/") && session.method == Method.GET ->
                handleAsyncJobStatus(session)
            session.uri.startsWith(WEB_API_PREFIX) -> webChatBridge.handleApi(session)
            !session.uri.startsWith(API_PREFIX) -> webChatBridge.serveStatic(session)
            else -> jsonResponse(
                Response.Status.NOT_FOUND,
                ExternalChatResult(
                    success = false,
                    error = "API endpoint not found"
                )
            ).withCors()
        }
    }

    override fun useGzipWhenAccepted(response: Response): Boolean {
        val mimeType = response.mimeType?.lowercase()
        if (mimeType?.startsWith("text/event-stream") == true) {
            return false
        }
        return super.useGzipWhenAccepted(response)
    }

    private fun handleOptions(session: IHTTPSession): Response {
        return newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "").withCors()
    }

    private fun handleHealth(session: IHTTPSession): Response {
        val unauthorized = requireBearerToken(session)
        if (unauthorized != null) {
            return unauthorized
        }

        val config = preferences.getConfigSync()
        return jsonResponse(
            Response.Status.OK,
            ExternalChatHealthResponse(
                enabled = config.enabled,
                serviceRunning = true,
                port = listeningPort,
                versionName = BuildConfig.VERSION_NAME
            )
        ).withCors()
    }

    private fun handleChat(session: IHTTPSession): Response {
        val unauthorized = requireBearerToken(session)
        if (unauthorized != null) {
            return unauthorized
        }

        val requestBodyResult = readRequestBody(session)
        if (requestBodyResult.error != null) {
            return jsonResponse(
                requestBodyResult.status ?: Response.Status.BAD_REQUEST,
                ExternalChatResult(
                    success = false,
                    error = requestBodyResult.error
                )
            ).withCors()
        }

        val rawBody = requestBodyResult.body.orEmpty()
        if (rawBody.isBlank()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                ExternalChatResult(
                    success = false,
                    error = "Request body is empty"
                )
            ).withCors()
        }

        val request = try {
            json.decodeFromString<ExternalChatHttpRequest>(rawBody)
        } catch (e: Exception) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                ExternalChatResult(
                    success = false,
                    error = "Invalid JSON: ${e.message}"
                )
            ).withCors()
        }

        val resolvedRequestId = request.resolvedRequestId()
        val responseMode = request.normalizedResponseMode()
            ?: return jsonResponse(
                Response.Status.BAD_REQUEST,
                ExternalChatResult(
                    requestId = resolvedRequestId,
                    success = false,
                    error = "Invalid parameter: response_mode must be sync/async_callback"
                )
            ).withCors()

        if (request.message.isNullOrBlank()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                ExternalChatResult(
                    requestId = resolvedRequestId,
                    success = false,
                    error = "Missing extra: message"
                )
            ).withCors()
        }

        if (request.stream && responseMode == ExternalChatResponseMode.ASYNC_CALLBACK) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                ExternalChatResult(
                    requestId = resolvedRequestId,
                    success = false,
                    error = "Invalid parameter: stream=true is not compatible with async_callback"
                )
            ).withCors()
        }

        if (request.stream) {
            return sseResponse(request, resolvedRequestId).withCors()
        }

        val callbackUrl = request.callbackUrl?.trim()
        if (responseMode == ExternalChatResponseMode.ASYNC_CALLBACK) {
            if (callbackUrl.isNullOrBlank()) {
                return jsonResponse(
                    Response.Status.BAD_REQUEST,
                    ExternalChatResult(
                        requestId = resolvedRequestId,
                        success = false,
                        error = "Invalid parameter: callback_url is required for async_callback"
                    )
                ).withCors()
            }
            val callbackUri = kotlin.runCatching { java.net.URI(callbackUrl) }.getOrNull()
            if (callbackUri == null || (callbackUri.scheme != "http" && callbackUri.scheme != "https")) {
                return jsonResponse(
                    Response.Status.BAD_REQUEST,
                    ExternalChatResult(
                        requestId = resolvedRequestId,
                        success = false,
                        error = "Invalid parameter: callback_url must be http/https"
                    )
                ).withCors()
            }

            val accepted = try {
                asyncJobStore.tryAccept(resolvedRequestId, callbackUrl)
            } catch (e: AsyncJobCapacityExceededException) {
                return jsonResponse(
                    Response.Status.TOO_MANY_REQUESTS,
                    ExternalChatResult(
                        requestId = resolvedRequestId,
                        success = false,
                        error = e.message ?: "Too many active async jobs"
                    )
                ).withCors()
            } catch (e: AsyncJobStoreCorruptedException) {
                return jsonResponse(
                    Response.Status.SERVICE_UNAVAILABLE,
                    ExternalChatResult(
                        requestId = resolvedRequestId,
                        success = false,
                        error = e.message ?: "Async job store corrupted"
                    )
                ).withCors()
            } catch (e: AsyncJobPersistenceException) {
                return jsonResponse(
                    Response.Status.SERVICE_UNAVAILABLE,
                    ExternalChatResult(
                        requestId = resolvedRequestId,
                        success = false,
                        error = e.message ?: "Unable to persist async job acceptance"
                    )
                ).withCors()
            } catch (e: DataMaintenanceInProgressException) {
                return jsonResponse(
                    Response.Status.SERVICE_UNAVAILABLE,
                    ExternalChatResult(
                        requestId = resolvedRequestId,
                        success = false,
                        error = e.message ?: "Data maintenance in progress"
                    )
                ).withCors()
            }

            when (accepted) {
                is AsyncJobAcceptResult.Duplicate -> {
                    val existing = accepted.existing
                    if (existing.result != null &&
                        existing.callbackStatus != ExternalChatAsyncJobRecord.CALLBACK_DELIVERED &&
                        existing.callbackStatus != ExternalChatAsyncJobRecord.CALLBACK_PERMANENT_FAILED
                    ) {
                        if (existing.callbackStatus == ExternalChatAsyncJobRecord.CALLBACK_FAILED) {
                            runCatching { asyncJobStore.scheduleManualRedelivery(existing.requestId) }
                        }
                        scheduleOutboxDelivery(existing.requestId)
                    }
                    return jsonResponse(
                        Response.Status.ACCEPTED,
                        ExternalChatAcceptedResponse(requestId = resolvedRequestId)
                    ).withCors()
                }
                is AsyncJobAcceptResult.NewlyAccepted -> {
                    val executionRequest = request.toExecutionRequest(resolvedRequestId)
                    serviceScope.launch(Dispatchers.IO) {
                        runCatching { asyncJobStore.markRunning(resolvedRequestId) }
                            .onFailure { AppLogger.w(TAG, "Failed to mark async job running: $resolvedRequestId", it) }
                        val result = try {
                            executor.execute(executionRequest)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            ExternalChatResult(
                                requestId = resolvedRequestId,
                                success = false,
                                error = e.message ?: "Unknown error"
                            )
                        }
                        val persisted = runCatching { asyncJobStore.recordResult(resolvedRequestId, result) }
                            .onFailure { err ->
                                AppLogger.e(
                                    TAG,
                                    "Failed to durably persist async job result for $resolvedRequestId; retained in owner for bounded recovery flush",
                                    err
                                )
                                schedulePendingCommitFlush()
                            }
                            .getOrNull()
                        if (persisted != null) {
                            scheduleOutboxDelivery(resolvedRequestId)
                        }
                    }
                    return jsonResponse(
                        Response.Status.ACCEPTED,
                        ExternalChatAcceptedResponse(requestId = resolvedRequestId)
                    ).withCors()
                }
            }
        }

        val result = runBlocking {
            executor.execute(request.toExecutionRequest(resolvedRequestId))
        }
        return jsonResponse(Response.Status.OK, result).withCors()
    }

    private fun handleAsyncJobStatus(session: IHTTPSession): Response {
        val unauthorized = requireBearerToken(session)
        if (unauthorized != null) {
            return unauthorized
        }
        val requestId = session.uri.removePrefix("$ASYNC_JOB_STATUS_PREFIX/").trim()
        if (requestId.isEmpty() || requestId.contains('/')) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                ExternalChatResult(success = false, error = "Invalid request_id")
            ).withCors()
        }
        val record = try {
            asyncJobStore.getJob(requestId)
        } catch (e: AsyncJobStoreCorruptedException) {
            return jsonResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                ExternalChatResult(requestId = requestId, success = false, error = e.message ?: "Async job store corrupted")
            ).withCors()
        }
            ?: return jsonResponse(
                Response.Status.NOT_FOUND,
                ExternalChatResult(requestId = requestId, success = false, error = "Job not found")
            ).withCors()
        return newFixedLengthResponse(
            Response.Status.OK,
            JSON_MIME_TYPE,
            json.encodeToString(record)
        ).withCors()
    }

    private fun sseResponse(request: ExternalChatHttpRequest, resolvedRequestId: String): Response {
        val pipeInput = PipedInputStream(SSE_PIPE_BUFFER_SIZE)
        val pipeOutput = PipedOutputStream(pipeInput)
        val streamingSessionRef =
            AtomicReference<com.kiyori.integration.externalchat.ExternalChatStreamingSession?>(
                null
            )
        val terminalDelivered = AtomicBoolean(false)

        val streamJob: Job =
            serviceScope.launch(Dispatchers.IO) {
                val writer = pipeOutput.bufferedWriter(StandardCharsets.UTF_8)
                try {
                    when (
                        val startResult =
                            executor.startStreaming(request.toExecutionRequest(resolvedRequestId))
                    ) {
                        is ExternalChatStreamingStartResult.Failed -> {
                            writeSseEvent(
                                writer,
                                startResult.result.toStreamEnvelope(
                                    event = STREAM_EVENT_ERROR,
                                    fallbackRequestId = resolvedRequestId
                                )
                            )
                        }

                        is ExternalChatStreamingStartResult.Started -> {
                            val streamSession = startResult.session
                            streamingSessionRef.set(streamSession)
                            writeSseEvent(
                                writer,
                                ExternalChatStreamEnvelope(
                                    event = STREAM_EVENT_START,
                                    requestId = streamSession.requestId,
                                    chatId = streamSession.chatId
                                )
                            )

                            val filteredResponseStream =
                                ExternalChatResponseSanitizer.sanitizeStream(
                                    streamSession.responseStreamSession.responseStream,
                                    request.returnToolStatus
                                )
                            // EXT-03 / EXT-08：用单调剩余超时预算贯穿 SSE 收集与回执终态读取。
                            val (authoritativeResponse, finalState) = kotlinx.coroutines.withTimeout(
                                streamSession.responseStreamSession.remainingTimeoutMs()
                            ) {
                                filteredResponseStream.collect { chunk ->
                                    if (chunk.isEmpty()) {
                                        return@collect
                                    }
                                    writeSseEvent(
                                        writer,
                                        ExternalChatStreamEnvelope(
                                            event = STREAM_EVENT_DELTA,
                                            requestId = streamSession.requestId,
                                            chatId = streamSession.chatId,
                                            delta = chunk
                                        )
                                    )
                                }

                                val streamedAuthoritative =
                                    streamSession.responseStreamSession.responseStream
                                        .collectRevisionAppliedText()
                                val terminal = streamSession.responseStreamSession.awaitTerminalState()
                                val persisted = streamSession.responseStreamSession.awaitFinalAssistantMessage()
                                val resolvedText = persisted?.content?.takeIf { it.isNotBlank() } ?: streamedAuthoritative
                                resolvedText to terminal
                            }

                            val finalResponseText =
                                ExternalChatResponseSanitizer.sanitize(
                                    authoritativeResponse,
                                    request.returnToolStatus
                                )
                            when (finalState) {
                                is InputProcessingState.Error -> {
                                    writeSseEvent(
                                        writer,
                                        ExternalChatStreamEnvelope(
                                            event = STREAM_EVENT_ERROR,
                                            requestId = streamSession.requestId,
                                            chatId = streamSession.chatId,
                                            aiResponse = finalResponseText,
                                            success = false,
                                            error = finalState.message
                                        )
                                    )
                                    terminalDelivered.set(true)
                                }
                                is InputProcessingState.Completed -> {
                                    writeSseEvent(
                                        writer,
                                        ExternalChatStreamEnvelope(
                                            event = STREAM_EVENT_DONE,
                                            requestId = streamSession.requestId,
                                            chatId = streamSession.chatId,
                                            aiResponse = finalResponseText,
                                            success = true
                                        )
                                    )
                                    terminalDelivered.set(true)
                                }
                                else -> {
                                    writeSseEvent(
                                        writer,
                                        ExternalChatStreamEnvelope(
                                            event = STREAM_EVENT_ERROR,
                                            requestId = streamSession.requestId,
                                            chatId = streamSession.chatId,
                                            aiResponse = finalResponseText,
                                            success = false,
                                            error = "Turn ended without completion (${finalState::class.java.simpleName})"
                                        )
                                    )
                                    terminalDelivered.set(true)
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    streamingSessionRef.get()?.responseStreamSession?.cancel()
                    throw e
                } catch (e: IOException) {
                    AppLogger.i(TAG, "SSE client disconnected: requestId=$resolvedRequestId")
                    streamingSessionRef.get()?.responseStreamSession?.cancel()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "SSE stream failed: requestId=$resolvedRequestId", e)
                    val streamSession = streamingSessionRef.get()
                    runCatching {
                        writeSseEvent(
                            writer,
                            ExternalChatStreamEnvelope(
                                event = STREAM_EVENT_ERROR,
                                requestId = streamSession?.requestId ?: resolvedRequestId,
                                chatId = streamSession?.chatId,
                                success = false,
                                error = e.message ?: "Unknown error"
                            )
                        )
                    }
                    streamSession?.responseStreamSession?.cancel()
                } finally {
                    streamingSessionRef.get()?.cleanup()
                    closeSseWriter(writer, "requestId=$resolvedRequestId")
                }
            }

        val responseInput =
            object : FilterInputStream(pipeInput) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        streamJob.cancel()
                        if (!terminalDelivered.get()) {
                            streamingSessionRef.get()?.responseStreamSession?.cancel()
                        }
                        streamingSessionRef.get()?.cleanup()
                    }
                }
            }

        return newChunkedResponse(Response.Status.OK, SSE_MIME_TYPE, responseInput).apply {
            addHeader("Cache-Control", "no-cache")
            addHeader("Connection", "keep-alive")
            addHeader("X-Accel-Buffering", "no")
        }
    }

    private fun requireBearerToken(session: IHTTPSession): Response? {
        val expectedToken = preferences.getBearerToken().trim()
        if (expectedToken.isBlank()) {
            return jsonResponse(
                Response.Status.UNAUTHORIZED,
                ExternalChatResult(
                    success = false,
                    error = "Bearer token not configured"
                )
            ).withCors()
        }

        val authorization = session.headers.entries.firstOrNull {
            it.key.equals("authorization", ignoreCase = true)
        }?.value?.trim().orEmpty()

        val actualToken = if (authorization.startsWith("Bearer ", ignoreCase = true)) {
            authorization.substringAfter(' ').trim()
        } else {
            ""
        }

        return if (ExternalIntegrationSecurity.constantTimeEquals(expectedToken, actualToken)) {
            null
        } else {
            jsonResponse(
                Response.Status.UNAUTHORIZED,
                ExternalChatResult(
                    success = false,
                    error = "Unauthorized"
                )
            ).withCors()
        }
    }

    private fun scheduleOutboxDelivery(requestId: String) {
        if (!asyncJobStore.tryAcquireDeliveryLease(requestId)) {
            return
        }
        serviceScope.launch(Dispatchers.IO) {
            try {
                deliverOutboxJob(requestId)
            } finally {
                asyncJobStore.releaseDeliveryLease(requestId)
            }
        }
    }

    private suspend fun deliverOutboxJob(requestId: String) {
        while (true) {
            val record = runCatching { asyncJobStore.getJob(requestId) }.getOrNull() ?: return
            val result = record.result ?: return
            if (!record.isCallbackPendingOrRetryable) {
                return
            }
            val now = System.currentTimeMillis()
            val waitMs = (record.callbackNextAttemptAtMs ?: now) - now
            if (waitMs > 0L) {
                delay(waitMs)
            }

            val nextAttempt = record.callbackAttempts + 1
            val outcome = postCallbackOnce(
                callbackUrl = record.callbackUrl,
                requestId = record.requestId,
                deliveryId = record.deliveryId,
                attempt = nextAttempt,
                result = result
            )
            if (outcome == null) {
                runCatching {
                    asyncJobStore.recordCallbackOutcome(
                        requestId = requestId,
                        delivered = true,
                        attempts = nextAttempt
                    )
                }.onFailure { err ->
                    AppLogger.e(
                        TAG,
                        "Failed to persist delivered callback state for $requestId; scheduling durable commit recovery",
                        err
                    )
                    schedulePendingCommitFlush()
                }
                return
            }

            val updated = runCatching {
                asyncJobStore.recordCallbackOutcome(
                    requestId = requestId,
                    delivered = false,
                    attempts = nextAttempt,
                    error = outcome.error,
                    retryable = outcome.retryable
                )
            }.onFailure { err ->
                AppLogger.e(
                    TAG,
                    "Failed to persist callback retry state for $requestId; scheduling durable commit recovery",
                    err
                )
                schedulePendingCommitFlush()
            }.getOrNull()

            if (updated == null || !updated.isCallbackPendingOrRetryable) {
                return
            }
        }
    }

    /**
     * Single-flight bounded durability recovery loop (R3-05): flushes uncommitted results/callback
     * states retained by [asyncJobStore] once transient storage/maintenance faults clear, then
     * resumes outbox delivery without re-executing the completed turn.
     */
    private fun schedulePendingCommitFlush() {
        if (!pendingCommitFlushRunning.compareAndSet(false, true)) {
            return
        }
        serviceScope.launch(Dispatchers.IO) {
            try {
                var attempt = 0
                while (asyncJobStore.hasPendingCommits()) {
                    attempt++
                    val delayMs = ExternalChatAsyncJobStore.computeBackoffDelayMs(attempt)
                    delay(delayMs)
                    val flushed = runCatching { asyncJobStore.flushPendingCommits() }
                        .onFailure { err ->
                            AppLogger.w(
                                TAG,
                                "Pending async job commit flush attempt $attempt deferred: ${err.message}"
                            )
                        }
                        .getOrNull()
                    if (flushed != null) {
                        flushed.forEach { id -> scheduleOutboxDelivery(id) }
                    }
                }
            } finally {
                pendingCommitFlushRunning.set(false)
                if (asyncJobStore.hasPendingCommits()) {
                    schedulePendingCommitFlush()
                }
            }
        }
    }

    private data class CallbackAttemptFailure(
        val error: String,
        val retryable: Boolean
    )

    private fun postCallbackOnce(
        callbackUrl: String,
        requestId: String,
        deliveryId: String,
        attempt: Int,
        result: ExternalChatResult
    ): CallbackAttemptFailure? {
        return try {
            val requestBody = json.encodeToString(result).toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(callbackUrl)
                .header("X-Kiyori-Request-Id", requestId)
                .header("X-Kiyori-Delivery-Id", deliveryId)
                .header("X-Kiyori-Delivery-Attempt", attempt.toString())
                .post(requestBody)
                .build()

            callbackClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    null
                } else {
                    val code = response.code
                    val retryable = code == 408 || code == 429 || code >= 500
                    AppLogger.w(TAG, "Async callback failed: code=$code retryable=$retryable attempt=$attempt")
                    CallbackAttemptFailure(error = "HTTP $code", retryable = retryable)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Async callback failed: ${e.javaClass.simpleName} attempt=$attempt", e)
            CallbackAttemptFailure(error = e.message ?: e.javaClass.simpleName, retryable = true)
        }
    }

    private fun readRequestBody(session: IHTTPSession): RequestBodyResult {
        return try {
            val rawHeader = session.headers.entries.firstOrNull {
                it.key.equals("content-length", ignoreCase = true)
            }?.value
            val contentLength = ExternalChatRequestBodyReader.parseContentLengthHeader(rawHeader)
                ?: return RequestBodyResult(
                    error = "Missing or invalid Content-Length",
                    status = Response.Status.LENGTH_REQUIRED
                )
            if (contentLength == 0L) {
                AppLogger.d(TAG, "readRequestBody empty body")
                return RequestBodyResult(body = "")
            }

            val charset = resolveRequestCharset(
                session.headers.entries.firstOrNull {
                    it.key.equals("content-type", ignoreCase = true)
                }?.value
            )
            val body = ExternalChatRequestBodyReader.read(
                inputStream = session.inputStream,
                contentLength = contentLength,
                charset = charset,
                maxBytes = ExternalChatRequestBodyReader.DEFAULT_MAX_JSON_BODY_BYTES
            )
            AppLogger.d(
                TAG,
                "readRequestBody declaredBytes=$contentLength charset=${charset.name()} ${ChatTrace.describe(body, byteLength = body.toByteArray(charset).size)}"
            )
            RequestBodyResult(body = body)
        } catch (e: PayloadTooLargeException) {
            RequestBodyResult(
                error = e.message ?: "Request payload too large",
                status = Response.Status.PAYLOAD_TOO_LARGE
            )
        } catch (e: InvalidContentLengthException) {
            RequestBodyResult(
                error = e.message ?: "Invalid Content-Length",
                status = Response.Status.BAD_REQUEST
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to read HTTP request body", e)
            RequestBodyResult(
                error = "Failed to read request body: ${e.message ?: "Unknown error"}",
                status = Response.Status.BAD_REQUEST
            )
        }
    }

    private fun resolveRequestCharset(contentTypeHeader: String?): Charset {
        val charsetName = contentTypeHeader
            ?.split(';')
            ?.asSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim()
            ?.removeSurrounding("\"")
            ?.takeIf { it.isNotBlank() }

        if (charsetName != null) {
            return kotlin.runCatching { Charset.forName(charsetName) }
                .getOrElse {
                    AppLogger.w(
                        TAG,
                        "Unsupported request charset '$charsetName', falling back to UTF-8"
                    )
                    StandardCharsets.UTF_8
                }
        }

        // application/json is defined as UTF-8 by default; keep requests usable
        // even when the caller omits `charset=utf-8`.
        return StandardCharsets.UTF_8
    }

    private fun jsonResponse(status: Response.Status, body: ExternalChatResult): Response {
        return newFixedLengthResponse(status, JSON_MIME_TYPE, json.encodeToString(body))
    }

    private fun jsonResponse(status: Response.Status, body: ExternalChatAcceptedResponse): Response {
        return newFixedLengthResponse(status, JSON_MIME_TYPE, json.encodeToString(body))
    }

    private fun jsonResponse(status: Response.Status, body: ExternalChatHealthResponse): Response {
        return newFixedLengthResponse(status, JSON_MIME_TYPE, json.encodeToString(body))
    }

    private fun writeSseEvent(writer: BufferedWriter, payload: ExternalChatStreamEnvelope) {
        val serialized = json.encodeToString(payload)
        writer.write("event: ")
        writer.write(payload.event)
        writer.newLine()
        serialized.lineSequence().forEach { line ->
            writer.write("data: ")
            writer.write(line)
            writer.newLine()
        }
        writer.newLine()
        writer.flush()
    }

    private fun ExternalChatResult.toStreamEnvelope(
        event: String,
        fallbackRequestId: String
    ): ExternalChatStreamEnvelope {
        return ExternalChatStreamEnvelope(
            event = event,
            requestId = requestId ?: fallbackRequestId,
            chatId = chatId,
            aiResponse = aiResponse,
            success = success,
            error = error
        )
    }

    private fun Response.withCors(): Response {
        addHeader("Access-Control-Allow-Origin", "*")
        addHeader("Access-Control-Allow-Methods", "GET, POST, PATCH, DELETE, OPTIONS")
        addHeader("Access-Control-Allow-Headers", "Authorization, Content-Type, Accept")
        addHeader("Access-Control-Max-Age", "3600")
        return this
    }

    companion object {
        private const val TAG = "ExternalChatHttpServer"
        private const val LOOPBACK_LISTEN_HOST = "127.0.0.1"
        private const val LAN_LISTEN_HOST = "0.0.0.0"
        private const val API_PREFIX = "/api"
        private const val CHAT_PATH = "/api/external-chat"
        private const val ASYNC_JOB_STATUS_PREFIX = "/api/external-chat/jobs"
        private const val HEALTH_PATH = "/api/health"
        private const val WEB_API_PREFIX = "/api/web/"
        private const val JSON_MIME_TYPE = "application/json; charset=utf-8"
        private const val SSE_MIME_TYPE = "text/event-stream; charset=utf-8"
        private const val SSE_PIPE_BUFFER_SIZE = 64 * 1024
        private const val STREAM_EVENT_START = "start"
        private const val STREAM_EVENT_DELTA = "delta"
        private const val STREAM_EVENT_DONE = "done"
        private const val STREAM_EVENT_ERROR = "error"
        private val JSON_MEDIA_TYPE = JSON_MIME_TYPE.toMediaType()
        private val json = Json {
            ignoreUnknownKeys = true
        }
    }
}

private data class RequestBodyResult(
    val body: String? = null,
    val error: String? = null,
    val status: NanoHTTPD.Response.Status? = null
)
