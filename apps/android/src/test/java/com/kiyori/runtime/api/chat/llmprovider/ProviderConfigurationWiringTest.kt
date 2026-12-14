package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.llama.LlamaSession
import com.ai.assistance.operit.data.model.ModelConfigData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderConfigurationWiringTest {
    @Test
    fun androidLlamaSessionConfigWiresAllModelConfigOptions() {
        val method =
            AIServiceFactory::class.java.getDeclaredMethod(
                "buildAndroidLlamaSessionConfig",
                ModelConfigData::class.java,
            )
        method.isAccessible = true
        val config =
            ModelConfigData(
                id = "llama-config",
                name = "Llama",
                llamaThreadCount = 1,
                llamaContextSize = 4096,
                llamaBatchSize = 256,
                llamaUBatchSize = 128,
                llamaGpuLayers = 3,
                llamaUseMmap = true,
                llamaFlashAttention = true,
                llamaKvUnified = false,
                llamaOffloadKqv = true,
            )
        val sessionConfig = method.invoke(AIServiceFactory, config) as LlamaSession.Config
        assertEquals(1, sessionConfig.nThreads)
        assertEquals(4096, sessionConfig.nCtx)
        assertEquals(256, sessionConfig.nBatch)
        assertEquals(128, sessionConfig.nUBatch)
        assertEquals(3, sessionConfig.nGpuLayers)
        assertTrue(sessionConfig.useMmap)
        assertTrue(sessionConfig.flashAttention)
        assertFalse(sessionConfig.kvUnified)
        assertTrue(sessionConfig.offloadKqv)
    }

    @Test
    fun slidingWindowRateLimiterUsesInjectedClockAndReleasesExpiredEntries() = runBlocking {
        var nowMs = 10_000L
        val limiter =
            SlidingWindowRateLimiter(
                maxRequestsPerMinute = 2,
                windowMs = 1_000L,
                clockMs = { nowMs },
            )

        assertEquals(0L, limiter.tryAcquire())
        assertEquals(0L, limiter.tryAcquire())
        assertEquals(1_000L, limiter.tryAcquire())

        nowMs += 999L
        assertEquals(1L, limiter.tryAcquire())

        nowMs += 1L
        assertEquals(0L, limiter.tryAcquire())
        assertEquals(0L, limiter.tryAcquire())
    }
}
