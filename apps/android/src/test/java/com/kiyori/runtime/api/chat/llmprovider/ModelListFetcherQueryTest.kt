package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType
import com.kiyori.platform.logging.KiyoriLogger
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito

class ModelListFetcherQueryTest {
    @Test
    fun `model list endpoint keeps query and versionless relay path`() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            assertEquals(
                "https://relay.example/v1/models?api-version=2024-02-01",
                ModelListFetcher.getModelsListUrl(
                    "https://relay.example/v1/chat/completions?api-version=2024-02-01",
                    ApiProviderType.OPENAI_GENERIC,
                ),
            )
            assertEquals(
                "https://api.deepseek.com/v1/models",
                ModelListFetcher.getModelsListUrl(
                    "https://api.deepseek.com/v1/chat/completions",
                    ApiProviderType.DEEPSEEK,
                ),
            )
        }
    }
}
