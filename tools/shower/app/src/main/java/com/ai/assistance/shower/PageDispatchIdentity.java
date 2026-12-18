package com.ai.assistance.shower;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Shower 服务端唯一的页面派发身份与目标命中校验器（纯 Java，无 Android 运行时依赖）：
 * - 统一 observeDisplay 与 peekLivePageIdentity 的节点遍历上限、可见性、密码脱敏、地标截断与易变数字过滤规则；
 * - 直接消费结构化节点属性，禁止从展示摘要字符串反解字段；
 * - 为坐标动作提供同快照下的目标命中签名与遮挡/漂移发前校验。
 */
final class PageDispatchIdentity {

    static final int MAX_TRAVERSAL_DEPTH = 40;
    static final int MAX_VISITED_NODES = 600;
    static final int MAX_LANDMARKS = 18;
    static final int MAX_TOKEN_LENGTH = 64;
    static final int MAX_RESOURCE_ID_LENGTH = 80;
    static final int MAX_CLASS_LENGTH = 80;

    private static final long FNV64_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV64_PRIME = 0x100000001b3L;

    private PageDispatchIdentity() {
    }

    static final class HitNodeRecord {
        final int left;
        final int top;
        final int right;
        final int bottom;
        final String signature;

        HitNodeRecord(int left, int top, int right, int bottom, String signature) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.signature = signature;
        }

        boolean contains(int x, int y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    static final class PreDispatchDecision {
        final boolean allowed;
        final String reasonCode;
        final String failureStage;
        final String humanMessage;

        private PreDispatchDecision(boolean allowed, String reasonCode, String failureStage, String humanMessage) {
            this.allowed = allowed;
            this.reasonCode = reasonCode;
            this.failureStage = failureStage;
            this.humanMessage = humanMessage;
        }

        static PreDispatchDecision allow() {
            return new PreDispatchDecision(true, null, null, "");
        }

        static PreDispatchDecision reject(String reasonCode, String failureStage, String humanMessage) {
            return new PreDispatchDecision(false, reasonCode, failureStage, humanMessage);
        }
    }

    /**
     * 结构化前序遍历累积器：observeDisplay 与 peekLivePageIdentity 共用同一份判定与计数边界。
     */
    static final class Accumulator {
        private final String packageName;
        private final int windowId;
        private final boolean collectHitRecords;
        private final int targetX;
        private final int targetY;
        private final boolean trackTargetHit;

        private int visitedNodes = 0;
        private final List<String> landmarks = new ArrayList<>(MAX_LANDMARKS);
        private final List<HitNodeRecord> hitRecords;
        private String matchedHitSignature = "";

        Accumulator(String packageName, int windowId, boolean collectHitRecords, int targetX, int targetY) {
            this.packageName = normalizeField(packageName, 128);
            this.windowId = windowId;
            this.collectHitRecords = collectHitRecords;
            this.targetX = targetX;
            this.targetY = targetY;
            this.trackTargetHit = targetX >= 0 && targetY >= 0;
            this.hitRecords = collectHitRecords ? new ArrayList<>() : null;
        }

        boolean canVisit(int depth) {
            if (visitedNodes >= MAX_VISITED_NODES || depth > MAX_TRAVERSAL_DEPTH) {
                return false;
            }
            if (!collectHitRecords && !trackTargetHit && landmarks.size() >= MAX_LANDMARKS) {
                return false;
            }
            return true;
        }

        void offerNode(
                boolean visibleToUser,
                boolean password,
                int left,
                int top,
                int right,
                int bottom,
                boolean enabled,
                boolean clickable,
                boolean longClickable,
                boolean checkable,
                boolean editable,
                int childCount,
                CharSequence rawClassName,
                CharSequence rawResourceId,
                CharSequence rawText,
                CharSequence rawDescription
        ) {
            visitedNodes++;
            if (!visibleToUser || right <= left || bottom <= top) {
                return;
            }

            String normText = password ? "" : normalizeField(rawText, MAX_TOKEN_LENGTH);
            String normDesc = password ? "" : normalizeField(rawDescription, MAX_TOKEN_LENGTH);
            String normResId = normalizeField(rawResourceId, MAX_RESOURCE_ID_LENGTH);

            if (!password && landmarks.size() < MAX_LANDMARKS) {
                String token = selectLandmarkToken(normText, normDesc, normResId);
                if (!token.isEmpty()) {
                    landmarks.add(token);
                }
            }

            // 命中目标筛选：叶子节点必然参与；容器节点仅在具备交互或明确可见文本/描述时才参与遮挡判定，
            // 避免全屏透明布局容器误遮挡下层按钮，同时能准确捕获同窗弹窗/遮罩层。
            boolean hitEligible = childCount <= 0
                    || clickable
                    || longClickable
                    || checkable
                    || editable
                    || !normText.isEmpty()
                    || !normDesc.isEmpty();

            if (!hitEligible) {
                return;
            }

            boolean needHitSig = collectHitRecords || (trackTargetHit && targetX >= left && targetX < right && targetY >= top && targetY < bottom);
            if (!needHitSig) {
                return;
            }

            String normClass = normalizeField(rawClassName, MAX_CLASS_LENGTH);
            String hitText = password ? "[pwd]" : normText;
            String hitDesc = password ? "" : normDesc;
            String sig = buildHitSignature(
                    normClass,
                    normResId,
                    left,
                    top,
                    right,
                    bottom,
                    enabled,
                    clickable,
                    checkable,
                    editable,
                    hitText,
                    hitDesc
            );
            if (collectHitRecords && hitRecords != null) {
                hitRecords.add(new HitNodeRecord(left, top, right, bottom, sig));
            }
            if (trackTargetHit && targetX >= left && targetX < right && targetY >= top && targetY < bottom) {
                // 前序遍历中子节点与后绘兄弟（同窗弹窗/遮罩）晚于父节点与下层兄弟，后覆盖先即命中顶层目标。
                matchedHitSignature = sig;
            }
        }

        String buildPageKey() {
            StringBuilder canonical = new StringBuilder(128);
            appendLengthPrefixed(canonical, packageName);
            canonical.append('|').append(windowId).append('|').append(landmarks.size());
            for (String token : landmarks) {
                canonical.append('|');
                appendLengthPrefixed(canonical, token);
            }
            return packageName + "#" + windowId + "#" + computeStableHexHash(canonical.toString());
        }

        List<HitNodeRecord> getHitRecords() {
            return hitRecords != null ? hitRecords : new ArrayList<>();
        }

        String getMatchedHitSignature() {
            return matchedHitSignature;
        }
    }

    static String resolveHitSignature(List<HitNodeRecord> records, int x, int y) {
        if (records == null || records.isEmpty() || x < 0 || y < 0) {
            return "";
        }
        String matched = "";
        for (int i = 0; i < records.size(); i++) {
            HitNodeRecord r = records.get(i);
            if (r.contains(x, y)) {
                matched = r.signature;
            }
        }
        return matched;
    }

    static PreDispatchDecision evaluatePreDispatch(
            String expectedPackage,
            int expectedWindowId,
            String expectedPageKey,
            String expectedHitSignature,
            boolean liveAvailable,
            String livePackage,
            int liveWindowId,
            String livePageKey,
            String liveHitSignature
    ) {
        // A missing live tree cannot validate a previously identified target.
        if (!liveAvailable || (expectedWindowId > 0 && liveWindowId <= 0)
                || (expectedPackage != null && !expectedPackage.trim().isEmpty() && (livePackage == null || livePackage.trim().isEmpty()))
                || (expectedPageKey != null && !expectedPageKey.trim().isEmpty() && (livePageKey == null || livePageKey.trim().isEmpty()))) {
            return PreDispatchDecision.reject("LIVE_IDENTITY_UNAVAILABLE", "PRE_VERIFY",
                    "当前无法核实窗口或目标，未发送输入，请重新观察。");
        }
        String expPkg = expectedPackage != null ? expectedPackage.trim() : "";
        String curPkg = livePackage != null ? livePackage.trim() : "";
        if (!expPkg.isEmpty() && !curPkg.isEmpty() && !expPkg.equals(curPkg)) {
            return PreDispatchDecision.reject(
                    "WINDOW_PACKAGE_CHANGED",
                    "PRE_VERIFY",
                    "执行前检测到虚拟屏前台应用已切换，旧提案已丢弃，请重新观察。"
            );
        }
        if (expectedWindowId > 0 && liveWindowId > 0 && expectedWindowId != liveWindowId) {
            return PreDispatchDecision.reject(
                    "WINDOW_ID_CHANGED",
                    "PRE_VERIFY",
                    "执行前检测到虚拟屏窗口已变更（如弹窗或转场），旧提案已丢弃，请重新观察。"
            );
        }
        String expKey = expectedPageKey != null ? expectedPageKey.trim() : "";
        String curKey = livePageKey != null ? livePageKey.trim() : "";
        if (!expKey.isEmpty() && !curKey.isEmpty() && !expKey.equals(curKey)) {
            return PreDispatchDecision.reject(
                    "PAGE_CHANGED_BEFORE_SEND",
                    "PRE_VERIFY",
                    "执行前检测到同窗口内页面已切换，已阻止旧页面动作落地。"
            );
        }
        String expHit = expectedHitSignature != null ? expectedHitSignature.trim() : "";
        if (!expHit.isEmpty()) {
            String curHit = liveHitSignature != null ? liveHitSignature.trim() : "";
            if (curHit.isEmpty() || !expHit.equals(curHit)) {
                return PreDispatchDecision.reject(
                        "TARGET_DRIFTED_BEFORE_SEND",
                        "PRE_VERIFY_TARGET",
                        "执行前检测到目标控件已漂移或被遮挡，已阻止旧坐标点击落地。"
                );
            }
        }
        return PreDispatchDecision.allow();
    }

    static String selectLandmarkToken(String normText, String normDesc, String normResId) {
        if (!normText.isEmpty() && !isVolatileNumericOrClock(normText)) {
            return "t:" + normText;
        }
        if (!normDesc.isEmpty() && !isVolatileNumericOrClock(normDesc)) {
            return "d:" + normDesc;
        }
        if (!normResId.isEmpty()) {
            return "r:" + normResId;
        }
        return "";
    }

    static boolean isVolatileNumericOrClock(String s) {
        if (s == null || s.isEmpty() || s.length() > 28) {
            return false;
        }
        boolean hasDigit = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c)) {
                hasDigit = true;
            } else if (".,:+-×÷*/%=()% ".indexOf(c) < 0) {
                return false;
            }
        }
        return hasDigit;
    }

    static String normalizeField(CharSequence raw, int maxLen) {
        if (raw == null) {
            return "";
        }
        String s = raw.toString().replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private static String buildHitSignature(
            String normClass,
            String normResId,
            int left,
            int top,
            int right,
            int bottom,
            boolean enabled,
            boolean clickable,
            boolean checkable,
            boolean editable,
            String hitText,
            String hitDesc
    ) {
        StringBuilder sb = new StringBuilder(128);
        appendLengthPrefixed(sb, normClass);
        sb.append('|');
        appendLengthPrefixed(sb, normResId);
        sb.append('|').append(left).append(',').append(top).append(',').append(right).append(',').append(bottom);
        sb.append('|').append(enabled ? '1' : '0')
                .append(clickable ? '1' : '0')
                .append(checkable ? '1' : '0')
                .append(editable ? '1' : '0');
        sb.append('|');
        appendLengthPrefixed(sb, hitText);
        sb.append('|');
        appendLengthPrefixed(sb, hitDesc);
        return computeStableHexHash(sb.toString());
    }

    private static void appendLengthPrefixed(StringBuilder out, String value) {
        out.append(value.length()).append(':').append(value);
    }

    private static String computeStableHexHash(String input) {
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                int v = hash[i] & 0xFF;
                if (v < 16) hex.append('0');
                hex.append(Integer.toHexString(v));
            }
            return hex.toString();
        } catch (Throwable ignored) {
            long h = FNV64_OFFSET_BASIS;
            for (byte b : bytes) {
                h ^= (b & 0xFFL);
                h *= FNV64_PRIME;
            }
            return Long.toHexString(h);
        }
    }
}
