package com.ai.assistance.shower;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Per-display policy. Revocation advances the epoch before waiting for a pending policy write. */
final class AutomationImePolicy {
    private final Predicate<Boolean> setHidden;
    private boolean hidden;

    AutomationImePolicy(Predicate<Boolean> setHidden) {
        this.setHidden = setHidden;
    }

    synchronized boolean acquire(BooleanSupplier current) {
        if (!current.getAsBoolean()) return false;
        if (!hidden) hidden = setHidden.test(true);
        if (current.getAsBoolean()) return hidden;
        restore();
        return false;
    }

    synchronized boolean restore() {
        if (hidden && setHidden.test(false)) hidden = false;
        return !hidden;
    }
}
