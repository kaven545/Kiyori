package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.logging.KiyoriLogger
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class AcademicPaperItem(
    val title: String,
    val authors: String?,
    val year: String?,
    val venue: String?,
    val identifier: String?,
    val url: String?,
    val citations: Int?,
    val summary: String?,
)

internal data class AcademicSearchEvidence(
    val sourceZh: String,
    val sourceEn: String,
    val query: String?,
    val papers: List<AcademicPaperItem>,
)

internal object AcademicSearchEvidenceParser {
    private val SUPPORTED_PREFIXES =
        listOf(
            "arxiv_search:",
            "crossref_search:",
            "openalex_search:",
            "pubmed_search:",
            "semantic_scholar_search:",
        )

    fun parse(toolName: String, resultContent: String): AcademicSearchEvidence? {
        val normalized = toolName.trim().lowercase(Locale.ROOT)
        val matchedPrefix = SUPPORTED_PREFIXES.firstOrNull { normalized.startsWith(it) } ?: return null
        val trimmed = resultContent.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null

        val rootObj: JSONObject? = if (trimmed.startsWith("{")) runCatching { JSONObject(trimmed) }.getOrNull() else null
        if (rootObj != null && rootObj.has("success") && !rootObj.optBoolean("success", true)) return null

        val container = rootObj?.optJSONObject("data") ?: rootObj
        val rawArray: JSONArray? =
            when {
                trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
                container != null ->
                    container.optJSONArray("papers")
                        ?: container.optJSONArray("results")
                        ?: container.optJSONArray("works")
                        ?: container.optJSONArray("articles")
                        ?: container.optJSONArray("items")
                        ?: rootObj?.optJSONArray("data")
                else -> null
            }

        val papers = mutableListOf<AcademicPaperItem>()
        if (rawArray != null) {
            for (i in 0 until rawArray.length()) {
                val obj = rawArray.optJSONObject(i) ?: continue
                parsePaperObject(obj)?.let(papers::add)
            }
        } else if (container != null && container.has("title")) {
            parsePaperObject(container)?.let(papers::add)
        }

        if (papers.isEmpty()) return null

        val (sourceZh, sourceEn) =
            when (matchedPrefix) {
                "arxiv_search:" -> "arXiv 预印本" to "arXiv Preprints"
                "crossref_search:" -> "Crossref 文献" to "Crossref"
                "openalex_search:" -> "OpenAlex 学术" to "OpenAlex"
                "pubmed_search:" -> "PubMed 生物医学" to "PubMed"
                else -> "Semantic Scholar" to "Semantic Scholar"
            }

        val query =
            container?.optString("query", "")?.trim()?.ifEmpty { null }
                ?: rootObj?.optString("query", "")?.trim()?.ifEmpty { null }

        return AcademicSearchEvidence(
            sourceZh = sourceZh,
            sourceEn = sourceEn,
            query = query,
            papers = papers,
        )
    }

    private fun parsePaperObject(obj: JSONObject): AcademicPaperItem? {
        val title = obj.optString("title", "").trim()
        if (title.isEmpty()) return null

        val authors =
            when (val rawAuthors = obj.opt("authors") ?: obj.opt("author")) {
                is JSONArray -> {
                    val names =
                        buildList {
                            for (i in 0 until minOf(rawAuthors.length(), 4)) {
                                val item = rawAuthors.opt(i)
                                val name =
                                    when (item) {
                                        is String -> item.trim()
                                        is JSONObject ->
                                            item.optString("name", "").trim().ifEmpty {
                                                listOf(
                                                    item.optString("given", "").trim(),
                                                    item.optString("family", "").trim(),
                                                ).filter(String::isNotEmpty).joinToString(" ")
                                            }
                                        else -> ""
                                    }
                                if (name.isNotEmpty()) add(name)
                            }
                        }
                    if (names.isEmpty()) null
                    else if (rawAuthors.length() > 4) "${names.joinToString(", ")} et al."
                    else names.joinToString(", ")
                }
                is String -> rawAuthors.trim().ifEmpty { null }
                else -> null
            }

        val year =
            obj.optString("year", "").trim().ifEmpty {
                obj.optString("publication_year", "").trim().ifEmpty {
                    obj.optString("published", "").trim().take(4).takeIf { it.all(Char::isDigit) && it.length == 4 }.orEmpty()
                }
            }.ifEmpty { null }

        val venue =
            obj.optString("venue", "").trim().ifEmpty {
                obj.optString("journal", "").trim().ifEmpty {
                    obj.optString("source", "").trim()
                }
            }.ifEmpty { null }

        val doi = obj.optString("doi", "").trim().ifEmpty { null }
        val arxivId = obj.optString("arxiv_id", "").trim().ifEmpty { obj.optString("id", "").trim().takeIf { it.contains("arxiv", true) }.orEmpty() }.ifEmpty { null }
        val pmid = obj.optString("pmid", "").trim().ifEmpty { null }
        val identifier =
            when {
                doi != null -> "DOI: $doi"
                arxivId != null -> "arXiv: ${arxivId.substringAfterLast('/')}"
                pmid != null -> "PMID: $pmid"
                else -> null
            }

        val url =
            listOf(
                obj.optString("url", ""),
                obj.optString("pdf_url", ""),
                obj.optString("link", ""),
                doi?.let { "https://doi.org/$it" }.orEmpty(),
            ).firstOrNull { GenericWebSearchEvidenceParser.isHttpUrl(it) }?.trim()

        val citations =
            when {
                obj.has("citationCount") && !obj.isNull("citationCount") -> obj.optInt("citationCount", -1).takeIf { it >= 0 }
                obj.has("citation_count") && !obj.isNull("citation_count") -> obj.optInt("citation_count", -1).takeIf { it >= 0 }
                obj.has("cited_by_count") && !obj.isNull("cited_by_count") -> obj.optInt("cited_by_count", -1).takeIf { it >= 0 }
                else -> null
            }

        val summary =
            obj.optJSONObject("tldr")?.optString("text", "")?.trim()?.ifEmpty { null }
                ?: obj.optString("abstract", "").trim().ifEmpty { null }
                ?: obj.optString("summary", "").trim().ifEmpty { null }

        return AcademicPaperItem(
            title = title,
            authors = authors,
            year = year,
            venue = venue,
            identifier = identifier,
            url = url,
            citations = citations,
            summary = summary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcademicSearchToolResultDisplay(
    evidence: AcademicSearchEvidence,
    renderInstanceKey: Any?,
    modifier: Modifier = Modifier,
) {
    val appLocale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val isZh = appLocale.language.startsWith("zh", ignoreCase = true)
    val uriHandler = LocalUriHandler.current
    val accent = KiyoriSemanticTone.PURPLE.resolveColors()
    var showAll by remember(renderInstanceKey, evidence.papers.size) { mutableStateOf(false) }
    val visiblePapers = if (showAll) evidence.papers else evidence.papers.take(4)

    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.size(30.dp),
                    shape = KiyoriUiShapes.control,
                    color = accent.container,
                ) {
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            tint = accent.icon,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isZh) evidence.sourceZh else evidence.sourceEn,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!evidence.query.isNullOrBlank()) {
                        Text(
                            text = evidence.query,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(shape = KiyoriUiShapes.pill, color = accent.container) {
                    Text(
                        text = if (isZh) "${evidence.papers.size} 篇" else "${evidence.papers.size} papers",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = accent.icon,
                    )
                }
            }

            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visiblePapers.forEachIndexed { idx, paper ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                        AcademicPaperRow(
                            paper = paper,
                            isZh = isZh,
                            onOpenUrl = { targetUrl ->
                                runCatching { uriHandler.openUri(targetUrl) }
                                    .onFailure { KiyoriLogger.w("AcademicSearchCard", "Failed to open $targetUrl: ${it.message}") }
                            },
                        )
                    }
                }
            }

            if (evidence.papers.size > 4) {
                TextButton(
                    onClick = { showAll = !showAll },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(
                        text =
                            if (showAll) {
                                if (isZh) "收起列表" else "Show less"
                            } else {
                                if (isZh) "展开全部 ${evidence.papers.size} 篇文献" else "Show all ${evidence.papers.size} papers"
                            },
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (showAll) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AcademicPaperRow(
    paper: AcademicPaperItem,
    isZh: Boolean,
    onOpenUrl: (String) -> Unit,
) {
    var summaryExpanded by remember(paper.title) { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier =
                if (paper.url != null) {
                    Modifier.fillMaxWidth().clickable { onOpenUrl(paper.url) }
                } else {
                    Modifier.fillMaxWidth()
                },
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = paper.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (paper.url != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (paper.url != null) {
                Icon(
                    imageVector = Icons.Default.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp).padding(top = 2.dp),
                )
            }
        }
        if (!paper.authors.isNullOrBlank()) {
            Text(
                text = paper.authors,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            paper.year?.let { AcademicMetaChip(it) }
            paper.venue?.let { AcademicMetaChip(it) }
            paper.citations?.let { AcademicMetaChip(if (isZh) "被引 $it" else "$it cites") }
            paper.identifier?.let { AcademicMetaChip(it) }
        }
        if (!paper.summary.isNullOrBlank()) {
            Text(
                text = paper.summary,
                modifier = Modifier.fillMaxWidth().clickable { summaryExpanded = !summaryExpanded },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (summaryExpanded) 12 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AcademicMetaChip(text: String) {
    Surface(
        shape = KiyoriUiShapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
