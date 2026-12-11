package com.kiyori.platform.lifecycle

import android.app.Activity
import android.app.Application
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

class KiyoriActivityLifecycleFactsTest {
    @Test
    fun currentActivityTracksResumePauseAndDestroyIdentity() {
        val facts = KiyoriActivityLifecycleFacts()
        val first = mock<Activity>()
        val second = mock<Activity>()

        facts.onActivityCreated(first)
        facts.onActivityCreated(second)
        facts.onActivityResumed(first)
        assertSame(first, facts.getCurrentActivity())

        facts.onActivityPaused(second)
        assertSame(first, facts.getCurrentActivity())

        facts.onActivityPaused(first)
        assertNull(facts.getCurrentActivity())

        facts.onActivityResumed(first)
        facts.onActivityDestroyed(second)
        assertSame(first, facts.getCurrentActivity())

        facts.onActivityDestroyed(first)
        assertNull(facts.getCurrentActivity())
    }

    @Test
    fun foregroundTransitionsOnlyAtZeroOneBoundaries() {
        val facts = KiyoriActivityLifecycleFacts()
        val first = mock<Activity>()
        val second = mock<Activity>()

        assertFalse(facts.isAppInForeground())
        assertTrue(facts.onActivityStarted(first))
        assertTrue(facts.isAppInForeground())
        assertFalse(facts.onActivityStarted(first))
        assertFalse(facts.onActivityStarted(second))
        assertFalse(facts.onActivityStopped(first))
        assertFalse(facts.onActivityStopped(first))
        assertTrue(facts.isAppInForeground())
        assertTrue(facts.onActivityStopped(second))
        assertFalse(facts.isAppInForeground())
        assertFalse(facts.onActivityStopped(second))
        assertTrue(facts.onActivityStarted(first))
        assertTrue(facts.isAppInForeground())
    }

    @Test
    fun activityCountPreservesLastActivityCleanupBoundary() {
        val facts = KiyoriActivityLifecycleFacts()
        val first = mock<Activity>()
        val second = mock<Activity>()

        assertEquals(1, facts.onActivityCreated(first))
        assertEquals(1, facts.onActivityCreated(first))
        assertEquals(2, facts.onActivityCreated(second))
        assertEquals(2, facts.onActivityDestroyed(mock<Activity>()))
        assertEquals(1, facts.onActivityDestroyed(first))
        assertEquals(1, facts.onActivityDestroyed(first))
        assertEquals(0, facts.onActivityDestroyed(second))
        assertEquals(0, facts.onActivityDestroyed(second))
        assertEquals(1, facts.onActivityCreated(first))
    }

    @Test
    fun platformRegistrationUsesThePlatformCallbackOwner() {
        val application = mock<Application>()
        val observer =
            object : KiyoriActivityLifecycleObserver {
                override fun onActivityCreated(
                    activity: Activity,
                    activeActivityCount: Int,
                ) = Unit

                override fun onActivityStarted(
                    activity: Activity,
                    enteredForeground: Boolean,
                ) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(
                    activity: Activity,
                    enteredBackground: Boolean,
                ) = Unit

                override fun onActivityDestroyed(
                    activity: Activity,
                    activeActivityCount: Int,
                ) = Unit
            }

        KiyoriActivityLifecycle.initialize(application, observer)
        try {
            KiyoriActivityLifecycle.initialize(application, observer)
            verify(application).registerActivityLifecycleCallbacks(KiyoriActivityLifecycle)
            org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                KiyoriActivityLifecycle.initialize(mock<Application>(), observer)
            }
            val activity = mock<Activity>()
            KiyoriActivityLifecycle.onActivityStarted(activity)
            KiyoriActivityLifecycle.onActivityResumed(activity)
            assertTrue(KiyoriActivityLifecycle.isAppInForeground())
        } finally {
            // 静态 owner 与模拟 Application 同样必须释放，不能污染后续 Robolectric 场景。
            KiyoriActivityLifecycle.terminate(application)
        }
        verify(application).unregisterActivityLifecycleCallbacks(KiyoriActivityLifecycle)
        assertNull(KiyoriActivityLifecycle.getCurrentActivity())
        assertFalse(KiyoriActivityLifecycle.isAppInForeground())
        val nextApplication = mock<Application>()
        KiyoriActivityLifecycle.initialize(nextApplication, observer)
        try {
            verify(nextApplication).registerActivityLifecycleCallbacks(KiyoriActivityLifecycle)
        } finally {
            KiyoriActivityLifecycle.terminate(nextApplication)
        }
    }
}
