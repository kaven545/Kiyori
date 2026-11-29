package com.kiyori.runtime.browser.browser

import android.content.Intent
import android.webkit.CookieManager
import androidx.core.net.toUri
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryMediaOrigin
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.resolveWebSessionHistoryMediaOrigin
import com.ai.assistance.operit.ui.features.player.PlayerActivity
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.player.PlayerMediaRequest
import com.kiyori.runtime.player.PlayerMediaSource
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerQueueResolver
import com.kiyori.runtime.player.PlayerRuntimeState
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import java.util.UUID
import kotlinx.coroutines.launch

internal enum class BrowserHistoryMediaLaunchMode {
    BROWSER_PRESENTATION_REQUEST,
    DIRECT_FULLSCREEN_ACTIVITY,
}

internal fun StandardBrowserSessionTools.playMediaCandidate(candidateId: String): Boolean =
    openMediaCandidate(candidateId, PlayerPresentation.FULLSCREEN_PLAYER)

internal fun StandardBrowserSessionTools.playMediaCandidateFloating(candidateId: String): Boolean =
    openMediaCandidate(candidateId, PlayerPresentation.FLOATING_PLAYER)

/**
 * 边下边播：为嗅探到的媒体候选立即启动（或复用）内置下载任务，同时交由唯一 PlayerSession
 * 打开全屏播放，避免等待整文件落盘或分段合并即可立即观看与拖拽进度。
 */
internal fun StandardBrowserSessionTools.playWhileDownloadingMediaCandidate(
    candidateId: String,
): Boolean =
    runOnMainSync {
        val browserSession = getActiveSessionOnMain() ?: return@runOnMainSync false
        val candidate = findMediaCandidate(browserSession, candidateId) ?: return@runOnMainSync false
        if (!candidate.downloadReady || !isBrowserDownloadNetworkUrl(candidate.url)) {
            return@runOnMainSync false
        }
        check(candidate.documentToken.isNotBlank()) {
            "Browser media candidate has no document token"
        }
        check(candidate.documentToken == browserSession.credentialDocumentToken) {
            "Browser media candidate belongs to a different document"
        }
        val downloadManager = BrowserDownloadManager.getInstance(context)
        val existingTask = downloadManager.findReusableTaskForUrl(candidate.url)
        val task =
            if (existingTask != null) {
                if (existingTask.status == BrowserDownloadStatus.PAUSED || existingTask.status == BrowserDownloadStatus.CANCELED) {
                    downloadManager.performAction(existingTask.id, BrowserDownloadAction.RESUME)
                } else if (existingTask.status == BrowserDownloadStatus.FAILED) {
                    downloadManager.performAction(existingTask.id, BrowserDownloadAction.RETRY)
                }
                existingTask
            } else {
                val mimeType = candidate.displayMimeType
                val fileName = resolveBrowserDownloadFileName(candidate.url, candidate.contentDisposition, mimeType)
                runCatching {
                    downloadManager.startHttpDownload(
                        sessionId = browserSession.id,
                        url = candidate.url,
                        suggestedFileName = fileName,
                        mimeType = mimeType,
                        headers = candidate.requestHeaders,
                    )
                }.onFailure { error ->
                    AppLogger.e("BrowserPlayerSupport", "Failed to start background download for play-while-downloading", error)
                }.getOrNull()
            }
        if (task != null && task.status == BrowserDownloadStatus.COMPLETED) {
            val opened = downloadManager.openDownloadedFile(task.id)
            if (opened) return@runOnMainSync true
        }
        val startedPlayback = openMediaCandidate(candidateId, PlayerPresentation.FULLSCREEN_PLAYER)
        if (startedPlayback) {
            recordBrowserDiagnostic(
                level = BrowserDiagnosticLevel.INFO,
                category = BrowserDiagnosticCategory.MEDIA,
                event = "MEDIA_PLAY_WHILE_DOWNLOADING",
                session = browserSession,
                documentToken = candidate.documentToken,
                details = mapOf(
                    "candidateId" to candidate.id,
                    "downloadTaskId" to (task?.id ?: "none"),
                ),
            )
            showToast(
                if (task != null) "已开始边下边播，后台同步下载中"
                else "已开始播放",
            )
        }
        startedPlayback
    }

internal fun shouldAttemptAutomaticFloatingPlayback(
    hasMedia: Boolean,
    presentation: PlayerPresentation,
    activeDocumentToken: String,
    consumedDocumentToken: String?,
    pageLoaded: Boolean,
    isLoading: Boolean,
): Boolean =
    activeDocumentToken.isNotBlank() &&
        consumedDocumentToken != activeDocumentToken &&
        !hasMedia &&
        presentation == PlayerPresentation.BROWSER_ONLY &&
        pageLoaded &&
        !isLoading

internal fun isDuplicateBrowserPlayerHandoff(
    state: PlayerSessionState,
    candidateId: String,
    presentation: PlayerPresentation,
): Boolean =
    state.request?.requestId == candidateId &&
        state.presentation == presentation &&
        state.runtimeState != PlayerRuntimeState.STOPPED &&
        state.runtimeState != PlayerRuntimeState.DEAD &&
        state.runtimeState != PlayerRuntimeState.CLOSING &&
        state.error == null

private fun StandardBrowserSessionTools.openMediaCandidate(
    candidateId: String,
    requestedPresentation: PlayerPresentation,
): Boolean =
    runOnMainSync {
        val needsPermission = requestedPresentation == PlayerPresentation.FLOATING_PLAYER && !android.provider.Settings.canDrawOverlays(context)
        val presentation = if (needsPermission) PlayerPresentation.FULLSCREEN_PLAYER else requestedPresentation
        val browserSession = getActiveSessionOnMain() ?: return@runOnMainSync false
        val candidate = findMediaCandidate(browserSession, candidateId) ?: return@runOnMainSync false
        require(candidate.isActionableMedia) {
            "Media candidate is not an actionable media: ${candidate.url}"
        }
        check(candidate.documentToken.isNotBlank()) {
            "Browser media candidate has no document token"
        }
        check(candidate.documentToken == browserSession.credentialDocumentToken) {
            "Browser media candidate belongs to a different document"
        }
        val playerSession = PlayerSession.getInstance(context)
        if (
            isDuplicateBrowserPlayerHandoff(
                state = playerSession.state.value,
                candidateId = candidate.id,
                presentation = presentation,
            )
        ) {
            if (needsPermission) {
                context.startActivity(PlayerActivity.createReuseSessionIntent(context, requestFloating = true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            browserSession.automaticFloatingConsumedDocumentToken = candidate.documentToken
            notifySessionStateChanged(browserSession)
            return@runOnMainSync true
        }
        playerSession.open(
            request =
                createBrowserPlayerMediaRequest(
                    sessionId = browserSession.id,
                    title = browserMediaCandidateTitle(browserSession, candidate),
                    candidate = candidate,
                ),
            presentation = presentation,
        )
        val acceptedState = playerSession.state.value
        if (
            acceptedState.request?.requestId != candidate.id ||
                acceptedState.presentation != presentation ||
                acceptedState.runtimeState == PlayerRuntimeState.CLOSING
        ) {
            return@runOnMainSync false
        }
        recordBrowserDiagnostic(
            level = BrowserDiagnosticLevel.INFO,
            category = BrowserDiagnosticCategory.MEDIA,
            event = "PLAYER_HANDOFF",
            session = browserSession,
            documentToken = candidate.documentToken,
            details =
                mapOf(
                    "candidateId" to candidate.id,
                    "requestId" to candidate.id,
                    "presentation" to presentation.name,
                    "transportOwner" to "MAIN_PROCESS_PLAYER_SESSION",
                ),
        )
        if (presentation == PlayerPresentation.FULLSCREEN_PLAYER) {
            if (needsPermission) {
                context.startActivity(PlayerActivity.createReuseSessionIntent(context, requestFloating = true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else playerSession.requestFullscreenActivityLaunchWhenReady()
        }
        browserSession.automaticFloatingConsumedDocumentToken = candidate.documentToken
        notifySessionStateChanged(browserSession)
        refreshSessionUiOnMain(browserSession.id)
        true
    }

internal fun StandardBrowserSessionTools.downloadMediaCandidate(
    candidateId: String,
    sourceSessionId: String? = null,
    destination: BrowserDownloadDestination = BrowserDownloadDestination.FollowSettings,
): Boolean =
    runOnMainSync {
        val browserSession =
            if (sourceSessionId == null) {
                getActiveSessionOnMain()
            } else {
                sessionById(sourceSessionId)
            } ?: return@runOnMainSync false
        val candidate = findMediaCandidate(browserSession, candidateId) ?: return@runOnMainSync false
        startMediaCandidateDownload(browserSession, candidate, destination).also { accepted ->
            if (accepted) {
                recordBrowserDiagnostic(
                    level = BrowserDiagnosticLevel.INFO,
                    category = BrowserDiagnosticCategory.MEDIA,
                    event = "MEDIA_DOWNLOAD_REQUESTED",
                    session = browserSession,
                    documentToken = candidate.documentToken,
                    details = mapOf("candidateId" to candidate.id, "url" to candidate.url),
                )
            }
        }
    }

internal fun StandardBrowserSessionTools.closePlayerOwnedByBrowserSession(sessionId: String) {
    val playerSession = PlayerSession.getInstance(context)
    if (playerSession.state.value.request?.sourceSessionId == sessionId) {
        playerSession.close()
    }
}

internal fun StandardBrowserSessionTools.launchBrowserPlayerFullscreenActivity() {
    context.startActivity(
        PlayerActivity.createReuseSessionIntent(context).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
}

internal fun StandardBrowserSessionTools.playHistoryMedia(
    entry: WebSessionHistoryEntry,
    launchMode: BrowserHistoryMediaLaunchMode =
        BrowserHistoryMediaLaunchMode.BROWSER_PRESENTATION_REQUEST,
): Boolean =
    runOnMainSync {
        require(
            entry.category == WebSessionHistoryCategory.VIDEO ||
                entry.category == WebSessionHistoryCategory.MUSIC
        ) {
            "Only media history entries can be sent to PlayerSession"
        }
        val origin =
            entry.mediaOrigin ?: resolveWebSessionHistoryMediaOrigin(entry.url)
        val headers = linkedMapOf<String, String>()
        if (origin == WebSessionHistoryMediaOrigin.ONLINE) {
            // 持久化历史不能依赖某个仍存活的标签。使用普通 Profile 的持久身份，才能让冷启动
            // 和同进程重播遵守同一个请求合同；无痕候选不会写入这份共享历史。
            headers["User-Agent"] =
                resolveWebSessionUserAgent(
                    settings = browserSettingsStore.current,
                    targetUrl = entry.url,
                    sessionUserAgent = null,
                ).userAgent
            CookieManager.getInstance()
                .getCookie(entry.url)
                ?.takeIf(String::isNotBlank)
                ?.let { value -> headers["Cookie"] = value }
            entry.sourcePageUrl
                .takeIf(String::isNotBlank)
                ?.let { value -> headers["Referer"] = value }
        }
        val playerSession = PlayerSession.getInstance(context)
        val request = createHistoryPlayerMediaRequest(entry = entry, headers = headers)
        playerSession.open(
            request = request,
            presentation = PlayerPresentation.FULLSCREEN_PLAYER,
        )
        if (origin == WebSessionHistoryMediaOrigin.LOCAL) {
            ioScope.launch {
                try {
                    val queue = PlayerQueueResolver.resolve(context.applicationContext, request)
                    StandardBrowserSessionTools.mainHandler.post {
                        playerSession.replaceQueueForCurrent(request.requestId, queue)
                    }
                } catch (error: Exception) {
                    AppLogger.e(
                        "BrowserPlayerSupport",
                        "Failed to restore the local history playback queue",
                        error,
                    )
                }
            }
        }
        when (launchMode) {
            BrowserHistoryMediaLaunchMode.BROWSER_PRESENTATION_REQUEST ->
                playerSession.requestFullscreenActivityLaunchWhenReady()
            BrowserHistoryMediaLaunchMode.DIRECT_FULLSCREEN_ACTIVITY -> {
                // 负一屏属于 App Shell；此时 Browser Screen 未挂载，无法消费一次性全屏请求。
                // 直接启动同一个 PlayerActivity，避免已建立的 PlayerSession 停留在不可见状态。
                launchBrowserPlayerFullscreenActivity()
            }
        }
        true
    }

private fun browserMediaCandidateTitle(
    session: BrowserToolSession,
    candidate: BrowserMediaCandidate,
): String =
    candidate.pageTitle.takeIf(String::isNotBlank)
        ?: session.pageTitle.takeIf(String::isNotBlank)
        ?: candidate.url.toUri().lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
        ?: "网页视频"

internal fun createBrowserPlayerMediaRequest(
    sessionId: String,
    title: String,
    candidate: BrowserMediaCandidate,
): PlayerMediaRequest {
    val sourceProfile =
        requireNotNull(WebSessionProfile.fromWireName(candidate.sourceProfile)) {
            "Browser media candidate has an unknown source profile: ${candidate.sourceProfile}"
        }
    return PlayerMediaRequest(
        requestId = candidate.id,
        uri = candidate.url,
        title = title,
        headers = candidate.requestHeaders,
        source = PlayerMediaSource.BROWSER_CANDIDATE,
        sourceSessionId = sessionId,
        cookieScopeUrl = candidate.cookieScopeUrl,
        sourcePageUrl = candidate.pageUrl,
        persistPlaybackHistory = sourceProfile.shouldPersistBrowserHistory,
        downloadMimeType = candidate.displayMimeType,
    )
}

internal fun createHistoryPlayerMediaRequest(
    entry: WebSessionHistoryEntry,
    headers: Map<String, String>,
    requestId: String = UUID.randomUUID().toString(),
): PlayerMediaRequest {
    require(
        entry.category == WebSessionHistoryCategory.VIDEO ||
            entry.category == WebSessionHistoryCategory.MUSIC
    ) {
        "Only media history entries can be sent to PlayerSession"
    }
    val origin =
        entry.mediaOrigin ?: resolveWebSessionHistoryMediaOrigin(entry.url)
    return PlayerMediaRequest(
        requestId = requestId,
        uri = entry.url,
        title = entry.title,
        headers = headers,
        source =
            when (origin) {
                WebSessionHistoryMediaOrigin.ONLINE -> PlayerMediaSource.HISTORY_REPLAY
                WebSessionHistoryMediaOrigin.LOCAL -> PlayerMediaSource.EXTERNAL_INTENT
            },
        cookieScopeUrl =
            entry.url.takeIf { origin == WebSessionHistoryMediaOrigin.ONLINE },
        sourcePageUrl = entry.sourcePageUrl.takeIf(String::isNotBlank),
    )
}
