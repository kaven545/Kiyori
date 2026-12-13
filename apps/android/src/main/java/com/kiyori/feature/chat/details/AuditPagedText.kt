package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import kotlinx.coroutines.launch

internal const val AUDIT_TEXT_PAGE_SIZE = 12_000

// 仅当命中横跨页边界时缩短第一页，让命中从下一页开头完整呈现。相邻页共用偏移，
// 既不通过重叠文本伪造命中，也不把超过单页容量的长查询一次排版。
internal fun auditPageOffset(start: Int, length: Int): Int {
    if (length !in 1..AUDIT_TEXT_PAGE_SIZE) return 0
    val left = AUDIT_TEXT_PAGE_SIZE - start % AUDIT_TEXT_PAGE_SIZE
    return if (length > left) left else 0
}

internal fun auditTextPage(text: String, page: Int, offset: Int = 0): String {
    var start = (page.toLong() * AUDIT_TEXT_PAGE_SIZE - offset).coerceIn(0L, text.length.toLong()).toInt()
    var end = ((page.toLong() + 1) * AUDIT_TEXT_PAGE_SIZE - offset).coerceIn(start.toLong(), text.length.toLong()).toInt()
    // 页边界不能切开 UTF-16 代理对；相邻页面使用同一调整，既不丢字也不重复。
    if (start in 1 until text.length && text[start].isLowSurrogate() && text[start - 1].isHighSurrogate()) start--
    if (end in 1 until text.length && text[end].isLowSurrogate() && text[end - 1].isHighSurrogate()) end--
    return text.substring(start, end)
}

@Composable
internal fun highlightFirstMatch(text: String, query: String): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return remember(text, query, colors) {
        val index = if (query.isBlank()) -1 else text.indexOf(query, ignoreCase = true)
        buildAnnotatedString {
            append(text)
            if (index >= 0) {
                addStyle(
                    SpanStyle(
                        background = colors.primaryContainer,
                        color = colors.onPrimaryContainer,
                        fontWeight = FontWeight.Medium,
                    ),
                    index,
                    index + query.length,
                )
            }
        }
    }
}

@Composable
internal fun AuditPagedText(text: String, searchQuery: String? = null, prose: Boolean = false) {
    val match =
        remember(text, searchQuery, prose) {
            val terms = if (prose) listOf(searchQuery.orEmpty()) else searchQuery.orEmpty().split(Regex("\\s+"))
            terms
                .asSequence()
                .filter(String::isNotBlank)
                .map { it to text.indexOf(it, ignoreCase = true) }
                .filter { it.second >= 0 }
                .minByOrNull { it.second }
        }
    val offset = match?.let { auditPageOffset(it.second, it.first.length) } ?: 0
    val count = ((text.length.toLong() + offset + AUDIT_TEXT_PAGE_SIZE - 1) / AUDIT_TEXT_PAGE_SIZE).toInt().coerceAtLeast(1)
    var selectedPage by rememberSaveable(text, searchQuery) {
        mutableIntStateOf((((match?.second ?: 0).toLong() + offset) / AUDIT_TEXT_PAGE_SIZE).toInt())
    }
    val page = selectedPage.coerceIn(0, count - 1)
    val visible = remember(text, page, offset) { auditTextPage(text, page, offset) }
    val content = highlightFirstMatch(visible, match?.first.orEmpty())
    val hit = content.spanStyles.firstOrNull()?.start
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var hitBounds by remember(content) { mutableStateOf<Rect?>(null) }
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 页码和切换操作放在正文之前，不必先滚过一万多字才能换页。
        if (count > 1 || hitBounds != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                    if (count > 1) {
                        Text(
                            text =
                                stringResource(
                                    if (prose) R.string.agent_prose_page else R.string.conversation_audit_text_page,
                                    page + 1,
                                    count,
                                    text.length,
                                ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (count > 1) {
                            TextButton(onClick = { selectedPage = page - 1 }, enabled = page > 0) {
                                Text(stringResource(R.string.conversation_audit_previous_page))
                            }
                        }
                        hitBounds?.let { rect ->
                            TextButton(
                                onClick = {
                                    focus.clearFocus()
                                    scope.launch { requester.bringIntoView(rect) }
                                },
                            ) {
                                Text(stringResource(R.string.agent_go_match))
                            }
                        }
                        if (count > 1) {
                            TextButton(onClick = { selectedPage = page + 1 }, enabled = page + 1 < count) {
                                Text(stringResource(R.string.conversation_audit_next_page))
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = content,
            modifier = Modifier.bringIntoViewRequester(requester),
            style = if (prose) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall,
            fontFamily = if (prose) null else FontFamily.Monospace,
            color = if (prose) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant,
            onTextLayout = { layout ->
                // 只在用户点按时滚动。批量展开不能把用户带到另一个事件的匹配处。
                hitBounds =
                    if (hit != null && layout.getLineForOffset(hit) >= 4) {
                        val box = layout.getBoundingBox(hit)
                        box.copy(
                            top = (box.top - box.height * 2).coerceAtLeast(0f),
                            bottom = (box.bottom + box.height * 2).coerceAtMost(layout.size.height.toFloat()),
                        )
                    } else null
            },
        )
    }
}
