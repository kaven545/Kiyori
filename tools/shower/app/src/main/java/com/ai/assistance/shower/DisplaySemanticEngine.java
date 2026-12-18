package com.ai.assistance.shower;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.SuppressLint;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shower 服务端逐屏语义引擎（API 30+）：
 * - 使用 FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES 建立受控 UiAutomation 连接，绝不杀死主屏 KiyoriAccessibilityService；
 * - 通过 getWindowsOnAllDisplays() 严格按 displayId 过滤窗口，防止主屏与虚拟屏串屏；
 * - 内置 Activity 滑入转场边界偏移检测（API 34+ clearCache / 低版本 refresh），消除偏移坐标误点；
 * - 提供与主屏同源的节点引用、实时指纹重验、4 层安全祖先点击、密码脱敏及零剪贴板 SetNodeText（支持 Hint 检查与光标恢复）。
 */
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi"})
final class DisplaySemanticEngine {

    private static final int MAX_NODES = PageDispatchIdentity.MAX_VISITED_NODES;
    private static final int MAX_DEPTH = PageDispatchIdentity.MAX_TRAVERSAL_DEPTH;
    private static final int MAX_TEXT = 512;
    private static final int MAX_SUMMARY_CHARS = 24_000;
    private static final int MAX_CLICK_ANCESTOR_DEPTH = 4;
    private static final long TRANSITION_RETRY_INTERVAL_MS = 32L;
    private static final long TRANSITION_RETRY_DEADLINE_MS = 1_500L;

    static final class WindowSnapshot {
        final int displayId;
        final int windowId;
        final String packageName;
        final int layer;
        final int type;
        final boolean active;
        final boolean focused;
        final Rect bounds;

        WindowSnapshot(int displayId, int windowId, String packageName, int layer, int type, boolean active, boolean focused, Rect bounds) {
            this.displayId = displayId;
            this.windowId = windowId;
            this.packageName = packageName;
            this.layer = layer;
            this.type = type;
            this.active = active;
            this.focused = focused;
            this.bounds = bounds;
        }

        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("displayId", displayId);
                obj.put("windowId", windowId);
                obj.put("packageName", packageName);
                obj.put("layer", layer);
                obj.put("type", type);
                obj.put("active", active);
                obj.put("focused", focused);
                obj.put("bounds", bounds.toShortString());
            } catch (Throwable ignored) {
            }
            return obj;
        }
    }

    static final class SemanticObservationResult {
        final boolean available;
        final String snapshotId;
        final int windowId;
        final String packageName;
        final String summary;
        final int nodeCount;
        final int truncatedCount;
        final String diagnostic;
        final boolean boundsSettled;
        final String pageKey;
        final long capturedAtUptimeMs;

        SemanticObservationResult(
                boolean available,
                String snapshotId,
                int windowId,
                String packageName,
                String summary,
                int nodeCount,
                int truncatedCount,
                String diagnostic
        ) {
            this(available, snapshotId, windowId, packageName, summary, nodeCount, truncatedCount, diagnostic, true, "", SystemClock.uptimeMillis());
        }

        SemanticObservationResult(
                boolean available,
                String snapshotId,
                int windowId,
                String packageName,
                String summary,
                int nodeCount,
                int truncatedCount,
                String diagnostic,
                boolean boundsSettled,
                String pageKey,
                long capturedAtUptimeMs
        ) {
            this.available = available;
            this.snapshotId = snapshotId;
            this.windowId = windowId;
            this.packageName = packageName;
            this.summary = summary;
            this.nodeCount = nodeCount;
            this.truncatedCount = truncatedCount;
            this.diagnostic = diagnostic;
            this.boundsSettled = boundsSettled;
            this.pageKey = pageKey != null ? pageKey : "";
            this.capturedAtUptimeMs = capturedAtUptimeMs;
        }
    }

    static final class LivePageIdentity {
        final boolean available;
        final int windowId;
        final String packageName;
        final String pageKey;
        final String hitSignature;
        final boolean imeHit;

        LivePageIdentity(boolean available, int windowId, String packageName, String pageKey) {
            this(available, windowId, packageName, pageKey, "");
        }

        LivePageIdentity(boolean available, int windowId, String packageName, String pageKey, String hitSignature) {
            this(available, windowId, packageName, pageKey, hitSignature, false);
        }

        LivePageIdentity(boolean available, int windowId, String packageName, String pageKey, String hitSignature, boolean imeHit) {
            this.imeHit = imeHit;
            this.available = available;
            this.windowId = windowId;
            this.packageName = packageName != null ? packageName : "";
            this.pageKey = pageKey != null ? pageKey : "";
            this.hitSignature = hitSignature != null ? hitSignature : "";
        }
    }

    static final class NodeActionOutcome {
        final boolean accepted;
        final String reasonCode;
        final String message;
        final Rect targetBounds;
        final Rect executedBounds;
        final boolean executedOnAncestor;
        final String executedLabel;
        final boolean gestureFallbackEligible;

        NodeActionOutcome(boolean accepted, String reasonCode, String message, Rect targetBounds) {
            this(accepted, reasonCode, message, targetBounds, targetBounds, false, "", false);
        }

        NodeActionOutcome(
                boolean accepted,
                String reasonCode,
                String message,
                Rect targetBounds,
                Rect executedBounds,
                boolean executedOnAncestor,
                String executedLabel
        ) {
            this(accepted, reasonCode, message, targetBounds, executedBounds, executedOnAncestor, executedLabel, false);
        }

        NodeActionOutcome(
                boolean accepted,
                String reasonCode,
                String message,
                Rect targetBounds,
                Rect executedBounds,
                boolean executedOnAncestor,
                String executedLabel,
                boolean gestureFallbackEligible
        ) {
            this.accepted = accepted;
            this.reasonCode = reasonCode;
            this.message = message;
            this.targetBounds = targetBounds;
            this.executedBounds = executedBounds != null ? executedBounds : targetBounds;
            this.executedOnAncestor = executedOnAncestor;
            this.executedLabel = executedLabel != null ? executedLabel : "";
            this.gestureFallbackEligible = gestureFallbackEligible;
        }
    }

    private static final class ClickTargetResult {
        final boolean ok;
        final Rect executedBounds;
        final boolean onAncestor;
        final String label;
        final boolean attemptedA11yAction;

        ClickTargetResult(boolean ok, Rect executedBounds, boolean onAncestor, String label, boolean attemptedA11yAction) {
            this.ok = ok;
            this.executedBounds = executedBounds;
            this.onAncestor = onAncestor;
            this.label = label != null ? label : "";
            this.attemptedA11yAction = attemptedA11yAction;
        }
    }

    private static final class CachedNodeEntry {
        final AccessibilityNodeInfo node;
        final String fingerprint;
        final int displayId;
        final int windowId;
        final Rect bounds;

        CachedNodeEntry(AccessibilityNodeInfo node, String fingerprint, int displayId, int windowId, Rect bounds) {
            this.node = node;
            this.fingerprint = fingerprint;
            this.displayId = displayId;
            this.windowId = windowId;
            this.bounds = bounds;
        }
    }

    private static final class SessionNodeCache {
        String snapshotId = "";
        int displayId = -1;
        int windowId = -1;
        String packageName = "";
        final Map<String, CachedNodeEntry> entries = new HashMap<>();
        final List<PageDispatchIdentity.HitNodeRecord> hitRecords = new ArrayList<>();

        @SuppressWarnings("deprecation")
        void clear() {
            for (CachedNodeEntry entry : entries.values()) {
                try {
                    entry.node.recycle();
                } catch (Throwable ignored) {
                }
            }
            entries.clear();
            hitRecords.clear();
            snapshotId = "";
            windowId = -1;
            packageName = "";
        }
    }

    private final Object connectionLock = new Object();
    private final String hostPackageName;
    private final AtomicLong snapshotSeq = new AtomicLong(0L);
    private final Map<String, SessionNodeCache> sessionCaches = new ConcurrentHashMap<>();

    private HandlerThread workerThread;
    private UiAutomation uiAutomation;
    private boolean connectionFailedPermanently = false;

    DisplaySemanticEngine(String hostPackageName) {
        this.hostPackageName = hostPackageName != null ? hostPackageName : "";
    }

    boolean isAvailable() {
        return Build.VERSION.SDK_INT >= 30 && ensureConnected() != null;
    }

    private UiAutomation ensureConnected() {
        if (Build.VERSION.SDK_INT < 30 || connectionFailedPermanently) {
            return null;
        }
        synchronized (connectionLock) {
            if (uiAutomation != null) {
                return uiAutomation;
            }
            HandlerThread thread = null;
            UiAutomation automation = null;
            try {
                thread = new HandlerThread("ShowerSemantic");
                thread.start();
                Looper looper = thread.getLooper();

                Class<?> connCls = Class.forName("android.app.UiAutomationConnection");
                Class<?> iConnCls = Class.forName("android.app.IUiAutomationConnection");
                Object connection = connCls.getConstructor().newInstance();

                Constructor<UiAutomation> ctor = UiAutomation.class.getDeclaredConstructor(Looper.class, iConnCls);
                ctor.setAccessible(true);
                automation = ctor.newInstance(looper, connection);

                int dontSuppressFlag = 1; // UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
                try {
                    Field flagField = UiAutomation.class.getField("FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES");
                    dontSuppressFlag = flagField.getInt(null);
                } catch (Throwable ignored) {
                }

                Method connectMethod = UiAutomation.class.getDeclaredMethod("connect", int.class);
                connectMethod.setAccessible(true);
                connectMethod.invoke(automation, dontSuppressFlag);

                CountDownLatch readyLatch = new CountDownLatch(1);
                automation.setOnAccessibilityEventListener(event -> {
                    if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                        readyLatch.countDown();
                    }
                });

                try {
                    AccessibilityServiceInfo info = automation.getServiceInfo();
                    if (info != null) {
                        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                                | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
                        automation.setServiceInfo(info);
                    }
                    if (!hasAnyWindow(automation)) {
                        readyLatch.await(2_000L, TimeUnit.MILLISECONDS);
                    }
                } finally {
                    automation.setOnAccessibilityEventListener(null);
                }

                this.workerThread = thread;
                this.uiAutomation = automation;
                Main.logToFile("DisplaySemanticEngine connected with FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES", null);
                return automation;
            } catch (Throwable t) {
                Main.logToFile("DisplaySemanticEngine connection failed: " + t.getMessage(), t);
                connectionFailedPermanently = true;
                if (automation != null) {
                    destroyAutomationQuietly(automation);
                }
                if (thread != null) {
                    thread.quitSafely();
                }
                return null;
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean hasAnyWindow(UiAutomation automation) {
        if (Build.VERSION.SDK_INT < 30) return false;
        SparseArray<List<AccessibilityWindowInfo>> all = automation.getWindowsOnAllDisplays();
        if (all == null) return false;
        boolean found = false;
        for (int i = 0; i < all.size(); i++) {
            List<AccessibilityWindowInfo> list = all.valueAt(i);
            if (list != null) {
                if (!list.isEmpty()) found = true;
                for (AccessibilityWindowInfo w : list) {
                    try {
                        w.recycle();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return found;
    }

    @SuppressWarnings("deprecation")
    List<WindowSnapshot> listWindowsForDisplay(int displayId) {
        if (Build.VERSION.SDK_INT < 30 || displayId < 0) {
            return Collections.emptyList();
        }
        UiAutomation automation = ensureConnected();
        if (automation == null) {
            return Collections.emptyList();
        }
        SparseArray<List<AccessibilityWindowInfo>> all = automation.getWindowsOnAllDisplays();
        if (all == null) {
            return Collections.emptyList();
        }
        List<WindowSnapshot> out = new ArrayList<>();
        try {
            for (int i = 0; i < all.size(); i++) {
                List<AccessibilityWindowInfo> list = all.valueAt(i);
                if (list == null) continue;
                for (AccessibilityWindowInfo w : list) {
                    try {
                        if (w.getDisplayId() != displayId) continue;
                        if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                        AccessibilityNodeInfo root = w.getRoot();
                        String pkg = "";
                        if (root != null) {
                            try {
                                CharSequence p = root.getPackageName();
                                if (p != null) pkg = p.toString();
                            } finally {
                                root.recycle();
                            }
                        }
                        if (!hostPackageName.isEmpty() && hostPackageName.equals(pkg) && displayId > 0) {
                            continue;
                        }
                        Rect b = new Rect();
                        w.getBoundsInScreen(b);
                        out.add(new WindowSnapshot(
                                displayId,
                                w.getId(),
                                pkg,
                                w.getLayer(),
                                w.getType(),
                                w.isActive(),
                                w.isFocused(),
                                b
                        ));
                    } finally {
                        try {
                            w.recycle();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Main.logToFile("listWindowsForDisplay failed: " + t.getMessage(), null);
        }
        Collections.sort(out, Comparator.comparingInt((WindowSnapshot w) -> w.layer).reversed());
        return out;
    }

    /**
     * 按屏采集语义节点树并建立会话级节点缓存（含 Activity 滑入偏移检测与 API 34+ clearCache 重试）。
     */
    @SuppressWarnings("deprecation")
    SemanticObservationResult observeDisplay(String sessionHandle, int displayId, int displayWidth, int displayHeight) {
        if (Build.VERSION.SDK_INT < 30 || displayId <= 0) {
            return new SemanticObservationResult(false, "", -1, "", "", 0, 0, "Semantic tree requires API 30+ hosted display");
        }
        UiAutomation automation = ensureConnected();
        if (automation == null) {
            return new SemanticObservationResult(false, "", -1, "", "", 0, 0, "UiAutomation connection unavailable");
        }

        Rect displayRect = new Rect(0, 0, displayWidth, displayHeight);
        long deadline = SystemClock.uptimeMillis() + TRANSITION_RETRY_DEADLINE_MS;

        AccessibilityNodeInfo chosenRoot = null;
        int chosenWindowId = -1;
        String chosenPkg = "";
        boolean chosenBoundsSettled = false;

        while (true) {
            AccessibilityWindowInfo candidateWindow = selectTargetWindow(automation, displayId);
            if (candidateWindow != null) {
                try {
                    chosenWindowId = candidateWindow.getId();
                    AccessibilityNodeInfo root = candidateWindow.getRoot();
                    if (root != null) {
                        Rect rootBounds = new Rect();
                        root.getBoundsInScreen(rootBounds);
                        boolean boundsSettled = !rootBounds.isEmpty() && displayRect.contains(rootBounds);
                        if (boundsSettled || SystemClock.uptimeMillis() >= deadline) {
                            chosenRoot = root;
                            chosenBoundsSettled = boundsSettled;
                            CharSequence pkgCs = root.getPackageName();
                            chosenPkg = pkgCs != null ? pkgCs.toString() : "";
                            break;
                        }
                        // Activity 滑入转场偏移：清理缓存并短暂等待布局收敛。
                        clearAutomationCache(automation, root);
                        root.recycle();
                    }
                } finally {
                    try {
                        candidateWindow.recycle();
                    } catch (Throwable ignored) {
                    }
                }
            }
            // A window can survive with a null root throughout an IME transition.
            if (SystemClock.uptimeMillis() >= deadline) break;
            SystemClock.sleep(TRANSITION_RETRY_INTERVAL_MS);
        }

        SessionNodeCache cache = sessionCaches.computeIfAbsent(sessionHandle, k -> new SessionNodeCache());
        synchronized (cache) {
            cache.clear();
            if (chosenRoot == null) {
                return new SemanticObservationResult(false, "", -1, "", "", 0, 0, "No interactive window root on display " + displayId);
            }
            String snapshotId = "ss_" + displayId + "_" + snapshotSeq.incrementAndGet();
            cache.snapshotId = snapshotId;
            cache.displayId = displayId;
            cache.windowId = chosenWindowId;
            cache.packageName = chosenPkg;

            StringBuilder summary = new StringBuilder();
            int[] counts = new int[2]; // [0]=collected, [1]=truncated
            PageDispatchIdentity.Accumulator pageAccumulator =
                    new PageDispatchIdentity.Accumulator(chosenPkg, chosenWindowId, true, -1, -1);
            collectTree(chosenRoot, 0, snapshotId, displayId, chosenWindowId, cache, summary, counts, pageAccumulator, "-");
            long treeCapturedAt = SystemClock.uptimeMillis();
            String summaryText = summary.toString();
            cache.hitRecords.addAll(pageAccumulator.getHitRecords());
            String pageKey = pageAccumulator.buildPageKey();

            String diag = counts[1] > 0
                    ? ("Captured " + counts[0] + " nodes (" + counts[1] + " truncated)")
                    : ("Captured " + counts[0] + " nodes");
            if (!chosenBoundsSettled) {
                diag = diag + "; transition_unsettled";
            }
            return new SemanticObservationResult(
                    true,
                    snapshotId,
                    chosenWindowId,
                    chosenPkg,
                    summaryText,
                    counts[0],
                    counts[1],
                    diag,
                    chosenBoundsSettled,
                    pageKey,
                    treeCapturedAt
            );
        }
    }

    /**
     * 轻量级实时页面身份与目标命中探测（不覆盖会话节点缓存），用于在动作发前核对同窗页面与命中目标是否已变化。
     * 与 observeDisplay 共用 PageDispatchIdentity.Accumulator，消除双端/双路径算法分叉。
     */
    LivePageIdentity peekLivePageIdentity(int displayId) {
        return peekLivePageIdentity(displayId, -1, -1);
    }

    @SuppressWarnings("deprecation")
    LivePageIdentity peekLivePageIdentity(int displayId, int targetX, int targetY) {
        if (Build.VERSION.SDK_INT < 30 || displayId <= 0) {
            return new LivePageIdentity(false, -1, "", "", "");
        }
        UiAutomation automation = ensureConnected();
        if (automation == null) {
            return new LivePageIdentity(false, -1, "", "", "");
        }
        boolean[] imeHit = new boolean[1];
        AccessibilityWindowInfo win = selectTargetWindow(automation, displayId, targetX, targetY, imeHit);
        if (imeHit[0]) {
            if (win != null) win.recycle();
            return new LivePageIdentity(false, -1, "", "", "", true);
        }
        if (win == null) {
            return new LivePageIdentity(false, -1, "", "", "");
        }
        try {
            int winId = win.getId();
            AccessibilityNodeInfo root = win.getRoot();
            if (root == null) {
                return new LivePageIdentity(false, winId, "", "", "");
            }
            try {
                CharSequence pkgCs = root.getPackageName();
                String pkg = pkgCs != null ? pkgCs.toString() : "";
                PageDispatchIdentity.Accumulator accumulator =
                        new PageDispatchIdentity.Accumulator(pkg, winId, false, targetX, targetY);
                collectLiveIdentity(root, 0, accumulator);
                return new LivePageIdentity(
                        true,
                        winId,
                        pkg,
                        accumulator.buildPageKey(),
                        accumulator.getMatchedHitSignature()
                );
            } finally {
                root.recycle();
            }
        } catch (Throwable ignored) {
            return new LivePageIdentity(false, -1, "", "", "");
        } finally {
            try {
                win.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    String resolveCachedHitSignature(
            String sessionHandle,
            int expectedDisplayId,
            String expectedSnapshotId,
            int x,
            int y
    ) {
        if (sessionHandle == null || expectedSnapshotId == null || expectedSnapshotId.isEmpty() || x < 0 || y < 0) {
            return "";
        }
        SessionNodeCache cache = sessionCaches.get(sessionHandle);
        if (cache == null) {
            return "";
        }
        synchronized (cache) {
            if (cache.displayId != expectedDisplayId || !expectedSnapshotId.equals(cache.snapshotId)) {
                return "";
            }
            return PageDispatchIdentity.resolveHitSignature(cache.hitRecords, x, y);
        }
    }

    @SuppressWarnings("deprecation")
    private void collectLiveIdentity(AccessibilityNodeInfo node, int depth, PageDispatchIdentity.Accumulator accumulator) {
        if (node == null || !accumulator.canVisit(depth)) {
            return;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        int childCount = node.getChildCount();
        accumulator.offerNode(
                node.isVisibleToUser(),
                node.isPassword(),
                bounds.left,
                bounds.top,
                bounds.right,
                bounds.bottom,
                node.isEnabled(),
                node.isClickable(),
                node.isLongClickable(),
                node.isCheckable(),
                node.isEditable(),
                childCount,
                node.getClassName(),
                node.getViewIdResourceName(),
                node.getText(),
                node.getContentDescription()
        );
        for (int i = 0; i < childCount && accumulator.canVisit(depth + 1); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                try {
                    collectLiveIdentity(child, depth + 1, accumulator);
                } finally {
                    child.recycle();
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private AccessibilityWindowInfo selectTargetWindow(UiAutomation automation, int displayId) {
        return selectTargetWindow(automation, displayId, -1, -1, null);
    }

    @SuppressWarnings("deprecation")
    private AccessibilityWindowInfo selectTargetWindow(UiAutomation automation, int displayId, int x, int y, boolean[] imeHit) {
        SparseArray<List<AccessibilityWindowInfo>> all = automation.getWindowsOnAllDisplays();
        if (all == null) return null;
        AccessibilityWindowInfo best = null;
        int bestScore = Integer.MIN_VALUE;

        for (int i = 0; i < all.size(); i++) {
            List<AccessibilityWindowInfo> list = all.valueAt(i);
            if (list == null) continue;
            for (AccessibilityWindowInfo w : list) {
                boolean keep = false;
                if (imeHit != null && x >= 0 && y >= 0 && w.getDisplayId() == displayId
                        && w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    Rect keyboard = new Rect();
                    w.getBoundsInScreen(keyboard);
                    if (keyboard.contains(x, y)) imeHit[0] = true;
                }
                if (w.getDisplayId() == displayId && w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    int score = w.getLayer() * 10
                            + (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION ? 1000 : 0)
                            + (w.isActive() ? 200 : 0)
                            + (w.isFocused() ? 100 : 0);
                    if (score > bestScore) {
                        if (best != null) {
                            try {
                                best.recycle();
                            } catch (Throwable ignored) {
                            }
                        }
                        best = w;
                        bestScore = score;
                        keep = true;
                    }
                }
                if (!keep) {
                    try {
                        w.recycle();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return best;
    }

    @SuppressWarnings("deprecation")
    private String collectTree(
            AccessibilityNodeInfo node,
            int depth,
            String snapshotId,
            int displayId,
            int windowId,
            SessionNodeCache cache,
            StringBuilder summary,
            int[] counts,
            PageDispatchIdentity.Accumulator pageAccumulator,
            String parentId
    ) {
        if (counts[0] >= MAX_NODES || depth > MAX_DEPTH) {
            counts[1]++;
            try {
                node.recycle();
            } catch (Throwable ignored) {
            }
            return null;
        }
        String nodeId = snapshotId + "/" + (counts[0]++);
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        int childCount = node.getChildCount();
        boolean isPwd = node.isPassword();
        CharSequence rawClassName = node.getClassName();
        CharSequence rawResId = node.getViewIdResourceName();
        CharSequence rawText = node.getText();
        CharSequence rawDesc = node.getContentDescription();
        pageAccumulator.offerNode(
                node.isVisibleToUser(),
                isPwd,
                bounds.left,
                bounds.top,
                bounds.right,
                bounds.bottom,
                node.isEnabled(),
                node.isClickable(),
                node.isLongClickable(),
                node.isCheckable(),
                node.isEditable(),
                childCount,
                rawClassName,
                rawResId,
                rawText,
                rawDesc
        );
        String text = isPwd ? "[password]" : safeText(rawText, MAX_TEXT);
        String desc = isPwd ? "" : safeText(rawDesc, MAX_TEXT);

        boolean emitted = false;
        if (node.isVisibleToUser()
                && bounds.width() > 0
                && bounds.height() > 0
                && (node.isClickable() || node.isLongClickable() || node.isEditable() || node.isScrollable()
                || node.isCheckable() || node.isChecked() || node.isSelected()
                || !text.isEmpty() || !desc.isEmpty())) {
            int start = summary.length();
            summary.append(nodeId)
                    .append(" role=").append(safeText(rawClassName, 120))
                    .append(" id=").append(safeText(rawResId, 120))
                    .append(" bounds=").append(bounds.toShortString())
                    .append(" enabled=").append(node.isEnabled())
                    .append(" click=").append(node.isClickable())
                    .append(" longClick=").append(node.isLongClickable())
                    .append(" edit=").append(node.isEditable())
                    .append(" scroll=").append(node.isScrollable())
                    .append(" checkable=").append(node.isCheckable())
                    .append(" checked=").append(node.isChecked())
                    .append(" selected=").append(node.isSelected())
                    .append(" focused=").append(node.isFocused())
                    .append(" parent=").append(parentId)
                    .append(" text=").append(safeText(text, 160))
                    .append(" description=").append(safeText(desc, 160))
                    .append('\n');
            if (summary.length() > MAX_SUMMARY_CHARS) {
                summary.setLength(start);
                counts[1]++;
            } else {
                emitted = true;
            }
        }

        // Propagate the nearest emitted ancestor so non-emitted layout wrappers do not break
        // sibling title-to-control association (e.g. Android Preference rows).
        String childParentId = emitted ? nodeId : parentId;
        List<String> childFingerprints = new ArrayList<>();
        for (int i = 0; i < childCount; i++) {
            if (counts[0] >= MAX_NODES) {
                counts[1] += (childCount - i);
                break;
            }
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                String cf = collectTree(child, depth + 1, snapshotId, displayId, windowId, cache, summary, counts, pageAccumulator, childParentId);
                if (cf != null) {
                    childFingerprints.add(cf);
                }
            }
        }

        String fp = computeFingerprint(node, bounds, childFingerprints);
        cache.entries.put(nodeId, new CachedNodeEntry(node, fp, displayId, windowId, bounds));
        return fp;
    }

    /**
     * 在当前虚拟屏会话缓存中执行同源节点动作（含实时 refresh、指纹重验、安全祖先点击与零剪贴板文本写入）。
     */
    NodeActionOutcome performNodeAction(
            String sessionHandle,
            int expectedDisplayId,
            String expectedSnapshotId,
            String nodeId,
            String actionName,
            String text,
            String textMode,
            String scrollDirection
    ) {
        SessionNodeCache cache = sessionCaches.get(sessionHandle);
        if (cache == null) {
            return new NodeActionOutcome(false, "NO_SEMANTIC_CACHE", "当前虚拟屏无有效节点快照，请重新观察。", null);
        }
        synchronized (cache) {
            if (cache.displayId != expectedDisplayId) {
                return new NodeActionOutcome(false, "DISPLAY_MISMATCH", "节点所属屏幕与当前目标不一致，已拒绝。", null);
            }
            if (expectedSnapshotId != null && !expectedSnapshotId.isEmpty() && !expectedSnapshotId.equals(cache.snapshotId)) {
                return new NodeActionOutcome(false, "SNAPSHOT_STALE", "节点引用已过期，请重新观察当前页面。", null);
            }
            CachedNodeEntry entry = cache.entries.get(nodeId);
            if (entry == null) {
                return new NodeActionOutcome(false, "NODE_NOT_FOUND", "当前快照中不存在节点 " + nodeId, null);
            }
            AccessibilityNodeInfo node = entry.node;
            if (!node.refresh()) {
                return new NodeActionOutcome(false, "NODE_GONE", "目标控件已消失，请重新观察。", null);
            }
            if (node.isPassword()) {
                return new NodeActionOutcome(false, "PASSWORD_NODE_BLOCKED", "禁止自动操作密码输入控件，请由用户亲自完成。", null);
            }
            if (!node.isEnabled() || !node.isVisibleToUser()) {
                return new NodeActionOutcome(false, "NODE_UNAVAILABLE", "目标控件当前不可见或不可用。", null);
            }
            Rect liveBounds = new Rect();
            node.getBoundsInScreen(liveBounds);
            String liveFp = computeLiveFingerprint(node, liveBounds);
            if (!entry.fingerprint.startsWith(liveFp + "|c=")) {
                return new NodeActionOutcome(false, "NODE_DRIFTED", "目标控件位置或状态已变化，拒绝旧引用操作。", null);
            }

            boolean ok;
            Rect executedBounds = liveBounds;
            boolean executedOnAncestor = false;
            boolean attemptedA11yAction = true;
            String executedLabel = describeNodeBrief(node);
            boolean isClickAction = "ClickNode".equals(actionName) || "LongClickNode".equals(actionName);
            if ("ClickNode".equals(actionName)) {
                ClickTargetResult res = performClickOrSafeAncestor(node, AccessibilityNodeInfo.ACTION_CLICK, entry.windowId, liveBounds);
                ok = res.ok;
                executedBounds = res.executedBounds;
                executedOnAncestor = res.onAncestor;
                attemptedA11yAction = res.attemptedA11yAction;
                if (!res.label.isEmpty()) executedLabel = res.label;
            } else if ("LongClickNode".equals(actionName)) {
                ClickTargetResult res = performClickOrSafeAncestor(node, AccessibilityNodeInfo.ACTION_LONG_CLICK, entry.windowId, liveBounds);
                ok = res.ok;
                executedBounds = res.executedBounds;
                executedOnAncestor = res.onAncestor;
                attemptedA11yAction = res.attemptedA11yAction;
                if (!res.label.isEmpty()) executedLabel = res.label;
            } else if ("ScrollNode".equals(actionName)) {
                int act = "backward".equalsIgnoreCase(scrollDirection)
                        ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
                ok = node.performAction(act);
            } else if ("SetNodeText".equals(actionName)) {
                if (!node.isEditable()) {
                    return new NodeActionOutcome(false, "NODE_NOT_EDITABLE", "目标控件不支持直接文本编辑。", null);
                }
                ok = performSafeSetText(node, text != null ? text : "", textMode);
            } else {
                return new NodeActionOutcome(false, "UNSUPPORTED_NODE_ACTION", "不支持的节点动作: " + actionName, null);
            }

            cache.clear();
            if (ok) {
                String msg = executedOnAncestor
                        ? "虚拟屏语义节点动作已由唯一安全父容器受理。"
                        : "虚拟屏语义节点动作已受理。";
                return new NodeActionOutcome(true, null, msg, liveBounds, executedBounds, executedOnAncestor, executedLabel, false);
            }
            if (isClickAction && liveBounds.width() > 0 && liveBounds.height() > 0) {
                // Only eligible for single verified touch fallback when ZERO accessibility click was attempted
                // (neither target node nor safe ancestor declares clickable/long-clickable). Zero double-click risk.
                boolean fallbackEligible = !attemptedA11yAction;
                return new NodeActionOutcome(
                        false,
                        "NODE_CLICK_REJECTED_USE_TAP",
                        "目标控件未受理语义点击，请先刷新并确认最新画面与目标位置唯一后，再决定是否改用坐标动作。",
                        liveBounds,
                        liveBounds,
                        false,
                        executedLabel,
                        fallbackEligible
                );
            }
            return new NodeActionOutcome(false, "SYSTEM_REJECTED", "系统拒绝执行该节点动作，请重新观察。", liveBounds);
        }
    }

    /**
     * 在当前虚拟屏上寻找唯一的非密码可编辑节点并执行无剪贴板文本写入（用于 Type 动作优先路径）。
     */
    NodeActionOutcome performTypeOnUniqueEditableNode(String sessionHandle, int expectedDisplayId, String snapshotId, String text, String textMode) {
        SessionNodeCache cache = sessionCaches.get(sessionHandle);
        if (cache == null) {
            return new NodeActionOutcome(false, "NO_SEMANTIC_CACHE", "未检测到当前语义树，无法安全定位输入框。", null);
        }
        synchronized (cache) {
            if (cache.displayId != expectedDisplayId) {
                return new NodeActionOutcome(false, "DISPLAY_MISMATCH", "语义缓存与目标屏幕不一致。", null);
            }
            if (snapshotId == null || snapshotId.isEmpty() || !snapshotId.equals(cache.snapshotId)) {
                return new NodeActionOutcome(false, "SNAPSHOT_STALE", "输入框快照已过期，请重新观察。", null);
            }
            List<CachedNodeEntry> focusedEditable = new ArrayList<>();
            List<CachedNodeEntry> allEditable = new ArrayList<>();
            for (CachedNodeEntry entry : cache.entries.values()) {
                AccessibilityNodeInfo n = entry.node;
                if (!n.isEditable()) continue;
                if (!n.refresh() || n.getWindowId() != cache.windowId) {
                    return new NodeActionOutcome(false, "NODE_GONE", "输入框已变化，请重新观察。", null);
                }
                if (!n.isEditable() || !n.isEnabled() || !n.isVisibleToUser()) continue;
                if (n.isPassword()) {
                    if (n.isFocused()) {
                        return new NodeActionOutcome(false, "PASSWORD_NODE_BLOCKED", "当前聚焦的是密码输入框，请由用户亲自输入。", null);
                    }
                    continue;
                }
                allEditable.add(entry);
                if (n.isFocused()) {
                    focusedEditable.add(entry);
                }
            }
            CachedNodeEntry target = null;
            if (focusedEditable.size() == 1) {
                target = focusedEditable.get(0);
            } else if (focusedEditable.isEmpty() && allEditable.size() == 1) {
                target = allEditable.get(0);
            } else if (allEditable.size() > 1) {
                return new NodeActionOutcome(false, "AMBIGUOUS_EDITABLE_NODES", "页面存在多个可编辑区域，请先明确点击目标输入框或由用户接管。", null);
            } else {
                return new NodeActionOutcome(false, "NO_EDITABLE_NODE", "当前页面未找到可编辑输入框。", null);
            }

            Rect bounds = new Rect();
            target.node.getBoundsInScreen(bounds);
            if (!target.fingerprint.startsWith(computeLiveFingerprint(target.node, bounds) + "|c=")) {
                return new NodeActionOutcome(false, "NODE_DRIFTED", "输入框状态已变化，请重新观察。", null);
            }
            boolean ok = performSafeSetText(target.node, text != null ? text : "", textMode);
            cache.clear();
            return ok
                    ? new NodeActionOutcome(true, null, "已通过无剪贴板语义通道完成文本写入。", bounds)
                    : new NodeActionOutcome(false, "SET_TEXT_REJECTED", "输入框拒绝直接文本写入，原内容未被破坏。", bounds);
        }
    }

    /**
     * 零剪贴板文本写入：
     * - 检查 isShowingHintText()，避免把输入拼在占位提示词后面；
     * - 兼容空输入框 selection=-1 边界；
     * - 支持 replace / insert / clear，并在写入后恢复光标。
     */
    private boolean performSafeSetText(AccessibilityNodeInfo node, String incoming, String mode) {
        if (!node.isFocused()) {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            node.refresh();
        }
        String normalizedMode = mode != null ? mode.trim().toLowerCase() : "replace";
        String nextText;
        int nextCaret;

        if ("clear".equals(normalizedMode)) {
            nextText = "";
            nextCaret = 0;
        } else if ("insert".equals(normalizedMode)) {
            boolean showingHint = Build.VERSION.SDK_INT >= 26 && node.isShowingHintText();
            CharSequence rawExisting = showingHint ? "" : node.getText();
            String existing = rawExisting != null ? rawExisting.toString() : "";
            int start;
            int end;
            if (existing.isEmpty()) {
                start = 0;
                end = 0;
            } else {
                int selStart = node.getTextSelectionStart();
                int selEnd = node.getTextSelectionEnd();
                if (selStart < 0 || selEnd < 0) {
                    start = existing.length();
                    end = existing.length();
                } else {
                    start = Math.max(0, Math.min(existing.length(), Math.min(selStart, selEnd)));
                    end = Math.max(0, Math.min(existing.length(), Math.max(selStart, selEnd)));
                }
                // 避免在 UTF-16 代理对中间切断 Emoji
                if (start > 0 && start < existing.length() && Character.isLowSurrogate(existing.charAt(start))) {
                    start--;
                }
                if (end > 0 && end < existing.length() && Character.isLowSurrogate(existing.charAt(end))) {
                    end++;
                }
            }
            nextText = existing.substring(0, start) + incoming + existing.substring(end);
            nextCaret = start + incoming.length();
        } else {
            nextText = incoming;
            nextCaret = incoming.length();
        }

        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, nextText);
        boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (ok && node.refresh()) {
            int curStart = node.getTextSelectionStart();
            int curEnd = node.getTextSelectionEnd();
            if (curStart != nextCaret || curEnd != nextCaret) {
                Bundle sel = new Bundle();
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, nextCaret);
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, nextCaret);
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
            }
        }
        return ok;
    }

    @SuppressWarnings("deprecation")
    private ClickTargetResult performClickOrSafeAncestor(
            AccessibilityNodeInfo node,
            int action,
            int expectedWindowId,
            Rect requestedBounds
    ) {
        boolean directlySupported = (action == AccessibilityNodeInfo.ACTION_CLICK && node.isClickable())
                || (action == AccessibilityNodeInfo.ACTION_LONG_CLICK && node.isLongClickable());
        if (directlySupported) {
            boolean ok = node.performAction(action, null);
            return new ClickTargetResult(ok, requestedBounds, false, describeNodeBrief(node), true);
        }
        AccessibilityNodeInfo current = node.getParent();
        int depth = 0;
        while (current != null && depth < MAX_CLICK_ANCESTOR_DEPTH) {
            AccessibilityNodeInfo candidate = current;
            current = null;
            try {
                if (candidate.getWindowId() != expectedWindowId || candidate.isPassword()) {
                    return new ClickTargetResult(false, requestedBounds, false, "", false);
                }
                boolean canHandle = candidate.isEnabled() && candidate.isVisibleToUser()
                        && ((action == AccessibilityNodeInfo.ACTION_CLICK && candidate.isClickable())
                        || (action == AccessibilityNodeInfo.ACTION_LONG_CLICK && candidate.isLongClickable()));
                if (canHandle) {
                    // 安全守卫：若祖先容器内存在多个独立可点击或内嵌开关子控件，拒绝向上冒泡到父容器，
                    // 允许外层在未发送任何语义点击的前提下精确触控目标子节点中心。
                    if (countInteractiveChildren(candidate) > 1) {
                        return new ClickTargetResult(false, requestedBounds, false, describeNodeBrief(node), false);
                    }
                    Rect ancestorBounds = new Rect();
                    candidate.getBoundsInScreen(ancestorBounds);
                    boolean ok = candidate.performAction(action, null);
                    return new ClickTargetResult(
                            ok,
                            ancestorBounds.isEmpty() ? requestedBounds : ancestorBounds,
                            true,
                            describeNodeBrief(candidate),
                            true
                    );
                }
                current = candidate.getParent();
                depth++;
            } finally {
                candidate.recycle();
            }
        }
        if (current != null) {
            current.recycle();
        }
        return new ClickTargetResult(false, requestedBounds, false, describeNodeBrief(node), false);
    }

    static int[] clipBoundsToDisplayInts(int left, int top, int right, int bottom, int displayWidth, int displayHeight) {
        if (displayWidth <= 0 || displayHeight <= 0) return null;
        int l = Math.max(0, left);
        int t = Math.max(0, top);
        int r = Math.min(displayWidth, right);
        int b = Math.min(displayHeight, bottom);
        if (r <= l || b <= t) return null;
        return new int[]{l, t, r, b};
    }

    static Rect clipBoundsToDisplay(Rect bounds, int displayWidth, int displayHeight) {
        if (bounds == null) return null;
        int[] clipped = clipBoundsToDisplayInts(bounds.left, bounds.top, bounds.right, bounds.bottom, displayWidth, displayHeight);
        if (clipped == null) return null;
        return new Rect(clipped[0], clipped[1], clipped[2], clipped[3]);
    }

    @SuppressWarnings("deprecation")
    private int countInteractiveChildren(AccessibilityNodeInfo parent) {
        int interactive = 0;
        int total = parent.getChildCount();
        for (int i = 0; i < total; i++) {
            AccessibilityNodeInfo child = parent.getChild(i);
            if (child != null) {
                try {
                    if (child.isVisibleToUser() && (child.isClickable() || child.isCheckable() || child.isEditable())) {
                        interactive++;
                    }
                } finally {
                    child.recycle();
                }
            }
        }
        return interactive;
    }

    private static String describeNodeBrief(AccessibilityNodeInfo node) {
        if (node == null || node.isPassword()) return "";
        String t = safeText(node.getText(), 48);
        if (!t.isEmpty()) return t;
        String d = safeText(node.getContentDescription(), 48);
        if (!d.isEmpty()) return d;
        return safeText(node.getViewIdResourceName(), 48);
    }

    void clearSessionCache(String sessionHandle) {
        SessionNodeCache cache = sessionCaches.remove(sessionHandle);
        if (cache != null) {
            synchronized (cache) {
                cache.clear();
            }
        }
    }

    void shutdown() {
        for (String key : new ArrayList<>(sessionCaches.keySet())) {
            clearSessionCache(key);
        }
        synchronized (connectionLock) {
            if (uiAutomation != null) {
                destroyAutomationQuietly(uiAutomation);
                uiAutomation = null;
            }
            if (workerThread != null) {
                workerThread.quitSafely();
                workerThread = null;
            }
        }
    }

    private static void clearAutomationCache(UiAutomation automation, AccessibilityNodeInfo root) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Method clearCache = UiAutomation.class.getMethod("clearCache");
                clearCache.invoke(automation);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            root.refresh();
        } catch (Throwable ignored) {
        }
    }

    private static void destroyAutomationQuietly(UiAutomation automation) {
        try {
            for (Method method : UiAutomation.class.getDeclaredMethods()) {
                if ("destroy".equals(method.getName()) && method.getParameterCount() == 0) {
                    method.setAccessible(true);
                    method.invoke(automation);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 增强实时节点指纹：纳入文本摘要、无障碍描述与 checkable/checked/selected 状态，
     * 防止同位置列表项复用、标签更换或单选/开关状态已变化时仍放行旧引用。
     */
    private static String computeLiveFingerprint(AccessibilityNodeInfo node, Rect bounds) {
        String textPart = node.isPassword() ? "[pwd]" : safeText(node.getText(), 64);
        String descPart = node.isPassword() ? "" : safeText(node.getContentDescription(), 64);
        return safeText(node.getClassName(), 80) + "|"
                + safeText(node.getViewIdResourceName(), 80) + "|"
                + bounds.left + "," + bounds.top + "," + bounds.right + "," + bounds.bottom + "|"
                + node.isEnabled() + "|" + node.isClickable() + "|" + node.isEditable() + "|"
                + node.isCheckable() + "|" + node.isChecked() + "|" + node.isSelected() + "|"
                + textPart + "|" + descPart;
    }

    private static String computeFingerprint(AccessibilityNodeInfo node, Rect bounds, List<String> childFps) {
        return computeLiveFingerprint(node, bounds) + "|c=" + childFps.size();
    }

    private static String safeText(CharSequence raw, int maxLen) {
        if (raw == null) return "";
        String s = raw.toString().replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
