package com.ai.assistance.showerclient

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
import android.view.Surface
import com.ai.assistance.shower.IShowerService
import com.ai.assistance.shower.IShowerSessionV2
import com.ai.assistance.shower.IShowerVideoSink
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ShowerV2Handshake(
    val negotiatedVersion: Int,
    val serverEpoch: Long,
    val serverBuildTag: String,
    val capabilitiesBitmask: Long,
    val session: IShowerSessionV2,
)

data class ShowerV2DisplayInfo(
    val ok: Boolean,
    val sessionHandle: String,
    val displayId: Int,
    val width: Int,
    val height: Int,
    val dpi: Int,
    val serverEpoch: Long,
    val capabilitiesBitmask: Long,
    val wakeLockActive: Boolean,
    val localImeConfigured: Boolean,
    val reasonCode: String? = null,
    val message: String = "",
)

data class ShowerV2ObservePayload(
    val ok: Boolean,
    val snapshotId: String,
    val displayId: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val rotation: Int,
    val geometryRevision: Long,
    val capturedAtUptimeMs: Long,
    val windowId: Int,
    val packageName: String,
    val windowRevision: Long,
    val treeAvailable: Boolean,
    val nodeSummary: String,
    val nodeCount: Int,
    val truncatedNodeCount: Int,
    val imageBase64: String?,
    val reasonCode: String? = null,
    val diagnostic: String = "",
    val pageKey: String = "",
    val screenshotCapturedAtUptimeMs: Long = capturedAtUptimeMs,
    val treeCapturedAtUptimeMs: Long = capturedAtUptimeMs,
    val treeFrameSkewMs: Long = 0L,
    val windowFromCache: Boolean = false,
    val boundsSettled: Boolean = true,
    val evidenceQuality: String = "LIVE",
)

/**
 * Shower V2 客户端封装：
 * - 通过 IShowerService +16 协商版本与能力，旧服务端不可用时返回 null 并由上层明确降级；
 * - 所有大载荷（语义树与静态图）经 ParcelFileDescriptor 管道限流读取并确保关闭 FD；
 * - 严格透传 CancellationException，永不吞取消信号。
 */
class ShowerSessionV2Client {

    companion object {
        private const val TAG = "ShowerSessionV2Client"
        private const val CLIENT_BUILD_TAG = "kiyori-android-v2.1"
        private const val MAX_PIPE_BYTES = 8 * 1024 * 1024
        private val ownerToken: IBinder = Binder()

        @Volatile
        private var cachedHandshake: ShowerV2Handshake? = null

        suspend fun negotiate(context: Context, failed: (String) -> Unit = {}): ShowerV2Handshake? = withContext(Dispatchers.IO) {
            fun unavailable(code: String): ShowerV2Handshake? {
                failed(code)
                return null
            }
            val existing = cachedHandshake
            if (existing != null && existing.session.asBinder().isBinderAlive) {
                return@withContext existing
            }
            cachedHandshake = null

            suspend fun waitForLiveService(timeoutMs: Long): IShowerService? {
                val deadline = android.os.SystemClock.uptimeMillis() + timeoutMs
                while (android.os.SystemClock.uptimeMillis() <= deadline) {
                    val svc = ShowerBinderRegistry.getService()
                    if (svc?.asBinder()?.isBinderAlive == true) {
                        return svc
                    }
                    delay(100)
                }
                return ShowerBinderRegistry.getService()?.takeIf { it.asBinder().isBinderAlive }
            }

            var service: IShowerService? = ShowerBinderRegistry.getService()
            if (service?.asBinder()?.isBinderAlive != true) {
                val started = ShowerServerManager.ensureServerStarted(context.applicationContext)
                if (!started) return@withContext unavailable("SHOWER_START_FAILED")
                service = waitForLiveService(2_500L)
            }
            val liveService = service?.takeIf { it.asBinder().isBinderAlive } ?: return@withContext unavailable("SHOWER_NOT_READY")
            try {
                val bundle = liveService.openSessionV2(
                    2, 2, CLIENT_BUILD_TAG, ShowerServerManager.currentLaunchNonce(), ownerToken,
                ) ?: return@withContext unavailable("V2_HANDSHAKE_REJECTED")
                if (bundle.getBoolean("legacyTransactionMissing")) return@withContext unavailable("V1_ONLY")
                val negotiatedVersion = bundle.getInt("negotiatedVersion", 0)
                val session = IShowerSessionV2.Stub.asInterface(bundle.getBinder("sessionBinder"))
                if (negotiatedVersion != 2 || session == null || !session.asBinder().isBinderAlive) {
                    return@withContext unavailable("V2_HANDSHAKE_INVALID")
                }
                ShowerV2Handshake(
                    negotiatedVersion = negotiatedVersion,
                    serverEpoch = bundle.getLong("serverEpoch", 0L),
                    serverBuildTag = bundle.getString("serverBuildTag").orEmpty(),
                    capabilitiesBitmask = bundle.getLong("capabilitiesBitmask", 0L),
                    session = session,
                ).also { cachedHandshake = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A failed handshake grants no authority to tear down other hosted displays.
                ShowerLog.w(TAG, "Shower V2 negotiation unavailable: ${e.javaClass.simpleName}")
                unavailable("V2_HANDSHAKE_FAILED")
            }
        }

        fun invalidateCache() {
            cachedHandshake = null
        }
    }

    @Volatile
    private var handshake: ShowerV2Handshake? = null

    @Volatile
    var openFailure: String? = null
        private set
    val serverBuildTag: String? get() = handshake?.serverBuildTag

    @Volatile
    var sessionHandle: String? = null
        private set

    @Volatile
    var displayId: Int? = null
        private set

    @Volatile
    var displaySize: Pair<Int, Int>? = null
        private set

    @Volatile
    var serverEpoch: Long = 0L
        private set

    @Volatile
    var boundOwnerKey: String = ""
        private set

    @Volatile
    var localImeConfigured: Boolean = true
        private set

    @Volatile
    var capabilitiesBitmask: Long = 0L
        private set

    private val previewEpochSeq = AtomicLong(0L)
    private val knownControlEpoch = AtomicLong(1L)

    private val binaryLock = Any()
    private val earlyFrames = ArrayDeque<ByteArray>()

    @Volatile
    private var binaryHandler: ((ByteArray) -> Unit)? = null
    @Volatile
    private var binaryHandlerOwner: Any? = null

    /** 为同一存活虚拟屏会话分配全应用唯一单调递增的预览代次，消除平板内嵌与悬浮小窗切换时的低代次拒接。 */
    fun nextPreviewEpoch(): Long = previewEpochSeq.incrementAndGet()

    val lastKnownControlEpoch: Long
        get() = knownControlEpoch.get()

    fun syncControlEpochAtLeast(minEpoch: Long): Long =
        knownControlEpoch.updateAndGet { cur -> maxOf(cur, minEpoch.coerceAtLeast(1L)) }

    private val videoSink = object : IShowerVideoSink.Stub() {
        override fun onVideoFrame(data: ByteArray) {
            val handler: ((ByteArray) -> Unit)?
            synchronized(binaryLock) {
                handler = binaryHandler
                if (handler == null) {
                    if (earlyFrames.size >= 120) earlyFrames.removeFirst()
                    earlyFrames.addLast(data)
                }
            }
            handler?.invoke(data)
        }
    }

    fun isAlive(): Boolean {
        val h = handshake ?: return false
        val id = displayId ?: return false
        return id > 0 && !sessionHandle.isNullOrBlank() && h.session.asBinder().isBinderAlive
    }

    fun setBinaryHandler(handler: ((ByteArray) -> Unit)?) {
        setBinaryHandler(owner = null, handler = handler)
    }

    /** 绑定带所有者的视频帧回调；传 handler = null 且指定 owner 时，仅当当前回调仍属于该 owner 才清除，防止旧视图解绑覆盖新视图。 */
    fun setBinaryHandler(owner: Any?, handler: ((ByteArray) -> Unit)?) {
        val replay: List<ByteArray>
        synchronized(binaryLock) {
            if (handler == null && owner != null && binaryHandlerOwner !== owner) {
                return
            }
            binaryHandler = handler
            binaryHandlerOwner = if (handler != null) owner else null
            replay = if (handler != null && earlyFrames.isNotEmpty()) {
                val list = earlyFrames.toList()
                earlyFrames.clear()
                list
            } else {
                emptyList()
            }
        }
        if (handler != null) {
            replay.forEach { frame ->
                try {
                    handler(frame)
                } catch (_: Exception) {
                }
            }
        }
    }

    suspend fun openDisplay(
        context: Context,
        width: Int,
        height: Int,
        dpi: Int,
        bitrateKbps: Int,
        ownerKey: String,
    ): ShowerV2DisplayInfo? = withContext(Dispatchers.IO) {
        openFailure = null
        val hs = negotiate(context) { openFailure = it } ?: return@withContext null
        handshake = hs
        serverEpoch = hs.serverEpoch
        capabilitiesBitmask = hs.capabilitiesBitmask

        val raw = try {
            hs.session.openDisplay(width, height, dpi, bitrateKbps, ownerKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.e(TAG, "openDisplay failed", e)
            openFailure = "V2_OPEN_UNKNOWN"
            invalidateCache()
            return@withContext null
        }
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: run {
            openFailure = "V2_OPEN_INVALID"
            return@withContext null
        }
        val ok = json.optBoolean("ok", false)
        val handle = json.optString("sessionHandle", "")
        val id = json.optInt("displayId", -1)
        val actualW = json.optInt("width", width)
        val actualH = json.optInt("height", height)
        if (ok && handle.isNotBlank() && id > 0) {
            sessionHandle = handle
            displayId = id
            displaySize = actualW to actualH
            boundOwnerKey = ownerKey
            localImeConfigured = json.optBoolean("localImeConfigured", false)
            serverEpoch = json.optLong("serverEpoch", hs.serverEpoch)
            capabilitiesBitmask = json.optLong("capabilitiesBitmask", hs.capabilitiesBitmask)
            knownControlEpoch.set(1L)
        }
        ShowerV2DisplayInfo(
            ok = ok && handle.isNotBlank() && id > 0,
            sessionHandle = handle,
            displayId = id,
            width = actualW,
            height = actualH,
            dpi = json.optInt("dpi", dpi),
            serverEpoch = serverEpoch,
            capabilitiesBitmask = capabilitiesBitmask,
            wakeLockActive = json.optBoolean("wakeLockActive", false),
            localImeConfigured = json.optBoolean("localImeConfigured", false),
            reasonCode = json.optString("reasonCode").takeIf { it.isNotBlank() },
            message = json.optString("message", ""),
        )
    }

    suspend fun launchAppVerified(
        packageName: String,
        launchMode: String,
        timeoutMs: Long = 6_000L,
    ): JSONObject? = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext null
        val handle = sessionHandle ?: return@withContext null
        val raw = try {
            session.launchAppVerified(handle, packageName, launchMode, timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.e(TAG, "launchAppVerified failed", e)
            return@withContext null
        }
        runCatching { JSONObject(raw) }.getOrNull()
    }

    suspend fun listOwnedWindows(): JSONArray = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext JSONArray()
        val handle = sessionHandle ?: return@withContext JSONArray()
        try {
            JSONArray(session.listOwnedWindows(handle))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONArray()
        }
    }

    // Keep only the latest semantic observation for explicit single-step references.
    // Never retain screenshots or reinterpret an old node id against a new snapshot.
    @Volatile
    var lastObservation: ShowerV2ObservePayload? = null
        private set

    suspend fun observe(
        includeScreenshot: Boolean = true,
        includeTree: Boolean = true,
        maxImageBytes: Int = 4 * 1024 * 1024,
        expectedGeometryRevision: Long = 0L,
        deadlineUptimeMs: Long = 0L,
    ): ShowerV2ObservePayload? = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext null
        val handle = sessionHandle ?: return@withContext null
        lastObservation = null
        val observedEpoch = lastKnownControlEpoch
        val pfd: ParcelFileDescriptor = try {
            session.observe(
                handle,
                includeScreenshot,
                includeTree,
                maxImageBytes,
                expectedGeometryRevision,
                deadlineUptimeMs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.e(TAG, "observe failed", e)
            return@withContext null
        } ?: return@withContext null

        val jsonText = try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_PIPE_BYTES) {
                        return@withContext ShowerV2ObservePayload(
                            ok = false,
                            snapshotId = "",
                            displayId = displayId ?: -1,
                            displayWidth = displaySize?.first ?: 0,
                            displayHeight = displaySize?.second ?: 0,
                            rotation = 0,
                            geometryRevision = 0L,
                            capturedAtUptimeMs = 0L,
                            windowId = -1,
                            packageName = "",
                            windowRevision = 0L,
                            treeAvailable = false,
                            nodeSummary = "",
                            nodeCount = 0,
                            truncatedNodeCount = 0,
                            imageBase64 = null,
                            reasonCode = "PAYLOAD_TOO_LARGE",
                            diagnostic = "Observation pipe exceeded 8 MiB limit",
                        )
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.e(TAG, "Reading observe pipe failed", e)
            return@withContext null
        }

        val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return@withContext null
        val bw = json.optJSONObject("boundWindow")
        val capturedAt = json.optLong("capturedAtUptimeMs", 0L)
        val ok = json.optBoolean("ok", false)
        val observedW = json.optInt("displayWidth", displaySize?.first ?: 0)
        val observedH = json.optInt("displayHeight", displaySize?.second ?: 0)
        if (ok && observedW > 0 && observedH > 0) {
            displaySize = observedW to observedH
        }
        ShowerV2ObservePayload(
            ok = ok,
            snapshotId = json.optString("snapshotId", ""),
            displayId = json.optInt("displayId", displayId ?: -1),
            displayWidth = observedW,
            displayHeight = observedH,
            rotation = json.optInt("rotation", 0),
            geometryRevision = json.optLong("geometryRevision", 1L),
            capturedAtUptimeMs = capturedAt,
            windowId = bw?.optInt("windowId", -1) ?: -1,
            packageName = bw?.optString("packageName", "").orEmpty(),
            windowRevision = bw?.optLong("windowRevision", 1L) ?: 1L,
            treeAvailable = json.optBoolean("treeAvailable", false),
            nodeSummary = json.optString("nodeSummary", ""),
            nodeCount = json.optInt("nodeCount", 0),
            truncatedNodeCount = json.optInt("truncatedNodeCount", 0),
            imageBase64 = json.optString("imageBase64").takeIf { it.isNotBlank() },
            reasonCode = json.optString("reasonCode").takeIf { it.isNotBlank() },
            diagnostic = json.optString("diagnostic", ""),
            pageKey = json.optString("pageKey", ""),
            screenshotCapturedAtUptimeMs = json.optLong("screenshotCapturedAtUptimeMs", capturedAt),
            treeCapturedAtUptimeMs = json.optLong("treeCapturedAtUptimeMs", capturedAt),
            treeFrameSkewMs = json.optLong("treeFrameSkewMs", 0L),
            windowFromCache = json.optBoolean("windowFromCache", false),
            boundsSettled = json.optBoolean("boundsSettled", true),
            evidenceQuality = json.optString("evidenceQuality", "LIVE"),
        ).also {
            if (it.ok && it.displayId == displayId && observedEpoch == lastKnownControlEpoch) {
                lastObservation = it.copy(imageBase64 = null)
            }
        }
    }

    suspend fun queryReceipt(requestId: String): JSONObject? = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext null
        val handle = sessionHandle ?: return@withContext null
        try {
            JSONObject(session.queryReceipt(handle, requestId))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun perform(ticketJson: JSONObject, actionJson: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext null
        val handle = sessionHandle ?: return@withContext null
        val raw = try {
            lastObservation = null
            session.perform(handle, ticketJson.toString(), actionJson.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.e(TAG, "perform failed", e)
            return@withContext null
        }
        val parsed = runCatching { JSONObject(raw) }.getOrNull()
        val returnedEpoch = parsed?.optLong("controlEpoch", -1L) ?: -1L
        if (returnedEpoch > 0L && parsed != null &&
            parsed.optInt("protocolVersion") == 2 && parsed.optString("sessionHandle") == handle &&
            parsed.optInt("boundDisplayId") == displayId &&
            parsed.optString("requestId") == ticketJson.optString("requestId")
        ) {
            syncControlEpochAtLeast(returnedEpoch)
        }
        parsed
    }

    suspend fun revoke(newControlEpoch: Long): JSONObject? = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext null
        val handle = sessionHandle ?: return@withContext null
        try {
            lastObservation = null
            val json = JSONObject(session.revoke(handle, newControlEpoch))
            val bumped = json.optLong("revokedEpoch", -1L)
            if (bumped > 0L) {
                syncControlEpochAtLeast(bumped)
            }
            json
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 显式控制权交接：向服务端申请高于已知代次的新单调控制代次，使所有旧任务在途/延迟动作失效，
     * 并返回服务端权威确认的新代次供新任务或单步短租约使用。
     */
    suspend fun handoverControlEpoch(minEpoch: Long = 1L): Long? {
        val targetEpoch = maxOf(minEpoch.coerceAtLeast(1L), knownControlEpoch.get() + 1L)
        val res = revoke(targetEpoch) ?: return null
        val confirmed = res.optLong("revokedEpoch", -1L)
        if (confirmed <= 0L) return null
        syncControlEpochAtLeast(confirmed)
        return confirmed
    }

    suspend fun attachH264Preview(previewEpoch: Long): Boolean = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext false
        val handle = sessionHandle ?: return@withContext false
        try {
            session.attachPreview(handle, previewEpoch, IShowerSessionV2.PREVIEW_MODE_H264, videoSink.asBinder(), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.w(TAG, "attachH264Preview failed: ${e.message}")
            false
        }
    }

    suspend fun attachNativeMirrorPreview(previewEpoch: Long, surface: Surface): Boolean = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext false
        val handle = sessionHandle ?: return@withContext false
        try {
            session.attachPreview(handle, previewEpoch, IShowerSessionV2.PREVIEW_MODE_NATIVE_MIRROR, null, surface)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.w(TAG, "attachNativeMirrorPreview failed: ${e.message}")
            false
        }
    }

    suspend fun detachPreview(previewEpoch: Long): Boolean = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext false
        val handle = sessionHandle ?: return@withContext false
        try {
            session.detachPreview(handle, previewEpoch)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun moveTaskVerified(taskId: Int, userId: Int, packageName: String, targetDisplayId: Int): JSONObject? =
        withContext(Dispatchers.IO) {
            val session = handshake?.session ?: return@withContext null
            val handle = sessionHandle ?: return@withContext null
            try {
                JSONObject(session.moveTaskVerified(handle, taskId, userId, packageName, targetDisplayId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

    suspend fun injectMultiTouch(event: MotionEvent): Boolean = withContext(Dispatchers.IO) {
        val session = handshake?.session ?: return@withContext false
        val handle = sessionHandle ?: return@withContext false
        try {
            session.injectMultiTouch(handle, event)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun injectBackKey(): Boolean = withContext(Dispatchers.IO) {
        val epoch = handoverControlEpoch() ?: return@withContext false
        val ticket = JSONObject().apply {
            put("requestId", "human_back_${System.nanoTime()}")
            put("ownerKey", boundOwnerKey)
            put("serverEpoch", serverEpoch)
            put("controlEpoch", epoch)
            displayId?.takeIf { it > 0 }?.let { put("expectedDisplayId", it) }
            put("deadlineUptimeMs", android.os.SystemClock.uptimeMillis() + 3_000L)
        }
        val action = JSONObject().apply {
            put("action", "Back")
            put("keyCode", android.view.KeyEvent.KEYCODE_BACK)
        }
        val res = perform(ticket, action) ?: return@withContext false
        val status = res.optString("status")
        status == "ACCEPTED" || status == "EFFECT_OBSERVED"
    }

    suspend fun releaseDisplay(closePolicy: String = "RELEASE_DISPLAY"): Boolean = withContext(Dispatchers.IO) {
        val session = handshake?.session
        val handle = sessionHandle
        sessionHandle = null
        displayId = null
        displaySize = null
        synchronized(binaryLock) {
            binaryHandler = null
            binaryHandlerOwner = null
            earlyFrames.clear()
        }
        if (session == null || handle.isNullOrBlank()) return@withContext true
        try {
            session.releaseDisplay(handle, closePolicy)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
