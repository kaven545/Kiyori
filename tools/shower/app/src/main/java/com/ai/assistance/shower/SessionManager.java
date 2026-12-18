package com.ai.assistance.shower;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Base64;
import android.view.MotionEvent;
import android.view.Surface;
import com.ai.assistance.shower.wrappers.ActivityManager;
import com.ai.assistance.shower.wrappers.ServiceManager;
import com.ai.assistance.shower.wrappers.WindowManager;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shower 服务端会话管理器（IShowerSession.Stub）：
 * - 按 ownerUid 与 ownerToken 绑定宿主生命周期，宿主进程崩溃时 DeathRecipient 自动回收全部虚拟屏与 WakeLock；
 * - captureWorker 与 automationWorker 双线程隔离 + 独立无锁 revoke 通道，停止命令绝不被慢截图阻塞；
 * - 每会话有界 128 条 requestId 幂等去重表，执行前二次校验 ownerKey / serverEpoch / controlEpoch / deadline；
 * - 经 ParcelFileDescriptor 管道异步流式交付语义树与静态截图，消除 Binder 1MB 限制。
 */
final class SessionManager extends IShowerSession.Stub {

    static final int PROTOCOL_VERSION = 1;
    static final String SERVER_BUILD_TAG = "kiyori-shower";
    private static final int MAX_RECEIPT_CACHE = 128;

    private static final class CachedReceipt {
        final String payloadDigest;
        final long controlEpoch;
        final String receiptJson;

        CachedReceipt(String payloadDigest, long controlEpoch, String receiptJson) {
            this.payloadDigest = payloadDigest;
            this.controlEpoch = controlEpoch;
            this.receiptJson = receiptJson;
        }
    }

    private static final class HostedSession {
        final String sessionHandle;
        final String ownerKey;
        final int ownerUid;
        final long serverEpoch;
        final DisplayOutputPipeline pipeline;
        final InputController inputController;
        final AutomationImePolicy imePolicy;
        final AtomicLong controlEpoch = new AtomicLong(1L);
        final AtomicLong windowRevision = new AtomicLong(1L);
        final AtomicBoolean inFlightAction = new AtomicBoolean(false);
        final Object inputSerialLock = new Object();
        final LinkedHashMap<String, CachedReceipt> receiptCache = new LinkedHashMap<String, CachedReceipt>(64, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedReceipt> eldest) {
                return size() > MAX_RECEIPT_CACHE;
            }
        };
        volatile String lastVerifiedPackage = "";
        volatile int lastVerifiedWindowId = -1;
        volatile String lastObservedPageKey = "";
        volatile long lastObserveUptimeMs = 0L;
        volatile boolean released = false;

        HostedSession(
                String sessionHandle,
                String ownerKey,
                int ownerUid,
                long serverEpoch,
                DisplayOutputPipeline pipeline,
                InputController inputController
        ) {
            this.sessionHandle = sessionHandle;
            this.ownerKey = ownerKey;
            this.ownerUid = ownerUid;
            this.serverEpoch = serverEpoch;
            this.pipeline = pipeline;
            this.inputController = inputController;
            imePolicy = new AutomationImePolicy(hidden -> ServiceManager.getWindowManager().setDisplayImePolicy(
                    pipeline.displayId, hidden ? WindowManager.DISPLAY_IME_POLICY_HIDE : WindowManager.DISPLAY_IME_POLICY_LOCAL));
        }
    }

    private final Context appContext;
    private final long serverEpoch;
    private final String expectedNonce;
    private final DisplaySemanticEngine semanticEngine;
    private final ExecutorService captureWorker = Executors.newSingleThreadExecutor(r -> new Thread(r, "ShowerCapture"));
    private final ExecutorService automationWorker = Executors.newSingleThreadExecutor(r -> new Thread(r, "ShowerAuto"));
    private final Map<String, HostedSession> sessionsByHandle = new ConcurrentHashMap<>();
    private final Map<Integer, HostedSession> sessionsByDisplayId = new ConcurrentHashMap<>();
    private final Object ownerBindLock = new Object();
    private volatile int boundOwnerUid = -1;
    private IBinder boundOwnerToken;
    private IBinder.DeathRecipient ownerDeathRecipient;
    private final Runnable onClientActive;

    SessionManager(Context appContext, String hostPackageName, long serverEpoch, String expectedNonce, Runnable onClientActive) {
        this.appContext = appContext;
        this.serverEpoch = serverEpoch;
        this.expectedNonce = expectedNonce != null ? expectedNonce : "";
        this.semanticEngine = new DisplaySemanticEngine(hostPackageName);
        this.onClientActive = onClientActive;
    }

    boolean isDisplayLockedBySession(int displayId) {
        return sessionsByDisplayId.containsKey(displayId);
    }

    boolean hasActiveSessions() {
        return !sessionsByHandle.isEmpty();
    }

    Bundle negotiateAndBind(
            int minProtocolVersion,
            int maxProtocolVersion,
            String clientBuildTag,
            String launchNonce,
            IBinder ownerToken
    ) {
        onClientActive.run();
        if (minProtocolVersion > PROTOCOL_VERSION || maxProtocolVersion < PROTOCOL_VERSION) {
            throw new IllegalArgumentException("Unsupported Shower protocol range: " + minProtocolVersion + ".." + maxProtocolVersion);
        }
        if (!expectedNonce.isEmpty() && !expectedNonce.equals(launchNonce)) {
            throw new SecurityException("Shower handshake nonce mismatch");
        }
        int callingUid = Binder.getCallingUid();
        synchronized (ownerBindLock) {
            if (boundOwnerUid != -1 && boundOwnerUid != callingUid && boundOwnerToken != null && boundOwnerToken.isBinderAlive()) {
                throw new SecurityException("Shower session is owned by another UID");
            }
            if (boundOwnerToken != null && ownerDeathRecipient != null) {
                try {
                    boundOwnerToken.unlinkToDeath(ownerDeathRecipient, 0);
                } catch (Throwable ignored) {
                }
            }
            boundOwnerUid = callingUid;
            boundOwnerToken = ownerToken;
            if (ownerToken != null) {
                ownerDeathRecipient = () -> {
                    Main.logToFile("Shower owner process died; releasing all hosted displays", null);
                    releaseAllSessions();
                };
                try {
                    ownerToken.linkToDeath(ownerDeathRecipient, 0);
                } catch (Throwable t) {
                    Main.logToFile("linkToDeath ownerToken failed: " + t.getMessage(), null);
                }
            }
        }

        long caps = computeCapabilitiesBitmask();
        Bundle result = new Bundle();
        result.putInt("negotiatedVersion", PROTOCOL_VERSION);
        result.putLong("serverEpoch", serverEpoch);
        result.putString("serverBuildTag", SERVER_BUILD_TAG);
        result.putLong("capabilitiesBitmask", caps);
        result.putBinder("sessionBinder", this.asBinder());
        Main.logToFile("Shower session negotiated client=" + clientBuildTag + " uid=" + callingUid + " caps=0x" + Long.toHexString(caps), null);
        return result;
    }

    private long computeCapabilitiesBitmask() {
        long mask = CAP_MULTI_TOUCH | CAP_LOCAL_IME | CAP_MOVE_TASK_VERIFIED;
        if (supportsVirtualDisplayBinding()) {
            mask |= CAP_TARGET_VERIFIED;
        }
        if (Build.VERSION.SDK_INT >= 30 && semanticEngine.isAvailable()) {
            mask |= CAP_SEMANTIC_TREE | CAP_NODE_ACTIONS | CAP_NODE_SET_TEXT;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            mask |= CAP_ZERO_JITTER_CAPTURE | CAP_NATIVE_SURFACE_MIRROR | CAP_AUTOMATION_IME;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            mask |= CAP_PER_DISPLAY_WAKELOCK;
        }
        return mask;
    }

    private static boolean supportsVirtualDisplayBinding() {
        try {
            android.view.InputEvent.class.getMethod("setDisplayId", int.class);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void enforceCallerOwner() {
        int callingUid = Binder.getCallingUid();
        int owner = boundOwnerUid;
        if (owner != -1 && callingUid != owner) {
            throw new SecurityException("Caller UID " + callingUid + " does not match bound owner UID " + owner);
        }
    }

    private HostedSession requireSession(String sessionHandle) {
        enforceCallerOwner();
        onClientActive.run();
        if (sessionHandle == null) return null;
        HostedSession s = sessionsByHandle.get(sessionHandle);
        return (s != null && !s.released) ? s : null;
    }

    @Override
    public String openDisplay(int width, int height, int dpi, int bitrateKbps, String ownerKey) {
        enforceCallerOwner();
        onClientActive.run();
        JSONObject out = new JSONObject();
        try {
            DisplayOutputPipeline pipeline = DisplayOutputPipeline.create(appContext, width, height, dpi, bitrateKbps);
            if (pipeline == null) {
                out.put("ok", false);
                out.put("reasonCode", "DISPLAY_CREATE_FAILED");
                out.put("message", "Failed to create privileged virtual display");
                return out.toString();
            }
            InputController inputController = new InputController();
            inputController.setAllowPrimaryDisplay(false);
            inputController.setDisplayBounds(pipeline.width, pipeline.height);
            inputController.setFuzzingEnabled(false); // AI 控屏默认关闭坐标随机扰动，确保像素可复现
            inputController.setDisplayId(pipeline.displayId);

            String handle = "sh_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            HostedSession session = new HostedSession(
                    handle,
                    ownerKey != null ? ownerKey : "owner",
                    Binder.getCallingUid(),
                    serverEpoch,
                    pipeline,
                    inputController
            );
            sessionsByHandle.put(handle, session);
            sessionsByDisplayId.put(pipeline.displayId, session);

            out.put("ok", true);
            out.put("sessionHandle", handle);
            out.put("displayId", pipeline.displayId);
            out.put("width", pipeline.width);
            out.put("height", pipeline.height);
            out.put("dpi", pipeline.dpi);
            out.put("serverEpoch", serverEpoch);
            out.put("capabilitiesBitmask", computeCapabilitiesBitmask());
            out.put("wakeLockActive", pipeline.perDisplayWakeLockActive);
            out.put("localImeConfigured", pipeline.localImeConfigured);
            return out.toString();
        } catch (Throwable t) {
            Main.logToFile("openDisplay failed: " + t.getMessage(), t);
            try {
                out.put("ok", false);
                out.put("reasonCode", "OPEN_DISPLAY_ERROR");
                out.put("message", t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
            } catch (Throwable ignored) {
            }
            return out.toString();
        }
    }

    @Override
    public String launchAppVerified(String sessionHandle, String packageName, String launchMode, long timeoutMs) {
        HostedSession session = requireSession(sessionHandle);
        JSONObject out = new JSONObject();
        try {
            if (session == null) {
                return buildLaunchResultJson("ERROR", false, "SESSION_LOST", "Virtual display session is no longer active", null);
            }
            if (packageName == null || packageName.trim().isEmpty()) {
                return buildLaunchResultJson("ERROR", false, "INVALID_PACKAGE", "Missing target package name", null);
            }
            String pkg = packageName.trim();
            String mode = launchMode != null ? launchMode.trim().toLowerCase() : "resume";
            long boundedTimeout = Math.max(1_000L, Math.min(timeoutMs > 0 ? timeoutMs : 6_000L, 15_000L));

            // current 模式不启动，直接核验当前屏窗口。
            if ("current".equals(mode)) {
                DisplaySemanticEngine.WindowSnapshot existing = findMatchingWindow(session.pipeline.displayId, pkg);
                if (existing != null) {
                    session.lastVerifiedPackage = existing.packageName;
                    session.lastVerifiedWindowId = existing.windowId;
                    session.windowRevision.incrementAndGet();
                    return buildLaunchResultJson("READY", true, null, "当前虚拟屏已运行目标应用", buildBoundWindowJson(session, existing));
                }
                return buildLaunchResultJson("WRONG_TARGET", false, "NO_CURRENT_WINDOW", "当前虚拟屏未运行目标应用 " + pkg, null);
            }

            // resume 模式下若目标已在当前虚拟屏上，直接复用而不重复发启动 Intent。
            if ("resume".equals(mode)) {
                DisplaySemanticEngine.WindowSnapshot alreadyThere = findMatchingWindow(session.pipeline.displayId, pkg);
                if (alreadyThere != null) {
                    session.lastVerifiedPackage = alreadyThere.packageName;
                    session.lastVerifiedWindowId = alreadyThere.windowId;
                    session.pipeline.requestSyncFrame();
                    return buildLaunchResultJson("READY", true, null, "已在虚拟屏接续目标应用", buildBoundWindowJson(session, alreadyThere));
                }
            }

            PackageManager pm = appContext.getPackageManager();
            Intent intent = pm.getLaunchIntentForPackage(pkg);
            if (intent == null) {
                return buildLaunchResultJson("BLOCKED", false, "APP_NOT_LAUNCHABLE", "应用未安装或无启动入口: " + pkg, null);
            }
            int flags = Intent.FLAG_ACTIVITY_NEW_TASK;
            if ("fresh".equals(mode)) {
                flags |= Intent.FLAG_ACTIVITY_CLEAR_TASK;
            }
            intent.setFlags(flags);

            Bundle options = null;
            if (Build.VERSION.SDK_INT >= 26) {
                ActivityOptions ao = ActivityOptions.makeBasic();
                ao.setLaunchDisplayId(session.pipeline.displayId);
                try {
                    Method setWinMode = ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
                    setWinMode.invoke(ao, 1); // WINDOWING_MODE_FULLSCREEN
                } catch (Throwable ignored) {
                }
                options = ao.toBundle();
            }

            ActivityManager am = ServiceManager.getActivityManager();
            int rc = am.startActivity(intent, options);
            if (rc < 0 && intent.getComponent() != null) {
                String component = intent.getComponent().flattenToShortString();
                Process p = Runtime.getRuntime().exec(new String[] {
                        "am", "start",
                        "--display", String.valueOf(session.pipeline.displayId),
                        "-a", Intent.ACTION_MAIN,
                        "-c", Intent.CATEGORY_LAUNCHER,
                        "-f", "0x10000000",
                        "-n", component
                });
                int exit = p.waitFor();
                if (exit != 0) {
                    return buildLaunchResultJson("ERROR", false, "AM_START_FAILED", "启动目标应用失败 (exit=" + exit + ")", null);
                }
            }

            session.pipeline.requestSyncFrame();

            // 有界退避轮询核验目标应用确实出现在该虚拟屏上（80 / 160 / 320 ms 封顶）。
            long deadline = SystemClock.uptimeMillis() + boundedTimeout;
            long[] intervals = new long[] {80L, 160L, 320L};
            int stepIdx = 0;
            boolean semanticAvailable = semanticEngine.isAvailable();

            while (SystemClock.uptimeMillis() < deadline && !session.released) {
                if (semanticAvailable) {
                    DisplaySemanticEngine.WindowSnapshot matched = findMatchingWindow(session.pipeline.displayId, pkg);
                    if (matched != null) {
                        session.lastVerifiedPackage = matched.packageName;
                        session.lastVerifiedWindowId = matched.windowId;
                        session.windowRevision.incrementAndGet();
                        return buildLaunchResultJson("READY", false, null, "目标应用已在虚拟屏就绪", buildBoundWindowJson(session, matched));
                    }
                } else {
                    // 低版本无语义能力时至少等待并校验虚拟屏可捕获有效非空静态图
                    byte[] frame = session.pipeline.captureStillBytes(512 * 1024);
                    if (frame != null && frame.length > 512) {
                        session.lastVerifiedPackage = pkg;
                        session.windowRevision.incrementAndGet();
                        JSONObject bw = new JSONObject();
                        bw.put("displayId", session.pipeline.displayId);
                        bw.put("windowId", 0);
                        bw.put("packageName", pkg);
                        bw.put("geometryRevision", session.pipeline.getGeometryRevision());
                        bw.put("windowRevision", session.windowRevision.get());
                        return buildLaunchResultJson("READY", false, null, "目标应用已在虚拟屏渲染首帧", bw);
                    }
                }
                long sleepMs = intervals[Math.min(stepIdx++, intervals.length - 1)];
                SystemClock.sleep(Math.min(sleepMs, Math.max(20L, deadline - SystemClock.uptimeMillis())));
            }

            // 检查是否出现了其他包（重定向/选择器/系统弹窗）
            if (semanticAvailable) {
                List<DisplaySemanticEngine.WindowSnapshot> present = semanticEngine.listWindowsForDisplay(session.pipeline.displayId);
                if (!present.isEmpty()) {
                    String actualPkg = present.get(0).packageName;
                    return buildLaunchResultJson(
                            "WRONG_TARGET",
                            false,
                            "REDIRECTED_OR_OTHER_WINDOW",
                            "虚拟屏当前显示 " + actualPkg + " 而非目标应用 " + pkg,
                            buildBoundWindowJson(session, present.get(0))
                    );
                }
            }
            return buildLaunchResultJson("TIMEOUT", false, "LAUNCH_VERIFY_TIMEOUT", "等待目标应用出现在虚拟屏超时（未向主屏发送任何操作）", null);
        } catch (Throwable t) {
            Main.logToFile("launchAppVerified failed: " + t.getMessage(), t);
            return buildLaunchResultJson("ERROR", false, "LAUNCH_EXCEPTION", t.getMessage() != null ? t.getMessage() : "Launch error", null);
        }
    }

    @Override
    public String listOwnedWindows(String sessionHandle) {
        HostedSession session = requireSession(sessionHandle);
        JSONArray arr = new JSONArray();
        if (session == null) {
            return arr.toString();
        }
        List<DisplaySemanticEngine.WindowSnapshot> windows = semanticEngine.listWindowsForDisplay(session.pipeline.displayId);
        for (DisplaySemanticEngine.WindowSnapshot w : windows) {
            arr.put(w.toJson());
        }
        return arr.toString();
    }

    @Override
    public ParcelFileDescriptor observe(
            String sessionHandle,
            boolean includeScreenshot,
            boolean includeTree,
            int maxImageBytes,
            long expectedGeometryRevision,
            long deadlineUptimeMs
    ) {
        HostedSession session = requireSession(sessionHandle);
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            ParcelFileDescriptor readEnd = pipe[0];
            ParcelFileDescriptor writeEnd = pipe[1];

            automationWorker.execute(() -> {
                try (OutputStreamWriter writer = new OutputStreamWriter(
                        new ParcelFileDescriptor.AutoCloseOutputStream(writeEnd),
                        StandardCharsets.UTF_8
                )) {
                    JSONObject payload = buildObservePayload(
                            session,
                            includeScreenshot,
                            includeTree,
                            maxImageBytes,
                            expectedGeometryRevision,
                            deadlineUptimeMs
                    );
                    writer.write(payload.toString());
                    writer.flush();
                } catch (Throwable t) {
                    Main.logToFile("observe pipe write ended: " + t.getMessage(), null);
                }
            });
            return readEnd;
        } catch (Throwable t) {
            Main.logToFile("observe createPipe failed: " + t.getMessage(), t);
            return null;
        }
    }

    private JSONObject buildObservePayload(
            HostedSession session,
            boolean includeScreenshot,
            boolean includeTree,
            int maxImageBytes,
            long expectedGeometryRevision,
            long deadlineUptimeMs
    ) {
        JSONObject out = new JSONObject();
        try {
            if (session == null || session.released || !session.pipeline.isAlive()) {
                out.put("ok", false);
                out.put("reasonCode", "SESSION_LOST");
                out.put("diagnostic", "Virtual display session lost");
                return out;
            }
            if (deadlineUptimeMs > 0 && SystemClock.uptimeMillis() > deadlineUptimeMs) {
                out.put("ok", false);
                out.put("reasonCode", "DEADLINE_EXCEEDED");
                out.put("diagnostic", "Observation deadline exceeded before capture");
                return out;
            }
            long startGeomRev = session.pipeline.refreshGeometryIfChanged();
            if (expectedGeometryRevision > 0 && expectedGeometryRevision != startGeomRev) {
                out.put("ok", false);
                out.put("reasonCode", "GEOMETRY_CHANGED");
                out.put("diagnostic", "Display geometry changed");
                return out;
            }

            long capturedAt = SystemClock.uptimeMillis();
            int logicalW = session.pipeline.getCurrentLogicalWidth();
            int logicalH = session.pipeline.getCurrentLogicalHeight();
            int rotation = session.pipeline.getCurrentRotation();
            out.put("displayId", session.pipeline.displayId);
            out.put("displayWidth", logicalW);
            out.put("displayHeight", logicalH);
            out.put("rotation", rotation);
            out.put("geometryRevision", startGeomRev);
            out.put("capturedAtUptimeMs", capturedAt);

            StringBuilder diag = new StringBuilder();
            String snapshotId = "vis_" + session.pipeline.displayId + "_" + capturedAt;
            String pkg = "";
            int winId = -1;
            boolean windowFromCache = false;
            boolean boundsSettled = true;
            String pageKey = "";
            long treeCapturedAt = 0L;

            // Settle and read the semantic tree BEFORE capturing the zero-copy GPU still frame.
            // During activity slide-in transitions observeDisplay may wait for boundsSettled; taking
            // the screenshot afterwards keeps frame-tree skew near ~10-25ms and avoids stale pre-transition frames.
            if (includeTree && semanticEngine.isAvailable()) {
                DisplaySemanticEngine.SemanticObservationResult tree = semanticEngine.observeDisplay(
                        session.sessionHandle,
                        session.pipeline.displayId,
                        logicalW,
                        logicalH
                );
                treeCapturedAt = tree.capturedAtUptimeMs;
                if (tree.available) {
                    snapshotId = tree.snapshotId;
                    pkg = tree.packageName;
                    winId = tree.windowId;
                    boundsSettled = tree.boundsSettled;
                    pageKey = tree.pageKey;
                    session.lastVerifiedPackage = pkg;
                    session.lastVerifiedWindowId = winId;
                    session.lastObservedPageKey = pageKey;
                    session.lastObserveUptimeMs = treeCapturedAt;
                    out.put("nodeSummary", tree.summary);
                    out.put("nodeCount", tree.nodeCount);
                    out.put("truncatedNodeCount", tree.truncatedCount);
                    out.put("treeAvailable", true);
                } else {
                    out.put("treeAvailable", false);
                    pkg = session.lastVerifiedPackage;
                    winId = session.lastVerifiedWindowId;
                    windowFromCache = true;
                    diag.append(tree.diagnostic).append("; ");
                }
            } else {
                out.put("treeAvailable", false);
                pkg = session.lastVerifiedPackage;
                winId = session.lastVerifiedWindowId;
                windowFromCache = !pkg.isEmpty() || winId > 0;
            }

            long screenshotCapturedAt = 0L;
            if (includeScreenshot) {
                byte[] img = captureWorker.submit(() -> session.pipeline.captureStillBytes(maxImageBytes)).get();
                screenshotCapturedAt = SystemClock.uptimeMillis();
                if (img != null && img.length > 0) {
                    out.put("imageBase64", Base64.encodeToString(img, Base64.NO_WRAP));
                    out.put("imageBytes", img.length);
                } else {
                    diag.append("No screenshot frame captured; ");
                }
            }
            out.put("screenshotCapturedAtUptimeMs", screenshotCapturedAt);

            long endGeomRev = session.pipeline.refreshGeometryIfChanged();
            if (endGeomRev != startGeomRev) {
                out.put("ok", false);
                out.put("reasonCode", "GEOMETRY_CHANGED");
                out.put("diagnostic", "Display geometry changed during observation");
                return out;
            }

            long skewMs = (screenshotCapturedAt > 0L && treeCapturedAt > 0L)
                    ? Math.abs(treeCapturedAt - screenshotCapturedAt)
                    : 0L;
            String evidenceQuality;
            if (!boundsSettled) {
                evidenceQuality = "TRANSITION_UNSETTLED";
            } else if (windowFromCache) {
                evidenceQuality = includeTree ? "WINDOW_CACHED" : "VISUAL_ONLY";
            } else if (skewMs > 800L) {
                evidenceQuality = "FRAME_TREE_SKEWED";
            } else {
                evidenceQuality = "LIVE";
            }

            JSONObject bw = new JSONObject();
            bw.put("displayId", session.pipeline.displayId);
            bw.put("windowId", winId);
            bw.put("packageName", pkg != null ? pkg : "");
            bw.put("geometryRevision", endGeomRev);
            bw.put("windowRevision", session.windowRevision.get());

            out.put("ok", true);
            out.put("snapshotId", snapshotId);
            out.put("pageKey", pageKey);
            out.put("treeCapturedAtUptimeMs", treeCapturedAt);
            out.put("treeFrameSkewMs", skewMs);
            out.put("windowFromCache", windowFromCache);
            out.put("boundsSettled", boundsSettled);
            out.put("evidenceQuality", evidenceQuality);
            out.put("boundWindow", bw);
            out.put("diagnostic", diag.toString().trim());
        } catch (Throwable t) {
            try {
                out.put("ok", false);
                out.put("reasonCode", "OBSERVE_ERROR");
                out.put("diagnostic", t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    @Override
    public String perform(String sessionHandle, String ticketJson, String actionJson) {
        HostedSession session = requireSession(sessionHandle);
        if (session == null || !session.pipeline.isAlive()) {
            return buildStructuredReceipt(
                    sessionHandle, -1, -1L, "", "REJECTED_BEFORE_SEND", "SESSION_LOST",
                    "虚拟屏会话已断开，未执行任何操作。", false, "none", 0, "PRE_CHECK",
                    SystemClock.uptimeMillis(), SystemClock.uptimeMillis(),
                    -1f, -1f, -1f, -1f, null, false, false, ""
            );
        }
        try {
            JSONObject ticket = new JSONObject(ticketJson);
            JSONObject action = new JSONObject(actionJson);
            String requestId = ticket.optString("requestId", "").trim();
            long ticketEpoch = ticket.optLong("controlEpoch", -1L);
            long ticketServerEpoch = ticket.optLong("serverEpoch", -1L);
            long deadline = ticket.optLong("deadlineUptimeMs", 0L);
            String snapshotId = ticket.optString("snapshotId", "");
            String ownerKey = ticket.optString("ownerKey", "");
            int expectedDisplayId = ticket.optInt("expectedDisplayId", -1);
            long expectedGeometryRev = ticket.optLong("expectedGeometryRevision", 0L);
            String expectedPackage = ticket.optString("expectedPackage", "").trim();
            int expectedWindowId = ticket.optInt("expectedWindowId", -1);
            String expectedPageKey = ticket.optString("sourcePageKey", "").trim();
            String payloadDigest = computePayloadDigest(snapshotId, actionJson);

            synchronized (session.inputSerialLock) {
                long now = SystemClock.uptimeMillis();
                // 1. 先核验会话存活、调用者身份与服务端代次（绝不先查缓存放行错误身份或旧服务句柄）
                if (session.released || !session.pipeline.isAlive()) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                            requestId, "REJECTED_BEFORE_SEND", "SESSION_LOST",
                            "虚拟屏已释放，动作已拒绝。", false, "none", 0, "SESSION_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }
                if (!session.ownerKey.equals(ownerKey)) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                            requestId, "REJECTED_BEFORE_SEND", "OWNER_MISMATCH",
                            "调用者身份不匹配，已拒绝。", false, "none", 0, "OWNER_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }
                if (ticketServerEpoch > 0 && ticketServerEpoch != session.serverEpoch) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                            requestId, "REJECTED_BEFORE_SEND", "SERVER_EPOCH_STALE",
                            "服务已重启，旧句柄已失效。", false, "none", 0, "SERVER_EPOCH_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }

                // 2. 身份通过后按 requestId + 载荷摘要去重：同 ID 不同载荷拒绝，同 ID 同载荷返回原回执绝不重放
                if (!requestId.isEmpty() && session.receiptCache.containsKey(requestId)) {
                    CachedReceipt cached = session.receiptCache.get(requestId);
                    if (cached != null) {
                        if (!cached.payloadDigest.equals(payloadDigest)) {
                            return buildStructuredReceipt(
                                    session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                                    requestId, "REJECTED_BEFORE_SEND", "REQUEST_ID_PAYLOAD_MISMATCH",
                                    "重复使用相同 requestId 但载荷不一致，已拒绝执行。", false, "none", 0, "DEDUP_CHECK",
                                    now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                            );
                        }
                        return cached.receiptJson;
                    }
                }

                // 3. 核验控制代次、时限、目标屏与几何版本（拒绝非法非正代次与过期旧代次，合法新代次单调推进）
                long currentServerControlEpoch = session.controlEpoch.get();
                if (ticketEpoch <= 0L || ticketEpoch < currentServerControlEpoch) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, currentServerControlEpoch,
                            requestId, "REVOKED", "CONTROL_EPOCH_REVOKED",
                            "控制权已变更（暂停或接管），旧提案已作废。", true, "none", 0, "EPOCH_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }
                session.controlEpoch.accumulateAndGet(ticketEpoch, Math::max);
                if (deadline > 0 && now > deadline) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                            requestId, "REJECTED_BEFORE_SEND", "DEADLINE_EXCEEDED",
                            "动作票据已超时，未执行。", true, "none", 0, "DEADLINE_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }
                if (expectedDisplayId > 0 && expectedDisplayId != session.pipeline.displayId) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                            requestId, "REJECTED_BEFORE_SEND", "DISPLAY_MISMATCH",
                            "动作目标屏幕与当前会话绑定的虚拟屏不一致，已拒绝。", true, "none", 0, "DISPLAY_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }
                long liveGeomRev = session.pipeline.refreshGeometryIfChanged();
                if (expectedGeometryRev > 0 && expectedGeometryRev != liveGeomRev) {
                    return buildStructuredReceipt(
                            session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                            requestId, "REJECTED_BEFORE_SEND", "GEOMETRY_CHANGED",
                            "虚拟屏几何尺寸或方向已变化，旧提案已拦截，请重新观察。", true, "none", 0, "GEOMETRY_CHECK",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                    );
                }

                String actionType = action.optString("action", "");

                // 4. 发前轻量重验：对坐标与返回类动作核对实时顶层窗口、同窗页面身份及目标命中签名，防止旧页或漂移/遮挡提案落地
                boolean isRawOrNav = "Tap".equals(actionType)
                        || "Long Press".equals(actionType)
                        || "LongPress".equals(actionType)
                        || "Swipe".equals(actionType)
                        || "Back".equals(actionType)
                        || "Key".equals(actionType);
                boolean isPointTargetAction = "Tap".equals(actionType)
                        || "Long Press".equals(actionType)
                        || "LongPress".equals(actionType);
                int probeX = -1;
                int probeY = -1;
                String expectedHitSignature = "";
                if (isPointTargetAction) {
                    double rawX = action.optDouble("x", Double.NaN);
                    double rawY = action.optDouble("y", Double.NaN);
                    int logicalW = session.pipeline.getCurrentLogicalWidth();
                    int logicalH = session.pipeline.getCurrentLogicalHeight();
                    if (Double.isFinite(rawX) && Double.isFinite(rawY)
                            && rawX >= 0 && rawY >= 0 && rawX < logicalW && rawY < logicalH) {
                        probeX = Math.max(0, Math.min(logicalW - 1, (int) Math.round(rawX)));
                        probeY = Math.max(0, Math.min(logicalH - 1, (int) Math.round(rawY)));
                        expectedHitSignature = semanticEngine.resolveCachedHitSignature(
                                session.sessionHandle,
                                session.pipeline.displayId,
                                snapshotId,
                                probeX,
                                probeY
                        );
                    }
                }
                boolean requiresIdentity = isRawOrNav || "Type".equals(actionType) || "SetNodeText".equals(actionType)
                        || "ClickNode".equals(actionType) || "LongClickNode".equals(actionType) || "ScrollNode".equals(actionType);
                if (requiresIdentity && !semanticEngine.isAvailable() && (!expectedPageKey.isEmpty() || expectedWindowId > 0)) {
                    return buildStructuredReceipt(session.sessionHandle, session.pipeline.displayId, ticketEpoch,
                            requestId, "REJECTED_BEFORE_SEND", "LIVE_IDENTITY_UNAVAILABLE",
                            "控件通道已断开，未发送输入。", true, "none", 0, "PRE_VERIFY",
                            now, now, -1f, -1f, -1f, -1f, null, false, false, expectedPageKey);
                }
                if (requiresIdentity && semanticEngine.isAvailable()
                        && (isPointTargetAction || !expectedPackage.isEmpty() || expectedWindowId > 0 || !expectedPageKey.isEmpty() || !expectedHitSignature.isEmpty())) {
                    DisplaySemanticEngine.LivePageIdentity live =
                            semanticEngine.peekLivePageIdentity(session.pipeline.displayId, probeX, probeY);
                    if (live.imeHit) {
                        return buildStructuredReceipt(
                                session.sessionHandle, session.pipeline.displayId, ticketEpoch,
                                requestId, "REJECTED_BEFORE_SEND", "IME_OCCLUDED",
                                "目标位置被软键盘遮挡，未点击。请检查输入框或接管。", true, "coordinate", 0, "IME_HIT",
                                now, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, expectedPageKey);
                    }
                    PageDispatchIdentity.PreDispatchDecision decision = PageDispatchIdentity.evaluatePreDispatch(
                            expectedPackage,
                            expectedWindowId,
                            expectedPageKey,
                            expectedHitSignature,
                            live.available,
                            live.packageName,
                            live.windowId,
                            live.pageKey,
                            live.hitSignature
                    );
                    if (!decision.allowed) {
                        return buildStructuredReceipt(
                                session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                                requestId, "REJECTED_BEFORE_SEND", decision.reasonCode,
                                decision.humanMessage, true, "coordinate", 0, decision.failureStage,
                                now, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, expectedPageKey
                        );
                    }
                }

                InputController.RevokeToken revokeToken = () ->
                        session.released || !session.pipeline.isAlive() || session.controlEpoch.get() > ticketEpoch;

                session.inFlightAction.set(true);
                String receipt;
                try {
                    receipt = executeTypedActionLocked(
                            session, requestId, snapshotId, ticketEpoch, expectedPageKey, actionType, action, revokeToken
                    );
                } finally {
                    session.inFlightAction.set(false);
                }
                if (!requestId.isEmpty()) {
                    session.receiptCache.put(requestId, new CachedReceipt(payloadDigest, ticketEpoch, receipt));
                }
                return receipt;
            }
        } catch (Throwable t) {
            Main.logToFile("perform failed: " + t.getMessage(), t);
            long now = SystemClock.uptimeMillis();
            return buildStructuredReceipt(
                    sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                    "", "REJECTED_BY_SYSTEM", "PERFORM_ERROR",
                    "虚拟屏执行动作失败: " + t.getMessage(), false, "none", 0, "PERFORM",
                    now, now, -1f, -1f, -1f, -1f, null, false, false, ""
            );
        }
    }

    private String executeTypedActionLocked(
            HostedSession session,
            String requestId,
            String snapshotId,
            long ticketEpoch,
            String sourcePageKey,
            String actionType,
            JSONObject action,
            InputController.RevokeToken revokeToken
    ) {
        long startUptime = SystemClock.uptimeMillis();
        int dispId = session.pipeline.displayId;
        int logicalW = session.pipeline.getCurrentLogicalWidth();
        int logicalH = session.pipeline.getCurrentLogicalHeight();
        session.inputController.setDisplayBounds(logicalW, logicalH);

        // Internal control operation only. Never expose this as a model-generated action.
        if ("AcquireAutomationIme".equals(actionType) || "ReleaseAutomationIme".equals(actionType)) {
            boolean ok = Build.VERSION.SDK_INT >= 31 && ("AcquireAutomationIme".equals(actionType)
                    ? session.imePolicy.acquire(() -> !revokeToken.isRevoked())
                    : session.imePolicy.restore());
            return buildStructuredReceipt(
                    session.sessionHandle, dispId, ticketEpoch, requestId,
                    ok ? "ACCEPTED" : "REJECTED_BEFORE_SEND", ok ? null : "IME_POLICY_UNAVAILABLE",
                    ok ? "已更新小窗输入法策略。" : "无法切换小窗输入法策略。",
                    false, "control", 0, ok ? null : "IME_POLICY",
                    startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey);
        }

        if ("ClickNode".equals(actionType)
                || "LongClickNode".equals(actionType)
                || "ScrollNode".equals(actionType)
                || "SetNodeText".equals(actionType)) {
            if (revokeToken.isRevoked()) {
                return buildStructuredReceipt(
                        session.sessionHandle, dispId, session.controlEpoch.get(),
                        requestId, "REVOKED", "CONTROL_EPOCH_REVOKED",
                        "控制权已撤销，未执行节点动作。", true, "node", 0, "PRE_NODE",
                        startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey
                );
            }
            DisplaySemanticEngine.NodeActionOutcome outcome = semanticEngine.performNodeAction(
                    session.sessionHandle,
                    dispId,
                    snapshotId,
                    action.optString("nodeId", ""),
                    actionType,
                    action.optString("text", ""),
                    action.optString("textMode", "replace"),
                    action.optString("direction", "forward")
            );
            boolean isLongClick = "LongClickNode".equals(actionType);
            if (!outcome.accepted && outcome.gestureFallbackEligible
                    && ("ClickNode".equals(actionType) || isLongClick)) {
                android.graphics.Rect clipped = DisplaySemanticEngine.clipBoundsToDisplay(
                        outcome.targetBounds, logicalW, logicalH
                );
                if (clipped != null) {
                    float cx = clipped.centerX();
                    float cy = clipped.centerY();
                    InputController.InjectionOutcome res = isLongClick
                            ? session.inputController.injectSwipeResult(cx, cy, cx, cy, 700L, revokeToken)
                            : session.inputController.injectTapResult(cx, cy, revokeToken);
                    if (res.eventsSent > 0) {
                        semanticEngine.clearSessionCache(session.sessionHandle);
                    }
                    return buildOutcomeReceipt(
                            session, requestId, ticketEpoch, sourcePageKey,
                            "node_gesture_fallback", isLongClick, res
                    );
                }
            }
            long doneUptime = SystemClock.uptimeMillis();
            boolean refresh = !outcome.accepted && (
                    "SNAPSHOT_STALE".equals(outcome.reasonCode)
                            || "NODE_DRIFTED".equals(outcome.reasonCode)
                            || "NODE_CLICK_REJECTED_USE_TAP".equals(outcome.reasonCode)
                            || "NODE_GONE".equals(outcome.reasonCode)
            );
            float hintX = -1f;
            float hintY = -1f;
            if (!outcome.accepted && "NODE_CLICK_REJECTED_USE_TAP".equals(outcome.reasonCode)) {
                android.graphics.Rect clipped = DisplaySemanticEngine.clipBoundsToDisplay(
                        outcome.executedBounds, logicalW, logicalH
                );
                if (clipped != null) {
                    hintX = clipped.centerX();
                    hintY = clipped.centerY();
                }
            }
            return buildStructuredReceipt(
                    session.sessionHandle, dispId, ticketEpoch,
                    requestId, outcome.accepted ? "ACCEPTED" : "REJECTED_BY_SYSTEM",
                    outcome.reasonCode, outcome.message, refresh, "node",
                    outcome.accepted ? 1 : 0, outcome.accepted ? null : "NODE_ACTION",
                    startUptime, doneUptime, -1f, -1f, hintX, hintY,
                    outcome.executedBounds, isLongClick, outcome.executedOnAncestor, sourcePageKey
            );
        }

        if ("Type".equals(actionType)) {
            if (revokeToken.isRevoked()) {
                return buildStructuredReceipt(
                        session.sessionHandle, dispId, session.controlEpoch.get(),
                        requestId, "REVOKED", "CONTROL_EPOCH_REVOKED",
                        "控制权已撤销，未写入文本。", true, "node", 0, "PRE_TYPE",
                        startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey
                );
            }
            // 虚拟屏输入优先走无剪贴板语义节点写入，绝不破坏用户主屏剪贴板。
            DisplaySemanticEngine.NodeActionOutcome outcome = semanticEngine.performTypeOnUniqueEditableNode(
                    session.sessionHandle,
                    dispId,
                    snapshotId,
                    action.optString("text", ""),
                    action.optString("textMode", "replace")
            );
            return buildStructuredReceipt(
                    session.sessionHandle, dispId, ticketEpoch,
                    requestId, outcome.accepted ? "ACCEPTED" : "REJECTED_BY_SYSTEM",
                    outcome.reasonCode, outcome.message, false, "node",
                    outcome.accepted ? 1 : 0, outcome.accepted ? null : "TYPE_ACTION",
                    startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f,
                    outcome.executedBounds, false, false, sourcePageKey
            );
        }

        if ("Tap".equals(actionType)) {
            double rawX = action.optDouble("x", Double.NaN);
            double rawY = action.optDouble("y", Double.NaN);
            if (!Double.isFinite(rawX) || !Double.isFinite(rawY)
                    || rawX < 0 || rawY < 0 || rawX >= logicalW || rawY >= logicalH) {
                return buildStructuredReceipt(
                        session.sessionHandle, dispId, ticketEpoch,
                        requestId, "REJECTED_BEFORE_SEND", "COORDINATE_OUT_OF_BOUNDS",
                        "点击坐标超出虚拟屏范围或为非法数值。", false, "coordinate", 0, "VALIDATE",
                        startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey
                );
            }
            InputController.InjectionOutcome res = session.inputController.injectTapResult((float) rawX, (float) rawY, revokeToken);
            if (res.eventsSent > 0) {
                semanticEngine.clearSessionCache(session.sessionHandle);
            }
            return buildOutcomeReceipt(session, requestId, ticketEpoch, sourcePageKey, "coordinate", false, res);
        }

        if ("Long Press".equals(actionType) || "LongPress".equals(actionType)) {
            double rawX = action.optDouble("x", Double.NaN);
            double rawY = action.optDouble("y", Double.NaN);
            long dur = action.optLong("durationMs", 800L);
            if (!Double.isFinite(rawX) || !Double.isFinite(rawY)
                    || rawX < 0 || rawY < 0 || rawX >= logicalW || rawY >= logicalH
                    || dur < 1L || dur > 10_000L) {
                return buildStructuredReceipt(
                        session.sessionHandle, dispId, ticketEpoch,
                        requestId, "REJECTED_BEFORE_SEND", "COORDINATE_OUT_OF_BOUNDS",
                        "长按坐标或时长无效。", false, "coordinate", 0, "VALIDATE",
                        startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, true, false, sourcePageKey
                );
            }
            InputController.InjectionOutcome res = session.inputController.injectSwipeResult(
                    (float) rawX, (float) rawY, (float) rawX, (float) rawY, dur, revokeToken
            );
            if (res.eventsSent > 0) {
                semanticEngine.clearSessionCache(session.sessionHandle);
            }
            return buildOutcomeReceipt(session, requestId, ticketEpoch, sourcePageKey, "coordinate", true, res);
        }

        if ("Swipe".equals(actionType)) {
            double sx = action.optDouble("startX", Double.NaN);
            double sy = action.optDouble("startY", Double.NaN);
            double ex = action.optDouble("endX", Double.NaN);
            double ey = action.optDouble("endY", Double.NaN);
            long dur = action.optLong("durationMs", 320L);
            if (!Double.isFinite(sx) || !Double.isFinite(sy) || !Double.isFinite(ex) || !Double.isFinite(ey)
                    || sx < 0 || sy < 0 || ex < 0 || ey < 0
                    || sx >= logicalW || sy >= logicalH || ex >= logicalW || ey >= logicalH
                    || dur < 1L || dur > 10_000L) {
                return buildStructuredReceipt(
                        session.sessionHandle, dispId, ticketEpoch,
                        requestId, "REJECTED_BEFORE_SEND", "COORDINATE_OUT_OF_BOUNDS",
                        "滑动起终点坐标越界或时长无效。", false, "coordinate", 0, "VALIDATE",
                        startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey
                );
            }
            InputController.InjectionOutcome res = session.inputController.injectSwipeResult(
                    (float) sx, (float) sy, (float) ex, (float) ey, dur, revokeToken
            );
            if (res.eventsSent > 0) {
                semanticEngine.clearSessionCache(session.sessionHandle);
            }
            return buildOutcomeReceipt(session, requestId, ticketEpoch, sourcePageKey, "coordinate", false, res);
        }

        if ("Key".equals(actionType) || "Back".equals(actionType)) {
            int keyCode = "Back".equals(actionType) ? android.view.KeyEvent.KEYCODE_BACK : action.optInt("keyCode", -1);
            if (keyCode <= 0) {
                return buildStructuredReceipt(
                        session.sessionHandle, dispId, ticketEpoch,
                        requestId, "REJECTED_BEFORE_SEND", "INVALID_KEYCODE",
                        "无效的按键码。", false, "key", 0, "VALIDATE",
                        startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey
                );
            }
            int meta = action.optInt("metaState", 0);
            InputController.InjectionOutcome res = session.inputController.injectKeyResult(keyCode, meta, revokeToken);
            if (res.eventsSent > 0) {
                semanticEngine.clearSessionCache(session.sessionHandle);
            }
            return buildOutcomeReceipt(session, requestId, ticketEpoch, sourcePageKey, "key", false, res);
        }

        return buildStructuredReceipt(
                session.sessionHandle, dispId, ticketEpoch,
                requestId, "REJECTED_BEFORE_SEND", "UNSUPPORTED_ACTION",
                "不支持的虚拟屏动作: " + actionType, false, "none", 0, "VALIDATE",
                startUptime, SystemClock.uptimeMillis(), -1f, -1f, -1f, -1f, null, false, false, sourcePageKey
        );
    }

    private String buildOutcomeReceipt(
            HostedSession session,
            String requestId,
            long ticketEpoch,
            String sourcePageKey,
            String targetKind,
            boolean isLongPress,
            InputController.InjectionOutcome res
    ) {
        boolean refreshRequired = res.status == InputController.InjectionStatus.REVOKED
                || res.status == InputController.InjectionStatus.OUTCOME_UNKNOWN;
        return buildStructuredReceipt(
                session.sessionHandle,
                res.boundDisplayId,
                ticketEpoch,
                requestId,
                res.status.name(),
                res.reasonCode,
                res.message,
                refreshRequired,
                targetKind,
                res.eventsSent,
                res.firstFailureStage,
                res.dispatchedAtUptimeMs,
                res.completedAtUptimeMs,
                res.requestedX,
                res.requestedY,
                res.emittedX,
                res.emittedY,
                null,
                isLongPress,
                false,
                sourcePageKey
        );
    }

    private static String computePayloadDigest(String snapshotId, String actionJson) {
        String raw = (snapshotId != null ? snapshotId : "") + "|" + (actionJson != null ? actionJson : "");
        return Integer.toHexString(raw.hashCode()) + "_" + raw.length();
    }

    @Override
    public String queryReceipt(String sessionHandle, String requestId) {
        HostedSession session = requireSession(sessionHandle);
        if (session == null || requestId == null || requestId.isEmpty()) {
            long now = SystemClock.uptimeMillis();
            return buildStructuredReceipt(
                    sessionHandle, -1, -1L, requestId != null ? requestId : "",
                    "OUTCOME_UNKNOWN", "RECEIPT_NOT_FOUND", "未找到该请求的回执。",
                    false, "none", 0, null, now, now, -1f, -1f, -1f, -1f, null, false, false, ""
            );
        }
        synchronized (session.inputSerialLock) {
            CachedReceipt cached = session.receiptCache.get(requestId);
            if (cached != null) {
                return cached.receiptJson;
            }
        }
        long now = SystemClock.uptimeMillis();
        return buildStructuredReceipt(
                session.sessionHandle, session.pipeline.displayId, session.controlEpoch.get(),
                requestId, "OUTCOME_UNKNOWN", "RECEIPT_NOT_FOUND", "未找到该请求的回执。",
                false, "none", 0, null, now, now, -1f, -1f, -1f, -1f, null, false, false, ""
        );
    }

    /**
     * 独立高优先级控制撤销通道：不与截图/观察/动作串行锁竞争，立即提升 controlEpoch 并释放未抬起触点。
     */
    @Override
    public String revoke(String sessionHandle, long newControlEpoch) {
        HostedSession session = requireSession(sessionHandle);
        JSONObject out = new JSONObject();
        try {
            if (session == null) {
                out.put("revokedEpoch", newControlEpoch);
                out.put("hadInFlightAction", false);
                out.put("pointersCancelled", false);
                return out.toString();
            }
            long bumped = session.controlEpoch.updateAndGet(cur -> Math.max(cur + 1L, newControlEpoch));
            boolean inFlight = session.inFlightAction.get();
            boolean cancelled = session.inputController.cancelActiveTouch();
            out.put("imeRestored", session.imePolicy.restore());
            semanticEngine.clearSessionCache(session.sessionHandle);
            out.put("revokedEpoch", bumped);
            out.put("hadInFlightAction", inFlight);
            out.put("pointersCancelled", cancelled);
        } catch (Throwable ignored) {
        }
        return out.toString();
    }

    @Override
    public boolean attachPreview(String sessionHandle, long previewEpoch, int mode, IBinder videoSink, Surface mirrorSurface) {
        HostedSession session = requireSession(sessionHandle);
        if (session == null) {
            if (mirrorSurface != null) mirrorSurface.release();
            return false;
        }
        return session.pipeline.attachPreview(previewEpoch, mode, videoSink, mirrorSurface);
    }

    @Override
    public boolean detachPreview(String sessionHandle, long previewEpoch) {
        HostedSession session = requireSession(sessionHandle);
        if (session == null) return false;
        return session.pipeline.detachPreview(previewEpoch);
    }

    @SuppressWarnings("deprecation")
    private boolean matchesRunningTask(int taskId, int userId, String pkg, int displayId) {
        android.app.ActivityManager manager =
                (android.app.ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return false;
        boolean matched = false;
        for (android.app.ActivityManager.RunningTaskInfo task : manager.getRunningTasks(256)) {
            int runningId = Build.VERSION.SDK_INT >= 29 ? task.taskId : task.id;
            if (runningId != taskId) continue;
            if (matched || task.baseActivity == null || task.topActivity == null
                    || !pkg.equals(task.baseActivity.getPackageName())
                    || !pkg.equals(task.topActivity.getPackageName())) return false;
            try {
                // These framework fields are absent from the public SDK on some releases.
                // An inaccessible identity is not permission to assume owner 0 or display 0.
                if (task.getClass().getField("userId").getInt(task) != userId
                        || task.getClass().getField("displayId").getInt(task) != displayId) return false;
            } catch (ReflectiveOperationException | SecurityException unavailable) {
                return false;
            }
            matched = true;
        }
        return matched;
    }

    @Override
    public String moveTaskVerified(String sessionHandle, int taskId, int userId, String packageName, int targetDisplayId) {
        HostedSession session = requireSession(sessionHandle);
        JSONObject out = new JSONObject();
        try {
            out.put("success", false);
            if (session == null) {
                out.put("reasonCode", "SESSION_LOST");
                out.put("message", "虚拟屏会话已失效，未移动任务。");
                return out.toString();
            }
            ActivityManager am = ServiceManager.getActivityManager();
            int sourceDisplayId = session.pipeline.displayId;
            TaskTransfer.Result result;
            synchronized (session.inputSerialLock) {
                result = TaskTransfer.move(new TaskTransfer.Operations() {
                    public boolean matches(int id, int user, String pkg, int display) {
                        return !session.released && sessionsByHandle.get(sessionHandle) == session
                                && matchesRunningTask(id, user, pkg, display);
                    }
                    public boolean move(int id, int display) {
                        return !session.released && sessionsByHandle.get(sessionHandle) == session
                                && am.moveTaskToDisplay(id, display);
                    }
                    public void awaitUpdate(int delayMs) { SystemClock.sleep(delayMs); }
                }, taskId, userId, packageName, sourceDisplayId, targetDisplayId);
                if (result == TaskTransfer.Result.VERIFIED && targetDisplayId == 0) am.moveTaskToFront(taskId);
            }
            if (result != TaskTransfer.Result.VERIFIED) {
                out.put("reasonCode", "MOVE_" + result.name());
                out.put("message", result == TaskTransfer.Result.UNCONFIRMED
                        ? "尚未核实目标屏上的任务，请手动检查。" : "未确认目标任务或系统拒绝移动，已保留小窗。");
                return out.toString();
            }
            out.put("sessionHandle", sessionHandle);
            out.put("sourceDisplayId", sourceDisplayId);
            out.put("targetDisplayId", targetDisplayId);
            out.put("verifiedTaskId", taskId);
            out.put("userId", userId);
            out.put("packageName", packageName);
            out.put("reasonCode", JSONObject.NULL);
            out.put("message", "已确认同一任务位于目标屏幕。");
            out.put("success", true);
        } catch (Exception e) {
            try {
                out.put("success", false);
                out.put("reasonCode", "MOVE_TASK_ERROR");
                out.put("message", "未能确认任务位置，请手动检查。");
            } catch (org.json.JSONException ignored) {
                return "{}";
            }
        }
        return out.toString();
    }

    @Override
    public boolean releaseDisplay(String sessionHandle, String closePolicy) {
        enforceCallerOwner();
        onClientActive.run();
        if (sessionHandle == null) return true;
        HostedSession session = sessionsByHandle.remove(sessionHandle);
        if (session == null) {
            return true; // 幂等
        }
        releaseHostedSession(session);
        return true;
    }

    @Override
    public boolean injectMultiTouch(String sessionHandle, MotionEvent event) {
        HostedSession session = requireSession(sessionHandle);
        if (session == null || event == null) return false;
        return session.inputController.injectRawMotionEvent(event);
    }

    void releaseAllSessions() {
        for (String handle : sessionsByHandle.keySet()) {
            HostedSession s = sessionsByHandle.remove(handle);
            if (s != null) {
                releaseHostedSession(s);
            }
        }
    }

    private void releaseHostedSession(HostedSession session) {
        session.released = true;
        sessionsByDisplayId.remove(session.pipeline.displayId, session);
        semanticEngine.clearSessionCache(session.sessionHandle);
        session.inputController.cancelActiveTouch();
        session.pipeline.release();
        onClientActive.run();
    }

    private DisplaySemanticEngine.WindowSnapshot findMatchingWindow(int displayId, String pkg) {
        List<DisplaySemanticEngine.WindowSnapshot> windows = semanticEngine.listWindowsForDisplay(displayId);
        for (DisplaySemanticEngine.WindowSnapshot w : windows) {
            if (pkg.equals(w.packageName)) {
                return w;
            }
        }
        return null;
    }

    private static JSONObject buildBoundWindowJson(HostedSession session, DisplaySemanticEngine.WindowSnapshot w) {
        JSONObject bw = new JSONObject();
        try {
            bw.put("displayId", w.displayId);
            bw.put("windowId", w.windowId);
            bw.put("packageName", w.packageName);
            bw.put("geometryRevision", session.pipeline.getGeometryRevision());
            bw.put("windowRevision", session.windowRevision.get());
        } catch (Throwable ignored) {
        }
        return bw;
    }

    private static String buildLaunchResultJson(
            String status,
            boolean resumedExisting,
            String reasonCode,
            String message,
            JSONObject boundWindow
    ) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("status", status);
            obj.put("resumedExisting", resumedExisting);
            if (reasonCode != null) obj.put("reasonCode", reasonCode);
            obj.put("message", message != null ? message : "");
            if (boundWindow != null) obj.put("boundWindow", boundWindow);
        } catch (Throwable ignored) {
        }
        return obj.toString();
    }

    private static String buildStructuredReceipt(
            String sessionHandle,
            int boundDisplayId,
            long controlEpoch,
            String requestId,
            String status,
            String reasonCode,
            String message,
            boolean refreshRequired,
            String targetKind,
            int eventsSent,
            String firstFailureStage,
            long dispatchedAtUptimeMs,
            long completedAtUptimeMs,
            float requestedX,
            float requestedY,
            float emittedX,
            float emittedY,
            android.graphics.Rect bounds,
            boolean isLongPress,
            boolean executedOnAncestor,
            String sourcePageKey
    ) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("protocolVersion", PROTOCOL_VERSION);
            if (sessionHandle != null) obj.put("sessionHandle", sessionHandle);
            obj.put("boundDisplayId", boundDisplayId);
            obj.put("controlEpoch", controlEpoch);
            obj.put("requestId", requestId != null ? requestId : "");
            obj.put("status", status);
            obj.put("dispatchedAtUptimeMs", dispatchedAtUptimeMs);
            obj.put("completedAtUptimeMs", completedAtUptimeMs);
            obj.put("dispatchDurationMs", Math.max(0L, completedAtUptimeMs - dispatchedAtUptimeMs));
            obj.put("targetKind", targetKind != null ? targetKind : "none");
            obj.put("eventsSent", eventsSent);
            if (firstFailureStage != null && !firstFailureStage.isEmpty()) {
                obj.put("firstFailureStage", firstFailureStage);
            }
            if (reasonCode != null && !reasonCode.isEmpty()) obj.put("reasonCode", reasonCode);
            obj.put("humanMessage", message != null ? message : "");
            obj.put("refreshRequired", refreshRequired);
            obj.put("executedOnAncestor", executedOnAncestor);
            if (sourcePageKey != null && !sourcePageKey.isEmpty()) {
                obj.put("sourcePageKey", sourcePageKey);
            }
            if (requestedX >= 0f && requestedY >= 0f) {
                obj.put("requestedX", Math.round(requestedX));
                obj.put("requestedY", Math.round(requestedY));
            }
            if (emittedX >= 0f && emittedY >= 0f) {
                obj.put("emittedX", Math.round(emittedX));
                obj.put("emittedY", Math.round(emittedY));
                obj.put("feedbackX", Math.round(emittedX));
                obj.put("feedbackY", Math.round(emittedY));
                obj.put("feedbackLongPress", isLongPress);
            }
            if (bounds != null && !bounds.isEmpty()) {
                obj.put("feedbackX", bounds.centerX());
                obj.put("feedbackY", bounds.centerY());
                obj.put("feedbackLongPress", isLongPress);
                obj.put("boundsLeft", bounds.left);
                obj.put("boundsTop", bounds.top);
                obj.put("boundsRight", bounds.right);
                obj.put("boundsBottom", bounds.bottom);
            }
        } catch (Throwable ignored) {
        }
        return obj.toString();
    }
}
