package com.dragonbones;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import org.junit.Test;

/** Exercises the same registry as the GL renderer without loading the native library. */
public class DragonBonesOwnershipTest {
    private final DragonBonesOwnership registry = new DragonBonesOwnership();

    @Test
    public void delayedDestroyRetainsTheSlotUntilNativeTeardownReturns() {
        Object original = registry.register();
        assertTrue(registry.accepts(original));
        assertThrows(IllegalStateException.class, registry::register);
        assertTrue(registry.beginClose(original));
        assertFalse(registry.accepts(original));
        assertFalse(registry.beginClose(original));
        assertThrows(IllegalStateException.class, registry::register);
        assertTrue(registry.finishClose(original, () -> {
            assertTrue(registry.occupied());
            assertThrows(IllegalStateException.class, registry::register);
            assertFalse(registry.finishClose(original, () -> fail("reentered teardown")));
        }));
        assertFalse(registry.occupied());
    }

    @Test
    public void detachAndLateQueueDeliveryCannotCloseTheReplacement() {
        Object old = registry.register();
        assertFalse(registry.finishClose(old, () -> fail("temporary detach")));
        assertTrue(registry.accepts(old));
        assertTrue(registry.beginClose(old));
        assertTrue(registry.finishClose(old, () -> {}));
        Object replacement = registry.register();
        assertFalse(registry.accepts(old));
        assertFalse(registry.beginClose(old));
        assertFalse(registry.finishClose(old, () -> fail("late GL delivery")));
        assertTrue(registry.accepts(replacement));
        assertTrue(registry.beginClose(replacement));
        assertFalse(registry.finishClose(old, () -> fail("wrong closing generation")));
        assertTrue(registry.finishClose(replacement, () -> {}));
    }

    @Test
    public void waitingReplacementOnlyResumesAfterCompletionIncludingAnAlreadyReleasedOwner() {
        Object old = registry.register();
        AtomicInteger resumes = new AtomicInteger();
        Continuation<Unit> waiting = new Continuation<Unit>() {
            @Override public CoroutineContext getContext() { return EmptyCoroutineContext.INSTANCE; }
            @Override public void resumeWith(Object result) {
                assertSame(Unit.INSTANCE, result);
                resumes.incrementAndGet();
            }
        };
        assertTrue(registry.competing());
        assertTrue(registry.beginClose(old));
        assertFalse(registry.competing());
        assertSame(IntrinsicsKt.getCOROUTINE_SUSPENDED(), registry.awaitAvailable(waiting));
        assertTrue(registry.finishClose(old, () -> assertEquals(0, resumes.get())));
        assertEquals(1, resumes.get());
        assertSame(Unit.INSTANCE, registry.awaitAvailable(waiting));
        assertTrue(registry.accepts(registry.register()));
    }

    @Test
    public void surfaceRecoveryOnlyRestartsLoopsThatHaveNotBeenReplacedOrStopped() {
        DragonBonesLoops loops = new DragonBonesLoops();
        FadeInAnimationCommand idle = new FadeInAnimationCommand("idle", 0, 0, 0.2f, 1L);
        loops.played(idle);
        loops.played(new FadeInAnimationCommand("walk", 5, 0, 0.2f, 2L));
        loops.played(new FadeInAnimationCommand("wave", 5, 1, 0.2f, 3L));
        loops.played(new FadeInAnimationCommand("blink", 10, 2, 0.2f, 4L));
        assertEquals(Collections.singletonList(idle), loops.snapshot());
        loops.stopped("idle");
        assertTrue(loops.snapshot().isEmpty());
    }

    @Test
    public void unsuccessfulTeardownDoesNotAuthorizeASecondOwner() {
        Object token = registry.register();
        assertTrue(registry.beginClose(token));
        assertThrows(IllegalStateException.class, () ->
                registry.finishClose(token, () -> { throw new IllegalStateException("teardown"); }));
        assertTrue(registry.occupied());
        assertFalse(registry.accepts(token));
        assertThrows(IllegalStateException.class, registry::register);
        assertFalse(registry.finishClose(token, () -> fail("double release")));
    }
}
