package com.kiyori.feature.chat.components.part

import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchContract
import com.kiyori.ui.common.markdown.MarkdownGroupedItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkToolsXmlNodeGrouperTest {
    @Test
    fun repeatedThoughtsAndRevisedCallsKeepTheirExactGrouping() {
        val grouper = grouper(ToolCollapseMode.ALL)
        val thoughts = List(1200) { xmlNode("<think>step $it</think>") }
        val first = xmlNode("<tool name='query_memory'/>")
        val second = xmlNode("<tool name='create_memory'/>")
        val oneCall = thoughts + first
        assertEquals(oneCall.size, grouper.group(oneCall, "renderer").size)
        val twoCalls = oneCall + second
        assertTrue(grouper.group(twoCalls, "renderer").single() is MarkdownGroupedItem.Group)
        val other = second.copy(content = "<other/>".padEnd(second.content.length))
        assertEquals(twoCalls.size, grouper.group(oneCall + other, "renderer").size)
        assertEquals(1, grouper.group(listOf(first), "renderer").size)
        assertTrue(grouper.group(twoCalls, "renderer").single() is MarkdownGroupedItem.Group)
    }

    @Test
    fun `single OpenAI Web Search result becomes a level zero group in every mode`() {
        ToolCollapseMode.entries.forEach { mode ->
            val grouped =
                grouper(mode).group(
                    nodes =
                        listOf(
                            xmlNode(
                                """<tool_result name="${OpenAIHostedWebSearchContract.TOOL_NAME}" status="success"><content>{}</content></tool_result>"""
                            )
                        ),
                    rendererId = "renderer",
                )

            assertEquals(
                "$mode should group one rich Web Search result",
                listOf(
                    MarkdownGroupedItem.Group(
                        startIndex = 0,
                        endIndexInclusive = 0,
                        stableKey = "tools-only-0",
                    )
                ),
                grouped,
            )
        }
    }

    @Test
    fun `single OpenAI Web Search request and request result pair both group`() {
        val request =
            xmlNode(
                """<tool name="${OpenAIHostedWebSearchContract.TOOL_NAME}"><param name="query">test</param></tool>"""
            )
        val result =
            xmlNode(
                """<tool_result name="${OpenAIHostedWebSearchContract.TOOL_NAME}" status="success"><content>{}</content></tool_result>"""
            )

        assertEquals(
            MarkdownGroupedItem.Group(0, 0, "tools-only-0"),
            grouper(ToolCollapseMode.ALL).group(listOf(request), "renderer").single(),
        )
        assertEquals(
            MarkdownGroupedItem.Group(0, 1, "tools-only-0"),
            grouper(ToolCollapseMode.READ_ONLY)
                .group(listOf(request, result), "renderer")
                .single(),
        )
    }

    @Test
    fun singleSearchPairSharesOnePanelButUnpairedRequestsStayIndependent() {
        val request = xmlNode("""<tool name="brave_search:news_search"><param name="query">test</param></tool>""")
        val result = xmlNode("""<tool_result name="brave_search:news_search" status="success"><content>{}</content></tool_result>""")
        val grouper = grouper(ToolCollapseMode.ALL)
        assertTrue(grouper.group(listOf(request), "renderer").single() is MarkdownGroupedItem.Single)
        assertTrue(grouper.group(listOf(request, result), "renderer").single() is MarkdownGroupedItem.Group)
    }

    @Test
    fun `ordinary single tools retain existing read only and all behavior`() {
        val ordinarySearch =
            xmlNode(
                """<tool_result name="visit_web" status="success"><content>done</content></tool_result>"""
            )
        val ordinaryWrite =
            xmlNode(
                """<tool_result name="write_file" status="success"><content>done</content></tool_result>"""
            )

        assertEquals(
            MarkdownGroupedItem.Single(0),
            grouper(ToolCollapseMode.READ_ONLY)
                .group(listOf(ordinarySearch), "renderer")
                .single(),
        )
        assertEquals(
            MarkdownGroupedItem.Single(0),
            grouper(ToolCollapseMode.ALL)
                .group(listOf(ordinaryWrite), "renderer")
                .single(),
        )
        assertEquals(
            MarkdownGroupedItem.Group(0, 0, "tools-only-0"),
            grouper(ToolCollapseMode.FULL)
                .group(listOf(ordinaryWrite), "renderer")
                .single(),
        )
    }

    @Test
    fun `OpenAI Web Search tool name matching is exact`() {
        assertTrue(
            isOpenAIWebSearchToolName(OpenAIHostedWebSearchContract.TOOL_NAME)
        )
        assertTrue(
            isOpenAIWebSearchToolName(
                " ${OpenAIHostedWebSearchContract.TOOL_NAME} "
            )
        )
        assertFalse(isOpenAIWebSearchToolName("openai_web_search:search_more"))
        assertFalse(isOpenAIWebSearchToolName("other:openai_web_search:search"))
        assertFalse(isOpenAIWebSearchToolName(null))
    }

    @Test
    fun `single DeepSeek Web Search result becomes a level zero group in every mode`() {
        ToolCollapseMode.entries.forEach { mode ->
            val grouped =
                grouper(mode).group(
                    nodes =
                        listOf(
                            xmlNode(
                                """<tool_result name="${DeepSeekWebSearchContract.TOOL_NAME}" status="success"><content>{}</content></tool_result>"""
                            )
                        ),
                    rendererId = "renderer",
                )

            assertEquals(
                "$mode should group one rich DeepSeek Search result",
                listOf(
                    MarkdownGroupedItem.Group(
                        startIndex = 0,
                        endIndexInclusive = 0,
                        stableKey = "tools-only-0",
                    )
                ),
                grouped,
            )
        }
    }

    @Test
    fun `single DeepSeek Web Search request and request result pair both group`() {
        val request =
            xmlNode(
                """<tool name="${DeepSeekWebSearchContract.TOOL_NAME}"><param name="query">test</param></tool>"""
            )
        val result =
            xmlNode(
                """<tool_result name="${DeepSeekWebSearchContract.TOOL_NAME}" status="success"><content>{}</content></tool_result>"""
            )

        assertEquals(
            MarkdownGroupedItem.Group(0, 0, "tools-only-0"),
            grouper(ToolCollapseMode.ALL).group(listOf(request), "renderer").single(),
        )
        assertEquals(
            MarkdownGroupedItem.Group(0, 1, "tools-only-0"),
            grouper(ToolCollapseMode.READ_ONLY)
                .group(listOf(request, result), "renderer")
                .single(),
        )
    }

    @Test
    fun `DeepSeek Web Search tool name matching is exact and separate from OpenAI`() {
        assertTrue(isDeepSeekWebSearchToolName(DeepSeekWebSearchContract.TOOL_NAME))
        assertTrue(
            isDeepSeekWebSearchToolName(
                " ${DeepSeekWebSearchContract.TOOL_NAME} "
            )
        )
        assertFalse(isDeepSeekWebSearchToolName("deepseek_web_search:search_more"))
        assertFalse(isDeepSeekWebSearchToolName("other:deepseek_web_search:deepseek_search"))
        assertFalse(isDeepSeekWebSearchToolName("deepseek_search"))
        assertFalse(isDeepSeekWebSearchToolName(null))
        assertFalse(isOpenAIWebSearchToolName(DeepSeekWebSearchContract.TOOL_NAME))
        assertFalse(isDeepSeekWebSearchToolName(OpenAIHostedWebSearchContract.TOOL_NAME))
    }

    @Test
    fun `expanded group guide does not query intrinsic height over SubcomposeLayout children`() {
        val codeOnly =
            locateSource("apps/android/src/main/java/com/kiyori/feature/chat/components/part/ThinkToolsXmlNodeGrouper.kt")
                .lineSequence()
                .filterNot { it.trimStart().startsWith("//") }
                .joinToString("\n")
        assertFalse(
            "IntrinsicSize height crashes when XML tool rows contain SubcomposeLayout (e.g. BoxWithConstraints)",
            codeOnly.contains(".height(IntrinsicSize."),
        )
        assertTrue(codeOnly.contains("Modifier.matchParentSize()"))
    }

    private fun locateSource(relativePath: String): String {
        var directory: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = directory?.let { File(it, relativePath) }
            if (candidate?.isFile == true) return candidate.readText()
            directory = directory?.parentFile
        }
        throw AssertionError("Repository source not found: $relativePath")
    }

    private fun grouper(mode: ToolCollapseMode): ThinkToolsXmlNodeGrouper =
        ThinkToolsXmlNodeGrouper(
            showThinkingProcess = true,
            toolCollapseMode = mode,
        )

    private fun xmlNode(content: String): MarkdownNodeStable =
        MarkdownNodeStable(
            type = MarkdownProcessorType.XML_BLOCK,
            content = content,
            children = emptyList(),
        )
}
