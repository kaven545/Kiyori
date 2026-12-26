package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.EngineId

internal interface SandboxOverviewReader {
    suspend fun inspectAll(): List<RuntimeSandboxOverview>
    suspend fun inspect(engineId: EngineId): RuntimeSandboxOverview
}
