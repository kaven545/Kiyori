package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriLogger
import java.net.URI
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class GenericWebSearchResultItem(
    val rank: Int,
    val title: String,
    val url: String,
    val snippet: String,
    val siteName: String?,
    val date: String?,
)

internal data class GenericWebSearchEvidence(
    val providerKey: String,
    val providerTitleZh: String,
    val providerTitleEn: String,
    val modeBadge: String?,
    val query: String?,
    val directAnswer: String?,
    val durationMs: Long?,
    val results: List<GenericWebSearchResultItem>,
)

/**
 * Parses standardized JSON envelopes returned by the bundled Search API packages
 * (`brave_search`, `serpapi_search`, `tavily_search`, `zhipu_search`) into a unified,
 * UI-safe search evidence model. Non-search utility tools (`test_keys`, `usage`, `account`, etc.)
 * return `null` so they keep their raw diagnostic display.
 */
internal object GenericWebSearchEvidenceParser {
    private const val RESULT_BATCH_SIZE = 6

    private val SUPPORTED_TOOLS =
        setOf(
            "brave_search:web_search",
            "brave_search:llm_context",
            "brave_search:news_search",
            "brave_search:answers",
            "serpapi_search:search",
            "tavily_search:search",
            "tavily_search:extract",
            "zhipu_search:search",
            "duckduckgo_search:search",
            "various_search:search_bing",
            "various_search:search_baidu",
            "various_search:search_sogou",
            "various_search:search_quark",
            "various_search:combined_search",
            "various_search:search",
            "various_search:search_web",
        )

    fun isSupportedTool(toolName: String?): Boolean =
        toolName?.trim() in SUPPORTED_TOOLS

    fun parse(toolName: String, resultContent: String): GenericWebSearchEvidence? {
        val normalizedTool = toolName.trim()
        if (normalizedTool !in SUPPORTED_TOOLS) return null
        val trimmed = resultContent.trim()
        if (normalizedTool.startsWith("various_search:")) {
            return parseVariousSearch(trimmed)
        }
        if (!trimmed.startsWith("{")) return null
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        if (!root.optBoolean("success", false)) return null
        val data = root.optJSONObject("data") ?: return null
        val durationMs =
            if (root.has("durationMs") && !root.isNull("durationMs")) {
                root.optLong("durationMs", -1L).takeIf { it >= 0L }
            } else {
                null
            }

        return when (normalizedTool) {
            "brave_search:web_search",
            "brave_search:llm_context",
            "brave_search:news_search",
            "brave_search:answers" -> parseBrave(normalizedTool, data, durationMs)
            "serpapi_search:search" -> parseSerpApi(data, durationMs)
            "tavily_search:search",
            "tavily_search:extract" -> parseTavily(normalizedTool, data, durationMs)
            "zhipu_search:search" -> parseZhipu(data, durationMs)
            "duckduckgo_search:search" -> parseDuckDuckGo(data, durationMs)
            else -> null
        }
    }

    private fun parseBrave(
        toolName: String,
        data: JSONObject,
        durationMs: Long?,
    ): GenericWebSearchEvidence? {
        val items = mutableListOf<GenericWebSearchResultItem>()
        var directAnswer: String? = null
        var query: String? = data.optJSONObject("query")?.optString("original")?.trim()?.ifEmpty { null }
        val modeBadge =
            when (toolName) {
                "brave_search:llm_context" -> "LLM Context"
                "brave_search:news_search" -> "News"
                "brave_search:answers" -> "Answers"
                else -> "Web"
            }

        if (toolName == "brave_search:answers") {
            directAnswer =
                data.optString("answer", "").trim().ifEmpty { null }
                    ?: data.optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content", "")
                        ?.trim()
                        ?.ifEmpty { null }
            val citations = data.optJSONArray("citations")
            if (citations != null) {
                for (i in 0 until citations.length()) {
                    val obj = citations.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    items +=
                        GenericWebSearchResultItem(
                            rank = items.size + 1,
                            title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                            url = url,
                            snippet = obj.optString("snippet", "").trim(),
                            siteName = displayHost(url),
                            date = null,
                        )
                }
            }
        } else if (toolName == "brave_search:llm_context") {
            val generic = data.optJSONObject("grounding")?.optJSONArray("generic")
            if (generic != null) {
                for (i in 0 until generic.length()) {
                    val obj = generic.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    val snippets = obj.optJSONArray("snippets")
                    val snippetText =
                        buildList {
                            if (snippets != null) {
                                for (j in 0 until minOf(snippets.length(), 2)) {
                                    snippets.optString(j, "").trim().takeIf(String::isNotEmpty)?.let(::add)
                                }
                            }
                        }.joinToString("\n")
                    items +=
                        GenericWebSearchResultItem(
                            rank = items.size + 1,
                            title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                            url = url,
                            snippet = snippetText,
                            siteName = displayHost(url),
                            date = null,
                        )
                }
            }
        } else {
            val infobox = data.optJSONObject("infobox")?.optJSONArray("results")?.optJSONObject(0)
            if (infobox != null) {
                val infoTitle = infobox.optString("title", "").trim()
                val infoDesc = infobox.optString("long_desc", "").trim().ifEmpty {
                    infobox.optString("description", "").trim()
                }
                if (infoDesc.isNotEmpty()) {
                    directAnswer = if (infoTitle.isNotEmpty()) "$infoTitle\n$infoDesc" else infoDesc
                }
            }
            val array =
                data.optJSONObject("web")?.optJSONArray("results")
                    ?: data.optJSONArray("results")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    items +=
                        GenericWebSearchResultItem(
                            rank = items.size + 1,
                            title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                            url = url,
                            snippet = obj.optString("description", "").trim(),
                            siteName =
                                obj.optJSONObject("meta_url")?.optString("hostname")?.trim()?.ifEmpty { null }
                                    ?: displayHost(url),
                            date = obj.optString("age", "").trim().ifEmpty { null },
                        )
                }
            }
        }

        if (items.isEmpty() && directAnswer.isNullOrBlank()) return null
        return GenericWebSearchEvidence(
            providerKey = "brave",
            providerTitleZh = "Brave 搜索",
            providerTitleEn = "Brave Search",
            modeBadge = modeBadge,
            query = query,
            directAnswer = directAnswer,
            durationMs = durationMs,
            results = items,
        )
    }

    private fun parseSerpApi(
        data: JSONObject,
        durationMs: Long?,
    ): GenericWebSearchEvidence? {
        val params = data.optJSONObject("search_parameters")
        val query = params?.optString("q", "")?.trim()?.ifEmpty { null }
        val engine = params?.optString("engine", "")?.trim()?.ifEmpty { null }
        val directAnswer = extractSerpDirectAnswer(data)
        val items = mutableListOf<GenericWebSearchResultItem>()
        val resultsArray =
            data.optJSONArray("organic_results")
                ?: data.optJSONArray("news_results")
                ?: data.optJSONArray("shopping_results")
        if (resultsArray != null) {
            for (i in 0 until resultsArray.length()) {
                val obj = resultsArray.optJSONObject(i) ?: continue
                val url = obj.optString("link", "").trim()
                if (url.isEmpty()) continue
                val sourceName =
                    obj.optString("source", "").trim().ifEmpty { null }
                        ?: obj.optString("displayed_link", "").trim().ifEmpty { null }
                        ?: displayHost(url)
                items +=
                    GenericWebSearchResultItem(
                        rank = obj.optInt("position", items.size + 1),
                        title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                        url = url,
                        snippet = obj.optString("snippet", "").trim(),
                        siteName = sourceName,
                        date = obj.optString("date", "").trim().ifEmpty { null },
                    )
            }
        }
        if (items.isEmpty() && directAnswer.isNullOrBlank()) return null
        return GenericWebSearchEvidence(
            providerKey = "serpapi",
            providerTitleZh = "SerpApi 搜索",
            providerTitleEn = "SerpApi Search",
            modeBadge = engine?.replaceFirstChar { it.titlecase(Locale.ROOT) },
            query = query,
            directAnswer = directAnswer,
            durationMs = durationMs,
            results = items,
        )
    }

    private fun extractSerpDirectAnswer(data: JSONObject): String? {
        val answerBox = data.optJSONObject("answer_box")
        if (answerBox != null) {
            val answer =
                answerBox.optString("answer", "").trim().ifEmpty {
                    answerBox.optString("snippet", "").trim().ifEmpty {
                        answerBox.optString("result", "").trim()
                    }
                }
            if (answer.isNotEmpty()) return answer
        }
        val aiOverview = data.optJSONObject("ai_overview")
        val textBlocks = aiOverview?.optJSONArray("text_blocks")
        if (textBlocks != null) {
            val lines =
                buildList {
                    for (i in 0 until minOf(textBlocks.length(), 4)) {
                        val block = textBlocks.optJSONObject(i) ?: continue
                        block.optString("snippet", "").trim().takeIf(String::isNotEmpty)?.let(::add)
                    }
                }
            if (lines.isNotEmpty()) return lines.joinToString("\n")
        }
        val kg = data.optJSONObject("knowledge_graph")
        if (kg != null) {
            val title = kg.optString("title", "").trim()
            val desc = kg.optString("description", "").trim()
            if (desc.isNotEmpty()) return if (title.isNotEmpty()) "$title — $desc" else desc
        }
        return null
    }

    private fun parseTavily(
        toolName: String,
        data: JSONObject,
        durationMs: Long?,
    ): GenericWebSearchEvidence? {
        val query = data.optString("query", "").trim().ifEmpty { null }
        val directAnswer = data.optString("answer", "").trim().ifEmpty { null }
        val array = data.optJSONArray("results")
        val items = mutableListOf<GenericWebSearchResultItem>()
        if (array != null) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = obj.optString("url", "").trim()
                if (url.isEmpty()) continue
                val snippet =
                    obj.optString("content", "").trim().ifEmpty {
                        obj.optString("raw_content", "").trim().take(360)
                    }
                items +=
                    GenericWebSearchResultItem(
                        rank = items.size + 1,
                        title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                        url = url,
                        snippet = snippet,
                        siteName = displayHost(url),
                        date = obj.optString("published_date", "").trim().ifEmpty { null },
                    )
            }
        }
        if (items.isEmpty() && directAnswer.isNullOrBlank()) return null
        return GenericWebSearchEvidence(
            providerKey = "tavily",
            providerTitleZh = "Tavily 搜索",
            providerTitleEn = "Tavily Search",
            modeBadge = if (toolName == "tavily_search:extract") "Extract" else null,
            query = query,
            directAnswer = directAnswer,
            durationMs = durationMs,
            results = items,
        )
    }

    private fun parseZhipu(
        data: JSONObject,
        durationMs: Long?,
    ): GenericWebSearchEvidence? {
        val intentArray = data.optJSONArray("search_intent")
        val query =
            intentArray?.optJSONObject(0)?.optString("query", "")?.trim()?.ifEmpty { null }
        val array = data.optJSONArray("search_result")
        val items = mutableListOf<GenericWebSearchResultItem>()
        if (array != null) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = obj.optString("link", "").trim()
                if (url.isEmpty()) continue
                items +=
                    GenericWebSearchResultItem(
                        rank = items.size + 1,
                        title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                        url = url,
                        snippet = obj.optString("content", "").trim(),
                        siteName = obj.optString("media", "").trim().ifEmpty { displayHost(url) },
                        date = obj.optString("publish_date", "").trim().ifEmpty { null },
                    )
            }
        }
        if (items.isEmpty()) return null
        return GenericWebSearchEvidence(
            providerKey = "zhipu",
            providerTitleZh = "智谱搜索",
            providerTitleEn = "Zhipu Search",
            modeBadge = null,
            query = query,
            directAnswer = null,
            durationMs = durationMs,
            results = items,
        )
    }

    private fun parseDuckDuckGo(
        data: JSONObject,
        durationMs: Long?,
    ): GenericWebSearchEvidence? {
        val query = data.optString("query", "").trim().ifEmpty { null }
        val array = data.optJSONArray("results") ?: return null
        val items = mutableListOf<GenericWebSearchResultItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = obj.optString("url", "").trim().ifEmpty { obj.optString("link", "").trim() }
            if (url.isEmpty()) continue
            items +=
                GenericWebSearchResultItem(
                    rank = obj.optInt("rank", items.size + 1),
                    title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                    url = url,
                    snippet = obj.optString("snippet", "").trim(),
                    siteName = displayHost(url),
                    date = null,
                )
        }
        if (items.isEmpty()) return null
        return GenericWebSearchEvidence(
            providerKey = "duckduckgo",
            providerTitleZh = "DuckDuckGo 搜索",
            providerTitleEn = "DuckDuckGo Search",
            modeBadge = null,
            query = query,
            directAnswer = null,
            durationMs = durationMs,
            results = items,
        )
    }

    private fun parseVariousSearch(trimmed: String): GenericWebSearchEvidence? {
        val entries: List<JSONObject> =
            when {
                trimmed.startsWith("[") -> {
                    val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return null
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                }
                trimmed.startsWith("{") -> {
                    val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
                    listOf(obj)
                }
                else -> return null
            }

        val platforms = mutableListOf<String>()
        val items = mutableListOf<GenericWebSearchResultItem>()
        var totalDuration = 0L
        var hasDuration = false
        val seenUrls = hashSetOf<String>()

        entries.forEach { entry ->
            if (!entry.optBoolean("success", false)) return@forEach
            val platform = entry.optString("platform", "").trim()
            if (platform.isNotEmpty() && platform !in platforms) platforms += platform
            if (entry.has("durationMs") && !entry.isNull("durationMs")) {
                val dur = entry.optLong("durationMs", -1L)
                if (dur >= 0L) {
                    totalDuration = maxOf(totalDuration, dur)
                    hasDuration = true
                }
            }
            val structured = entry.optJSONArray("items")
            if (structured != null) {
                for (i in 0 until structured.length()) {
                    val obj = structured.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty() || !seenUrls.add(url)) continue
                    items +=
                        GenericWebSearchResultItem(
                            rank = items.size + 1,
                            title = obj.optString("title", "").trim().ifEmpty { displayHost(url) },
                            url = url,
                            snippet = obj.optString("snippet", "").trim(),
                            siteName = platform.ifEmpty { displayHost(url) },
                            date = null,
                        )
                }
            }
        }
        if (items.isEmpty()) return null
        return GenericWebSearchEvidence(
            providerKey = "various",
            providerTitleZh = "多引擎搜索",
            providerTitleEn = "Multi-Engine Search",
            modeBadge = platforms.take(3).joinToString(" · ").ifEmpty { null },
            query = null,
            directAnswer = null,
            durationMs = totalDuration.takeIf { hasDuration },
            results = items,
        )
    }

    fun isHttpUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return runCatching {
            val uri = URI(raw)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            (scheme == "http" || scheme == "https") && !uri.rawAuthority.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun displayHost(url: String): String =
        runCatching {
            URI(url.trim()).host?.removePrefix("www.")?.takeIf(String::isNotBlank)
        }.getOrNull() ?: url.trim()

    fun formatDuration(durationMs: Long): String =
        if (durationMs < 1000L) {
            "${durationMs} ms"
        } else {
            String.format(Locale.US, "%.1f s", durationMs / 1000.0)
        }

    const val INITIAL_BATCH_SIZE = RESULT_BATCH_SIZE
}

@Composable
internal fun GenericWebSearchToolResultDisplay(
    evidence: GenericWebSearchEvidence,
    renderInstanceKey: Any?,
    modifier: Modifier = Modifier,
    onDetails: (() -> Unit)? = null,
) {
    val english = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "en"
    var expanded by remember(renderInstanceKey, evidence.providerKey, evidence.query) {
        mutableStateOf(true)
    }
    var visibleCount by remember(renderInstanceKey, evidence.providerKey, evidence.results.size) {
        mutableStateOf(minOf(evidence.results.size, GenericWebSearchEvidenceParser.INITIAL_BATCH_SIZE))
    }
    var expandedSnippetIndices by remember(renderInstanceKey, evidence.providerKey) {
        mutableStateOf(emptySet<Int>())
    }
    val uriHandler = LocalUriHandler.current

    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        tier = com.kiyori.design.theme.KiyoriSurfaceTier.CARD,
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val stateLabel = stringResource(if (expanded) R.string.collapse else R.string.expand)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(
                            onClickLabel = stateLabel,
                            role = Role.Button,
                            onClick = { expanded = !expanded },
                        ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (english) evidence.providerTitleEn else evidence.providerTitleZh,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    val metadata = listOfNotNull(
                        evidence.modeBadge?.let { mode ->
                            if (english) mode else when (mode) {
                                "News" -> "新闻搜索"
                                "Web" -> "网页搜索"
                                "Answers" -> "问答"
                                "Extract" -> "内容提取"
                                "LLM Context" -> "上下文检索"
                                else -> mode
                            }
                        },
                        evidence.results.size.takeIf { it > 0 }?.let { count ->
                            if (english) "$count " + (if (count == 1) "result" else "results") else "$count 条结果"
                        },
                        evidence.durationMs?.let { GenericWebSearchEvidenceParser.formatDuration(it) },
                    )
                    if (metadata.isNotEmpty()) Text(metadata.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (onDetails != null) {
                    androidx.compose.material3.IconButton(onClick = onDetails) {
                        Icon(Icons.Outlined.Info, if (english) "Execution details" else "执行详情",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            evidence.query?.let { query ->
                Text(
                    text = query,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (expanded) {
                evidence.directAnswer?.let { answer ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (english) "Direct answer" else "检索直达摘要",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            SelectionContainer {
                                Text(
                                    text = answer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                if (evidence.results.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        evidence.results.take(visibleCount).forEachIndexed { index, item ->
                            val canOpen = GenericWebSearchEvidenceParser.isHttpUrl(item.url)
                            val host = remember(item.url) {
                                GenericWebSearchEvidenceParser.displayHost(item.url)
                            }
                            val snippetExpanded = index in expandedSnippetIndices
                            val meta =
                                remember(item.siteName, item.date) {
                                    listOfNotNull(
                                        item.siteName?.trim()?.takeIf(String::isNotEmpty),
                                        item.date?.trim()?.takeIf(String::isNotEmpty),
                                    ).joinToString(" · ")
                                }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if (canOpen) {
                                                        Modifier.clickable(
                                                            role = Role.Button,
                                                            onClick = {
                                                                runCatching { uriHandler.openUri(item.url.trim()) }
                                                                    .onFailure { error ->
                                                                        KiyoriLogger.e(
                                                                            "GenericWebSearch",
                                                                            "Failed to open search result URL",
                                                                            error,
                                                                        )
                                                                    }
                                                            },
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                ),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Text(
                                            text = "#${item.rank}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Link,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = meta.ifEmpty { host },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    if (item.snippet.isNotEmpty()) {
                                        val isLong = item.snippet.length > 160 || item.snippet.count { it == '\n' } >= 3
                                        SelectionContainer {
                                            Text(
                                                text = item.snippet,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = if (snippetExpanded) Int.MAX_VALUE else 3,
                                                overflow = if (snippetExpanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (isLong) {
                                            TextButton(
                                                onClick = {
                                                    expandedSnippetIndices =
                                                        if (snippetExpanded) {
                                                            expandedSnippetIndices - index
                                                        } else {
                                                            expandedSnippetIndices + index
                                                        }
                                                },
                                                modifier = Modifier.heightIn(min = 40.dp),
                                            ) {
                                                Text(
                                                    text =
                                                        if (snippetExpanded) {
                                                            if (english) "Show less" else "收起摘要"
                                                        } else {
                                                            if (english) "Show more" else "展开摘要"
                                                        },
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val remaining = evidence.results.size - visibleCount
                    if (remaining > 0) {
                        TextButton(
                            onClick = {
                                visibleCount =
                                    minOf(
                                        evidence.results.size,
                                        visibleCount + GenericWebSearchEvidenceParser.INITIAL_BATCH_SIZE,
                                    )
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text =
                                    if (english) "Show $remaining more results" else "展开其余 $remaining 条结果",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SearchMetaPill(
    text: String,
    emphasized: Boolean = false,
) {
    Surface(
        shape = KiyoriUiShapes.small,
        color =
            if (emphasized) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal,
            color =
                if (emphasized) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
