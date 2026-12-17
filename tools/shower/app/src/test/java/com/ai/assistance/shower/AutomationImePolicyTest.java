package com.ai.assistance.shower;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class AutomationImePolicyTest {
    @Test public void repeatedAcquireAndRestoreOnlyWriteOncePerTransition() {
        List<Boolean> writes = new ArrayList<>();
        AutomationImePolicy policy = new AutomationImePolicy(writes::add);
        assertFalse(policy.acquire(() -> false));
        assertTrue(policy.acquire(() -> true));
        assertTrue(policy.acquire(() -> true));
        assertTrue(policy.restore());
        assertTrue(policy.restore());
        assertEquals(Arrays.asList(true, false), writes);
    }

    @Test public void revokeDuringPolicyWriteRestoresLocalKeyboard() {
        AtomicBoolean current = new AtomicBoolean(true);
        List<Boolean> writes = new ArrayList<>();
        AutomationImePolicy policy = new AutomationImePolicy(hidden -> {
            current.set(false);
            return writes.add(hidden);
        });
        assertFalse(policy.acquire(current::get));
        assertEquals(Arrays.asList(true, false), writes);
    }

    @Test public void failedWritesAreNeverReportedAsApplied() {
        AtomicBoolean allowed = new AtomicBoolean(false);
        AutomationImePolicy policy = new AutomationImePolicy(hidden -> allowed.get());
        assertFalse(policy.acquire(() -> true));
        allowed.set(true);
        assertTrue(policy.acquire(() -> true));
        allowed.set(false);
        assertFalse(policy.restore());
        allowed.set(true);
        assertTrue(policy.restore());
    }
}
