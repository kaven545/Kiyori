package com.ai.assistance.shower;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/**
 * 批次 0 / 批次 1 行为回放回归测试：
 * 直接验证 Shower 服务端生产类 {@link PageDispatchIdentity} 在 observe 与 peekLive 双路径下的一致性、
 * 同页放行、真换页拦截、同标题换列表及同窗弹窗遮挡零注入拦截。
 */
public class PageDispatchIdentityTest {
    @Test
    public void absentLiveIdentityDoesNotAuthorizeSnapshotInput() {
        for (boolean available : new boolean[]{false, true}) {
            PageDispatchIdentity.PreDispatchDecision result = PageDispatchIdentity.evaluatePreDispatch(
                    "demo", 11, "old", "key", available, "", 0, "", "");
            assertFalse(result.allowed);
            assertEquals("LIVE_IDENTITY_UNAVAILABLE", result.reasonCode);
        }
    }

    private static final class FakeNode {
        final boolean visible;
        final boolean password;
        final int left;
        final int top;
        final int right;
        final int bottom;
        final boolean enabled;
        final boolean clickable;
        final boolean longClickable;
        final boolean checkable;
        final boolean editable;
        final String className;
        final String resourceId;
        final String text;
        final String description;
        final List<FakeNode> children = new ArrayList<>();

        FakeNode(
                String className,
                String resourceId,
                String text,
                String description,
                int left,
                int top,
                int right,
                int bottom,
                boolean clickable,
                boolean visible,
                boolean password
        ) {
            this.className = className;
            this.resourceId = resourceId;
            this.text = text;
            this.description = description;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.enabled = true;
            this.clickable = clickable;
            this.longClickable = false;
            this.checkable = false;
            this.editable = false;
            this.visible = visible;
            this.password = password;
        }

        FakeNode add(FakeNode child) {
            children.add(child);
            return this;
        }
    }

    private static FakeNode leaf(String text, int left, int top, int right, int bottom) {
        return new FakeNode("android.widget.TextView", "", text, "", left, top, right, bottom, true, true, false);
    }

    private static void traverseObserve(FakeNode node, int depth, PageDispatchIdentity.Accumulator acc) {
        if (node == null || !acc.canVisit(depth)) {
            return;
        }
        acc.offerNode(
                node.visible,
                node.password,
                node.left,
                node.top,
                node.right,
                node.bottom,
                node.enabled,
                node.clickable,
                node.longClickable,
                node.checkable,
                node.editable,
                node.children.size(),
                node.className,
                node.resourceId,
                node.text,
                node.description
        );
        for (FakeNode child : node.children) {
            if (!acc.canVisit(depth + 1)) {
                break;
            }
            traverseObserve(child, depth + 1, acc);
        }
    }

    private static PageDispatchIdentity.Accumulator simulateObserve(String pkg, int winId, FakeNode root) {
        PageDispatchIdentity.Accumulator acc = new PageDispatchIdentity.Accumulator(pkg, winId, true, -1, -1);
        traverseObserve(root, 0, acc);
        return acc;
    }

    private static PageDispatchIdentity.Accumulator simulateLivePeek(
            String pkg,
            int winId,
            FakeNode root,
            int targetX,
            int targetY
    ) {
        PageDispatchIdentity.Accumulator acc = new PageDispatchIdentity.Accumulator(pkg, winId, false, targetX, targetY);
        traverseObserve(root, 0, acc);
        return acc;
    }

    private static PageDispatchIdentity.PreDispatchDecision dispatchWithInjectionCounter(
            String expectedPkg,
            int expectedWinId,
            String expectedPageKey,
            String expectedHitSig,
            String livePkg,
            int liveWinId,
            String livePageKey,
            String liveHitSig,
            AtomicInteger injectionCount
    ) {
        PageDispatchIdentity.PreDispatchDecision decision = PageDispatchIdentity.evaluatePreDispatch(
                expectedPkg,
                expectedWinId,
                expectedPageKey,
                expectedHitSig,
                true,
                livePkg,
                liveWinId,
                livePageKey,
                liveHitSig
        );
        if (decision.allowed) {
            injectionCount.incrementAndGet();
        }
        return decision;
    }

    @Test
    public void samePageSixReproSamplesPassPreDispatch() {
        String[][] cases = new String[][] {
                {"Settings"},
                {"A", "A"},
                {"1"},
                {"1", "Save"},
                {"Save", "1"},
                {"Save", "2"},
        };

        String saveWith1Key = null;
        String saveWith2Key = null;

        for (String[] labels : cases) {
            FakeNode root = new FakeNode("android.widget.FrameLayout", "", "", "", 0, 0, 720, 1120, false, true, false);
            int y = 100;
            for (String label : labels) {
                root.add(leaf(label, 40, y, 680, y + 80));
                y += 100;
            }

            PageDispatchIdentity.Accumulator obs = simulateObserve("demo", 7, root);
            PageDispatchIdentity.Accumulator live = simulateLivePeek("demo", 7, root, 100, 140);

            String obsKey = obs.buildPageKey();
            String liveKey = live.buildPageKey();
            assertEquals("Observe and live peek must agree for sample", obsKey, liveKey);

            String expectedHit = PageDispatchIdentity.resolveHitSignature(obs.getHitRecords(), 100, 140);
            AtomicInteger injections = new AtomicInteger(0);
            PageDispatchIdentity.PreDispatchDecision decision = dispatchWithInjectionCounter(
                    "demo", 7, obsKey, expectedHit,
                    "demo", 7, liveKey, live.getMatchedHitSignature(),
                    injections
            );
            assertTrue("Same page action must be allowed", decision.allowed);
            assertEquals(1, injections.get());

            if (labels.length == 2 && "Save".equals(labels[0]) && "1".equals(labels[1])) {
                saveWith1Key = obsKey;
            }
            if (labels.length == 2 && "Save".equals(labels[0]) && "2".equals(labels[1])) {
                saveWith2Key = obsKey;
            }
        }

        // 动态纯数字读数变化（Save/1 -> Save/2）不应触发伪换页
        assertEquals(saveWith1Key, saveWith2Key);
    }

    @Test
    public void structuredFieldsPreventInjectionOfFieldNamesAndSupportDeepUnicodeResIdPassword() {
        FakeNode root = new FakeNode("android.widget.FrameLayout", "", "", "", 0, 0, 720, 1120, false, true, false);
        root.add(new FakeNode(
                "android.widget.TextView",
                "com.demo:id/weird",
                "status text=fake description=evil id=x bounds=[0,0][1,1];|",
                "",
                20, 40, 680, 120, true, true, false
        ));
        root.add(new FakeNode(
                "android.widget.ImageButton",
                "com.demo:id/only_res_id",
                "",
                "",
                20, 140, 120, 220, true, true, false
        ));
        root.add(new FakeNode(
                "android.widget.EditText",
                "com.demo:id/pwd",
                "SecretPass123",
                "password field",
                20, 240, 680, 320, true, true, true
        ));
        root.add(leaf("設定 · الإعدادات · 🔥 保存", 20, 340, 680, 420));

        // 构造深度 24 的嵌套子树（超过旧轻量遍历 14 层上限）
        FakeNode deepCursor = root;
        for (int i = 0; i < 24; i++) {
            FakeNode wrapper = new FakeNode("android.widget.LinearLayout", "", "", "", 0, 440, 720, 900, false, true, false);
            deepCursor.add(wrapper);
            deepCursor = wrapper;
        }
        deepCursor.add(leaf("深层确认按钮", 40, 500, 680, 580));

        PageDispatchIdentity.Accumulator obs = simulateObserve("com.demo", 19, root);
        PageDispatchIdentity.Accumulator live = simulateLivePeek("com.demo", 19, root, 100, 540);

        assertEquals(obs.buildPageKey(), live.buildPageKey());
        String expectedHit = PageDispatchIdentity.resolveHitSignature(obs.getHitRecords(), 100, 540);
        assertFalse(expectedHit.isEmpty());
        assertEquals(expectedHit, live.getMatchedHitSignature());
    }

    @Test
    public void blankToLoadedAndRealPageOrWindowChangesRejectWithZeroInjection() {
        FakeNode blankRoot = new FakeNode("android.widget.FrameLayout", "", "", "", 0, 0, 720, 1120, false, true, false);
        FakeNode loadedRoot = new FakeNode("android.widget.FrameLayout", "", "", "", 0, 0, 720, 1120, false, true, false)
                .add(leaf("设置", 40, 60, 400, 120))
                .add(leaf("按比例计算", 40, 200, 680, 280));
        FakeNode otherPageRoot = new FakeNode("android.widget.FrameLayout", "", "", "", 0, 0, 720, 1120, false, true, false)
                .add(leaf("关于计算器", 40, 60, 400, 120))
                .add(leaf("版本信息", 40, 200, 680, 280));

        PageDispatchIdentity.Accumulator blankObs = simulateObserve("com.calc", 11, blankRoot);
        PageDispatchIdentity.Accumulator blankLive = simulateLivePeek("com.calc", 11, blankRoot, -1, -1);
        assertEquals(blankObs.buildPageKey(), blankLive.buildPageKey());

        PageDispatchIdentity.Accumulator loadedObs = simulateObserve("com.calc", 11, loadedRoot);
        PageDispatchIdentity.Accumulator otherLive = simulateLivePeek("com.calc", 11, otherPageRoot, 100, 240);

        // 1. 空白页 -> 加载完成页必须拒绝且零注入
        AtomicInteger injections = new AtomicInteger(0);
        PageDispatchIdentity.PreDispatchDecision d1 = dispatchWithInjectionCounter(
                "com.calc", 11, blankObs.buildPageKey(), "",
                "com.calc", 11, loadedObs.buildPageKey(), "",
                injections
        );
        assertFalse(d1.allowed);
        assertEquals("PAGE_CHANGED_BEFORE_SEND", d1.reasonCode);
        assertEquals(0, injections.get());

        // 2. 同窗口真实换页必须拒绝且零注入
        PageDispatchIdentity.PreDispatchDecision d2 = dispatchWithInjectionCounter(
                "com.calc", 11, loadedObs.buildPageKey(), "",
                "com.calc", 11, otherLive.buildPageKey(), "",
                injections
        );
        assertFalse(d2.allowed);
        assertEquals("PAGE_CHANGED_BEFORE_SEND", d2.reasonCode);
        assertEquals(0, injections.get());

        // 3. 新弹窗窗口（windowId 变更）必须拒绝且零注入
        PageDispatchIdentity.PreDispatchDecision d3 = dispatchWithInjectionCounter(
                "com.calc", 11, loadedObs.buildPageKey(), "",
                "com.calc", 25, loadedObs.buildPageKey(), "",
                injections
        );
        assertFalse(d3.allowed);
        assertEquals("WINDOW_ID_CHANGED", d3.reasonCode);
        assertEquals(0, injections.get());

        // 4. 前台应用切换（packageName 变更）必须拒绝且零注入
        PageDispatchIdentity.PreDispatchDecision d4 = dispatchWithInjectionCounter(
                "com.calc", 11, loadedObs.buildPageKey(), "",
                "com.other.app", 11, loadedObs.buildPageKey(), "",
                injections
        );
        assertFalse(d4.allowed);
        assertEquals("WINDOW_PACKAGE_CHANGED", d4.reasonCode);
        assertEquals(0, injections.get());
    }

    @Test
    public void sameTop18HeaderLandmarksWithSwappedListItemRejectsTargetDrift() {
        FakeNode beforeRoot = buildHeader18WithListRow("条目 A");
        FakeNode afterRoot = buildHeader18WithListRow("条目 B");

        PageDispatchIdentity.Accumulator obs = simulateObserve("com.list", 31, beforeRoot);
        PageDispatchIdentity.Accumulator liveSame = simulateLivePeek("com.list", 31, beforeRoot, 200, 820);
        PageDispatchIdentity.Accumulator liveSwapped = simulateLivePeek("com.list", 31, afterRoot, 200, 820);

        // 前 18 个地标完全一致，因此 pageKey 相同
        assertEquals(obs.buildPageKey(), liveSwapped.buildPageKey());
        String expectedHit = PageDispatchIdentity.resolveHitSignature(obs.getHitRecords(), 200, 820);
        assertFalse(expectedHit.isEmpty());

        // 未换列表时放行
        AtomicInteger sameInjections = new AtomicInteger(0);
        PageDispatchIdentity.PreDispatchDecision allow = dispatchWithInjectionCounter(
                "com.list", 31, obs.buildPageKey(), expectedHit,
                "com.list", 31, liveSame.buildPageKey(), liveSame.getMatchedHitSignature(),
                sameInjections
        );
        assertTrue(allow.allowed);
        assertEquals(1, sameInjections.get());

        // 同标题换列表时即使 pageKey 相同，目标命中签名变化仍必须拦截且零注入
        AtomicInteger swappedInjections = new AtomicInteger(0);
        PageDispatchIdentity.PreDispatchDecision reject = dispatchWithInjectionCounter(
                "com.list", 31, obs.buildPageKey(), expectedHit,
                "com.list", 31, liveSwapped.buildPageKey(), liveSwapped.getMatchedHitSignature(),
                swappedInjections
        );
        assertFalse(reject.allowed);
        assertEquals("TARGET_DRIFTED_BEFORE_SEND", reject.reasonCode);
        assertEquals("PRE_VERIFY_TARGET", reject.failureStage);
        assertEquals(0, swappedInjections.get());
    }

    @Test
    public void inWindowPopupOcclusionRejectsWhileTransparentWrapperDoesNotFalseReject() {
        // 含全屏透明非交互容器的正常页面（容器不应误遮挡下层按钮）
        FakeNode normalRoot = buildHeader18WithListRow("立即保存");
        FakeNode transparentOverlayContainer = new FakeNode(
                "android.widget.FrameLayout", "com.app:id/overlay_host", "", "", 0, 0, 720, 1120, false, true, false
        );
        transparentOverlayContainer.add(leaf("角落悬浮球", 620, 980, 700, 1060));
        normalRoot.add(transparentOverlayContainer);

        PageDispatchIdentity.Accumulator obs = simulateObserve("com.app", 41, normalRoot);
        PageDispatchIdentity.Accumulator liveSame = simulateLivePeek("com.app", 41, normalRoot, 200, 820);
        String expectedHit = PageDispatchIdentity.resolveHitSignature(obs.getHitRecords(), 200, 820);
        assertEquals(expectedHit, liveSame.getMatchedHitSignature());

        // 同窗口弹出遮挡层（可点击蒙层 + 对话框按钮）盖住 (200, 820)
        FakeNode occludedRoot = buildHeader18WithListRow("立即保存");
        FakeNode modalScrim = new FakeNode(
                "android.view.View", "com.app:id/dialog_scrim", "", "", 0, 0, 720, 1120, true, true, false
        );
        occludedRoot.add(modalScrim);
        occludedRoot.add(leaf("广告弹窗关闭", 100, 780, 620, 900));

        PageDispatchIdentity.Accumulator liveOccluded = simulateLivePeek("com.app", 41, occludedRoot, 200, 820);
        assertNotEquals(expectedHit, liveOccluded.getMatchedHitSignature());

        AtomicInteger injections = new AtomicInteger(0);
        PageDispatchIdentity.PreDispatchDecision reject = dispatchWithInjectionCounter(
                "com.app", 41, obs.buildPageKey(), expectedHit,
                "com.app", 41, liveOccluded.buildPageKey(), liveOccluded.getMatchedHitSignature(),
                injections
        );
        assertFalse(reject.allowed);
        assertEquals("TARGET_DRIFTED_BEFORE_SEND", reject.reasonCode);
        assertEquals(0, injections.get());
    }

    private static FakeNode buildHeader18WithListRow(String rowLabel) {
        FakeNode root = new FakeNode("android.widget.FrameLayout", "", "", "", 0, 0, 720, 1120, false, true, false);
        for (int i = 0; i < 18; i++) {
            root.add(leaf("标题地标_" + i, 10 + (i % 6) * 110, 20 + (i / 6) * 50, 110 + (i % 6) * 110, 60 + (i / 6) * 50));
        }
        root.add(leaf(rowLabel, 40, 780, 680, 860));
        return root;
    }
}
