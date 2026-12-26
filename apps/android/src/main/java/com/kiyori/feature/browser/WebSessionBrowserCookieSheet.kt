package com.kiyori.feature.browser

import com.kiyori.runtime.browser.browser.browserCookieHost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.TextButton
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserCookieUiState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.runtime.browser.browser.isSupportedBrowserCookieUrl
import com.kiyori.runtime.browser.browser.parseBrowserCookieHeader
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback

@Composable
internal fun WebSessionBrowserCookieSheet(
    state: BrowserCookieUiState,
    currentPageUrl: String,
    cookieReaderEnabled: Boolean,
    onRefresh: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mist = kiyoriMistBackdropColors()
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val copiedMessage = stringResource(R.string.web_session_cookie_reader_copied)
    val targetUrl = currentPageUrl.trim()
    val supported = isSupportedBrowserCookieUrl(targetUrl)
    // 切页后旧快照不参与显示或复制。显隐状态仅驻留当前组合。
    val snapshot = state.takeIf { it.targetUrl == targetUrl && cookieReaderEnabled && supported }
    val header = snapshot?.header
    val cookies = remember(header) { header?.let(::parseBrowserCookieHeader).orEmpty() }
    var expanded by remember(targetUrl) { mutableStateOf(false) }
    var revealed by remember(targetUrl, header, snapshot?.updatedAt) { mutableStateOf<Int?>(null) }
    val domain = remember(targetUrl) { browserCookieHost(targetUrl) }

    fun copy(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
        snackbarFeedback.show(copiedMessage)
    }

    LaunchedEffect(currentPageUrl, cookieReaderEnabled) {
        if (cookieReaderEnabled && supported) {
            onRefresh()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BrowserExtensionBar(
                title = stringResource(R.string.web_session_cookie_reader_title),
                onBack = onNavigateBack,
                actions = {
                    IconButton(
                        onClick = { revealed = null; onRefresh() },
                        enabled = cookieReaderEnabled && supported,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, stringResource(R.string.web_session_cookie_reader_refresh))
                    }
                },
            )
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            domain.ifBlank { stringResource(R.string.web_session_cookie_reader_no_active_page) },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (header != null && state.errorMessage == null) {
                            Text(
                                pluralStringResource(R.plurals.web_session_cookie_reader_count, cookies.size, cookies.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (targetUrl.isNotBlank()) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起网址" else "完整网址")
                        }
                    }
                }
                if (expanded) {
                    SelectionContainer { Text(targetUrl, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
                when {
                    !cookieReaderEnabled ->
                        WebSessionEmptyState(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.web_session_cookie_reader_disabled_title),
                            message = stringResource(R.string.web_session_cookie_reader_disabled_message),
                            tone = WebSessionBrowserMenuTone.PLUGINS,
                        )
                    !supported ->
                        WebSessionEmptyState(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.web_session_cookie_reader_unsupported_title),
                            message = stringResource(R.string.web_session_cookie_reader_unsupported_message),
                            tone = WebSessionBrowserMenuTone.PLUGINS,
                        )
                    snapshot?.errorMessage != null ->
                        WebSessionEmptyState(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.web_session_cookie_reader_error_title),
                            message = snapshot.errorMessage,
                            tone = KiyoriSemanticTone.RED,
                        )
                    header == null ->
                        WebSessionEmptyState(
                            icon = Icons.Outlined.Refresh,
                            title = stringResource(R.string.web_session_cookie_reader_not_loaded_title),
                            message = stringResource(R.string.web_session_cookie_reader_not_loaded_message),
                            tone = WebSessionBrowserMenuTone.PLUGINS,
                        )
                    cookies.isEmpty() ->
                        WebSessionEmptyState(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.web_session_cookie_reader_empty_title),
                            message = stringResource(R.string.web_session_cookie_reader_empty_message),
                            tone = WebSessionBrowserMenuTone.PLUGINS,
                        )
                    else -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Warning, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                            Text(
                                stringResource(R.string.web_session_cookie_reader_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Cookie 列表", style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f).semantics { heading() },
                            )
                            TextButton(onClick = { copy("web_cookie", header) }) {
                                Text(stringResource(R.string.web_session_cookie_reader_copy_all))
                            }
                        }
                        KiyoriGlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp)) {
                            cookies.forEachIndexed { index, cookie ->
                                val visible = revealed == index
                                if (index != 0) HorizontalDivider(
                                    thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider,
                                )
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(cookie.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        if (visible) {
                                            SelectionContainer {
                                                Text(cookie.value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                            }
                                        } else {
                                            Text("••••••••", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    IconButton(onClick = { revealed = if (visible) null else index }) {
                                        Icon(
                                            if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            (if (visible) "隐藏 " else "显示 ") + cookie.name,
                                        )
                                    }
                                    IconButton(onClick = { copy(cookie.name, cookie.name + "=" + cookie.value) }) {
                                        Icon(Icons.Outlined.ContentCopy, "复制 " + cookie.name)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}
