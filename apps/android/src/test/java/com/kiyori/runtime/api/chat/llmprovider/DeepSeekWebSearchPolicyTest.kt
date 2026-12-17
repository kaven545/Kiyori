package com.kiyori.runtime.api.chat.llmprovider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekWebSearchPolicyTest {
    @Test
    fun `binding compiler applies defaults and rejects invalid values`() {
        val binding =
            DeepSeekWebSearchBindingCompiler.compilePackageEnvironment(
                mapOf(DeepSeekWebSearchContract.ENV_API_KEY to "  test-key  "),
            )
        assertEquals("test-key", binding.apiKey)
        assertEquals(10, binding.defaultCount)
        assertFalse(binding.needContent)
        assertEquals(60, binding.timeoutSeconds)
        assertFalse(binding.credentialRevision().contains("test-key"))
        assertEquals(12, binding.credentialRevision().length)

        val custom =
            DeepSeekWebSearchBindingCompiler.compilePackageEnvironment(
                mapOf(
                    DeepSeekWebSearchContract.ENV_API_KEY to "key",
                    DeepSeekWebSearchContract.ENV_DEFAULT_COUNT to "25",
                    DeepSeekWebSearchContract.ENV_NEED_CONTENT to "TRUE",
                    DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS to "120",
                ),
            )
        assertEquals(25, custom.defaultCount)
        assertTrue(custom.needContent)
        assertEquals(120, custom.timeoutSeconds)

        assertEquals(
            DeepSeekWebSearchErrorCode.API_KEY_MISSING,
            failureOf { DeepSeekWebSearchBindingCompiler.compilePackageEnvironment(emptyMap()) }.code,
        )
        assertEquals(
            DeepSeekWebSearchErrorCode.API_KEY_INVALID,
            failureOf {
                DeepSeekWebSearchBindingCompiler.compilePackageEnvironment(
                    mapOf(DeepSeekWebSearchContract.ENV_API_KEY to "key\ninjected"),
                )
            }.code,
        )
        listOf(
            DeepSeekWebSearchContract.ENV_DEFAULT_COUNT to "0",
            DeepSeekWebSearchContract.ENV_DEFAULT_COUNT to "51",
            DeepSeekWebSearchContract.ENV_DEFAULT_COUNT to "abc",
            DeepSeekWebSearchContract.ENV_NEED_CONTENT to "yes",
            DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS to "0",
            DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS to "301",
        ).forEach { (name, value) ->
            val error =
                failureOf {
                    DeepSeekWebSearchBindingCompiler.compilePackageEnvironment(
                        mapOf(DeepSeekWebSearchContract.ENV_API_KEY to "key", name to value),
                    )
                }
            assertEquals(name, DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID, error.code)
        }
    }

    @Test
    fun `readiness reports per field state without dropping other checks`() {
        val missing = DeepSeekWebSearchReadinessEvaluator.evaluate(emptyMap())
        assertFalse(missing.localValid)
        assertFalse(missing.apiKeyConfigured)
        assertEquals("missing", missing.readiness.getValue("credential").state)
        assertEquals("API_KEY_MISSING", missing.readiness.getValue("credential").errorCode)
        assertEquals("ready", missing.readiness.getValue("search_options").state)
        assertEquals(10, missing.defaultCount)
        assertEquals(false, missing.needContent)
        assertEquals(60, missing.timeoutSeconds)
        assertEquals("ready", missing.readiness.getValue("timeout").state)

        val invalidDefaults =
            DeepSeekWebSearchReadinessEvaluator.evaluate(
                mapOf(
                    DeepSeekWebSearchContract.ENV_API_KEY to "key",
                    DeepSeekWebSearchContract.ENV_DEFAULT_COUNT to "51",
                ),
            )
        assertFalse(invalidDefaults.localValid)
        assertTrue(invalidDefaults.apiKeyConfigured)
        assertNotNull(invalidDefaults.apiKeyRevision)
        assertEquals("ready", invalidDefaults.readiness.getValue("credential").state)
        assertEquals("invalid", invalidDefaults.readiness.getValue("search_options").state)
        assertEquals("CONFIG_SOURCE_INVALID", invalidDefaults.readiness.getValue("search_options").errorCode)
        assertEquals("ready", invalidDefaults.readiness.getValue("timeout").state)

        val valid =
            DeepSeekWebSearchReadinessEvaluator.evaluate(
                mapOf(
                    DeepSeekWebSearchContract.ENV_API_KEY to "key",
                    DeepSeekWebSearchContract.ENV_DEFAULT_COUNT to "5",
                    DeepSeekWebSearchContract.ENV_NEED_CONTENT to "true",
                    DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS to "90",
                ),
            )
        assertTrue(valid.localValid)
        assertEquals(5, valid.defaultCount)
        assertEquals(true, valid.needContent)
        assertEquals(90, valid.timeoutSeconds)
        assertTrue(valid.readiness.values.all { check -> check.state == "ready" })
    }

    @Test
    fun `endpoint normalization auto-adapts official and third-party suffixes`() {
        assertEquals(
            DeepSeekWebSearchContract.ENDPOINT,
            DeepSeekWebSearchPolicy.normalizeEndpoint(""),
        )
        listOf(
            "https://sekirocloud.shop",
            "https://sekirocloud.shop/",
            "https://sekirocloud.shop///",
            "https://sekirocloud.shop/v1",
            "https://sekirocloud.shop/v1/",
            "https://sekirocloud.shop/v1/response",
            "https://sekirocloud.shop/v1/responses",
            "https://sekirocloud.shop/v1/chat/completions",
            "https://sekirocloud.shop/response",
            "https://sekirocloud.shop/responses",
            "https://sekirocloud.shop/v1/tools/search",
            "https://sekirocloud.shop/v1/tools/search/",
        ).forEach { raw ->
            assertEquals(
                "Failed normalizing $raw",
                "https://sekirocloud.shop/v1/tools/search",
                DeepSeekWebSearchPolicy.normalizeEndpoint(raw),
            )
        }
        assertEquals(
            "https://relay.example/deepseek/v1/tools/search",
            DeepSeekWebSearchPolicy.normalizeEndpoint("https://relay.example/deepseek"),
        )
        assertEquals(
            "https://relay.example/tools/search",
            DeepSeekWebSearchPolicy.normalizeEndpoint("https://relay.example/tools/search"),
        )
        assertEquals(
            DeepSeekWebSearchErrorCode.ENDPOINT_NOT_HTTPS,
            failureOf { DeepSeekWebSearchPolicy.normalizeEndpoint("http://sekirocloud.shop") }.code,
        )
        assertEquals(
            DeepSeekWebSearchErrorCode.ENDPOINT_INVALID,
            failureOf { DeepSeekWebSearchPolicy.normalizeEndpoint("https://user@sekirocloud.shop") }.code,
        )
    }

    @Test
    fun `query and original question are bounded by Unicode code points`() {
        assertEquals("天气", DeepSeekWebSearchPolicy.normalizeQuery("  天气  "))
        val maxChinese = "搜".repeat(DeepSeekWebSearchContract.MAX_QUERY_CODE_POINTS)
        assertEquals(maxChinese, DeepSeekWebSearchPolicy.normalizeQuery(maxChinese))
        val longQuery = "😀".repeat(256)
        assertEquals(longQuery, DeepSeekWebSearchPolicy.normalizeQuery(longQuery))

        val tooLong = failureOf { DeepSeekWebSearchPolicy.normalizeQuery("搜".repeat(DeepSeekWebSearchContract.MAX_QUERY_CODE_POINTS + 1)) }
        assertEquals(DeepSeekWebSearchErrorCode.INVALID_ARGUMENT, tooLong.code)
        assertEquals("query", tooLong.field)
        assertEquals(DeepSeekWebSearchArgumentReason.TOO_LARGE, tooLong.reason)
        assertEquals("not_sent", tooLong.submissionState)

        val blank = failureOf { DeepSeekWebSearchPolicy.normalizeQuery("   ") }
        assertEquals("query", blank.field)
        assertEquals(DeepSeekWebSearchArgumentReason.MISSING, blank.reason)

        assertEquals("原始问题", DeepSeekWebSearchPolicy.normalizeOriQuestion(" 原始问题 "))
        assertEquals("😀".repeat(128), DeepSeekWebSearchPolicy.normalizeOriQuestion("😀".repeat(128)))
        val longQuestion = failureOf { DeepSeekWebSearchPolicy.normalizeOriQuestion("问".repeat(129)) }
        assertEquals("ori_question", longQuestion.field)
        assertEquals(DeepSeekWebSearchArgumentReason.TOO_LARGE, longQuestion.reason)
        assertEquals(null, DeepSeekWebSearchPolicy.normalizeOriQuestion(null))
        assertEquals(
            "ori_question",
            failureOf { DeepSeekWebSearchPolicy.normalizeOriQuestion("  ") }.field,
        )
    }

    @Test
    fun `effective request applies binding defaults and validates count`() {
        val binding =
            DeepSeekWebSearchBinding(
                toolPkgId = DeepSeekWebSearchContract.TOOLPKG_ID,
                apiKey = "key",
                defaultCount = 12,
                needContent = true,
                timeoutSeconds = 60,
            )
        val minimal =
            DeepSeekWebSearchPolicy.compileEffectiveRequest(
                binding = binding,
                request = DeepSeekWebSearchRequest(requestId = "dss_1", query = " q "),
            )
        assertEquals("q", minimal.query)
        assertEquals(12, minimal.count)
        assertTrue(minimal.needContent)
        assertEquals(null, minimal.oriQuestion)
        assertEquals("dss_1", minimal.requestId)

        val overridden =
            DeepSeekWebSearchPolicy.compileEffectiveRequest(
                binding = binding,
                request =
                    DeepSeekWebSearchRequest(
                        requestId = "dss_2",
                        query = "q",
                        count = 50,
                        needContent = false,
                        oriQuestion = " question ",
                    ),
            )
        assertEquals(50, overridden.count)
        assertFalse(overridden.needContent)
        assertEquals("question", overridden.oriQuestion)

        listOf(0, 51, -1).forEach { count ->
            val error =
                failureOf {
                    DeepSeekWebSearchPolicy.compileEffectiveRequest(
                        binding = binding,
                        request = DeepSeekWebSearchRequest(requestId = "dss_bad", query = "q", count = count),
                    )
                }
            assertEquals("count", error.field)
            assertEquals(DeepSeekWebSearchArgumentReason.INVALID_VALUE, error.reason)
        }
    }

    private fun failureOf(block: () -> Any?): DeepSeekWebSearchException =
        try {
            block()
            throw AssertionError("Expected DeepSeekWebSearchException")
        } catch (error: DeepSeekWebSearchException) {
            error
        }
}
