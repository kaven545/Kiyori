package com.ai.assistance.shower;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DisplaySemanticEngineTest {

    @Test
    public void clipBoundsToDisplayIntsClipsPartiallyOffscreenTarget() {
        int[] clipped = DisplaySemanticEngine.clipBoundsToDisplayInts(-40, 100, 120, 1200, 720, 1120);
        assertArrayEquals(new int[]{0, 100, 120, 1120}, clipped);
    }

    @Test
    public void clipBoundsToDisplayIntsRejectsOffscreenOrEmptyBounds() {
        assertNull(DisplaySemanticEngine.clipBoundsToDisplayInts(720, 100, 900, 200, 720, 1120));
        assertNull(DisplaySemanticEngine.clipBoundsToDisplayInts(100, 100, 100, 200, 720, 1120));
        assertNull(DisplaySemanticEngine.clipBoundsToDisplayInts(10, 10, 50, 50, 0, 1120));
    }

    @Test
    public void nodeActionOutcomeSeparatesGestureFallbackEligibility() {
        DisplaySemanticEngine.NodeActionOutcome nonClickable = new DisplaySemanticEngine.NodeActionOutcome(
                false, "NODE_CLICK_REJECTED_USE_TAP", "fallback", null, null, false, "投稿", true
        );
        DisplaySemanticEngine.NodeActionOutcome clickableRejected = new DisplaySemanticEngine.NodeActionOutcome(
                false, "NODE_CLICK_REJECTED_USE_TAP", "rejected", null, null, false, "提交", false
        );
        assertTrue(nonClickable.gestureFallbackEligible);
        assertFalse(clickableRejected.gestureFallbackEligible);
    }
}
