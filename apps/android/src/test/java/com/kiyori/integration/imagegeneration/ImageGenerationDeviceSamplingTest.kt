package com.kiyori.integration.imagegeneration

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ImageGenerationDeviceSamplingTest {
    @Test fun onlySamplesWhileStartedAndStopsWhenTheDrawerCompositionIsCancelled() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val owner = object : LifecycleOwner {
                val registry = LifecycleRegistry.createUnsafe(this)
                override val lifecycle: Lifecycle get() = registry
            }
            owner.registry.currentState = Lifecycle.State.CREATED
            var samples = 0
            var publications = 0
            val job = launch {
                observeDeviceMetrics(owner.lifecycle, { samples++; listOf("读数" to "$samples") }, { publications++ })
            }
            runCurrent()
            advanceTimeBy(6_000); runCurrent()
            assertEquals(0, samples)
            owner.registry.currentState = Lifecycle.State.STARTED
            runCurrent()
            assertEquals(1, samples)
            advanceTimeBy(2_000); runCurrent()
            assertEquals(2, samples)
            owner.registry.currentState = Lifecycle.State.CREATED
            runCurrent()
            advanceTimeBy(6_000); runCurrent()
            assertEquals(2, samples)
            owner.registry.currentState = Lifecycle.State.STARTED
            runCurrent()
            assertEquals(3, samples)
            job.cancel(); runCurrent()
            advanceTimeBy(6_000); runCurrent()
            assertEquals(3, samples)
            assertEquals(3, publications)
        } finally { Dispatchers.resetMain() }
    }
}
