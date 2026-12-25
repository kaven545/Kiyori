package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserCookieUiState
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.browser.browser.isSupportedBrowserCookieUrl
import com.kiyori.runtime.browser.browser.parseBrowserCookieHeader
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriStatusChip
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
    val reducedMotion = rememberKiyoriReducedMotion()
    val copiedMessage = stringResource(R.string.web_session_cookie_reader_copied)
    val header = state.header
    val cookies = remember(header) { header?.let(::parseBrowserCookieHeader).orEmpty() }
    val targetUrl = state.targetUrl.ifBlank { currentPageUrl }
    val supported = isSupportedBrowserCookieUrl(targetUrl)

    LaunchedEffect(Unit) {
        if (cookieReaderEnabled && supported) {
            onRefresh()
        }
    }

    Box(
        modifier = modifier.fillMaxSize().background(mist.sheetFallbackFill),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            WebSessionDrawerHeader(
                title = stringResource(R.string.web_session_cookie_reader_title),
                leadingIcon = Icons.Filled.Lock,
                tone = WebSessionBrowserMenuTone.PLUGINS,
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                countText = targetUrl.takeIf { supported }?.let {
                    pluralStringResource(
                        R.plurals.web_session_cookie_reader_count,
                        cookies.size,
                        cookies.size,
                    )
                },
                actions = {
                    IconButton(
                        onClick = onRefresh,
                        enabled = cookieReaderEnabled && supported,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.web_session_cookie_reader_refresh),
                        )
                    }
                },
            )
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .animateContentSize(animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        WebSessionBrowserMenuIconBadge(
                            imageVector = Icons.Filled.Lock,
                            tone = WebSessionBrowserMenuTone.PLUGINS,
                            contentDescription = null,
                            containerSize = 36.dp,
                            iconSize = 18.dp,
                            shape = CircleShape,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text =
                                        if (supported) {
                                            stringResource(R.string.web_session_cookie_reader_current_page)
                                        } else {
                                            stringResource(R.string.web_session_cookie_reader_unsupported_title)
                                        },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                KiyoriStatusChip(
                                    text =
                                        if (cookieReaderEnabled && supported) {
                                            pluralStringResource(
                                                R.plurals.web_session_cookie_reader_count,
                                                cookies.size,
                                                cookies.size,
                                            )
                                        } else if (!cookieReaderEnabled) {
                                            stringResource(R.string.web_session_userscript_status_disabled)
                                        } else {
                                            stringResource(R.string.web_session_plugins_unsupported)
                                        },
                                    tone =
                                        when {
                                            cookieReaderEnabled && supported -> KiyoriSemanticTone.GREEN
                                            !cookieReaderEnabled -> KiyoriSemanticTone.ORANGE
                                            else -> KiyoriSemanticTone.RED
                                        },
                                    showDot = true,
                                )
                            }
                            Text(
                                text =
                                    targetUrl.ifBlank {
                                        stringResource(R.string.web_session_cookie_reader_no_active_page)
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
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
                    state.errorMessage != null ->
                        WebSessionEmptyState(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.web_session_cookie_reader_error_title),
                            message = state.errorMessage,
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
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = pluralStringResource(
                                    R.plurals.web_session_cookie_reader_count,
                                    cookies.size,
                                    cookies.size,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { heading() },
                            )
                            OutlinedButton(
                                onClick = {
                                    val clipboard =
                                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("web_cookie", header))
                                    snackbarFeedback.show(copiedMessage)
                                },
                                shape = KiyoriUiShapes.pill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.web_session_cookie_reader_copy_all),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }

                        cookies.forEach { cookie ->
                            KiyoriGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 14.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = cookie.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            val clipboard =
                                                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(
                                                ClipData.newPlainText(cookie.name, "${cookie.name}=${cookie.value}"),
                                            )
                                            snackbarFeedback.show(copiedMessage)
                                        },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = stringResource(R.string.copy),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.small,
                                    color = mist.sunkenFill,
                                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = cookie.value,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }

                        KiyoriInlineNotice(
                            title = stringResource(R.string.web_session_cookie_reader_warning),
                            icon = Icons.Filled.Warning,
                            tone = KiyoriSemanticTone.RED,
                        )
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
