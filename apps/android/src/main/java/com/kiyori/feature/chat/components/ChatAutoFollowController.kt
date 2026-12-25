package com.kiyori.feature.chat.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException

/**
 * Default tolerance (in dp) from the bottom edge within which a downward user scroll re-engages
 * auto-follow, matching dsh-Go's `chat_list_follow.dart` sticky-bottom feel.
 */
internal const val CHAT_AUTO_FOLLOW_BOTTOM_TOLERANCE_DP: Float = 24f

/**
 * Maximum incremental growth (in px) during active streaming that snaps immediately to the bottom
 * instead of launching overlapping smooth animations every 200ms flush.
 */
internal const val CHAT_AUTO_FOLLOW_SNAP_THRESHOLD_PX: Int = 180

internal enum class UserScrollFollowDecision {
    PAUSE_AUTO_FOLLOW,
    RESUME_AUTO_FOLLOW,
    NO_CHANGE,
}

internal enum class ChatFollowScrollMode {
    NONE,
    SNAP,
    SMOOTH,
}

/**
 * Pure, deterministic auto-follow policy shared by [ChatAutoFollowController], [ChatArea],
 * [ChatScrollNavigator], and `AIChatScreen`.
 *
 * Core invariant: auto-follow must NEVER hijack or interrupt a user who is dragging, flinging,
 * or reading older history.
 */
internal object ChatAutoFollowPolicy {
    fun isWithinBottomTolerance(
        scrollValue: Int,
        maxValue: Int,
        tolerancePx: Int,
    ): Boolean {
        val safeTolerance = tolerancePx.coerceAtLeast(0)
        return (maxValue - scrollValue) <= safeTolerance
    }

    fun resolveUserScrollFollowDecision(
        previousScrollValue: Int,
        currentScrollValue: Int,
        isAtBottom: Boolean,
        hasNewerDisplayHistory: Boolean,
        isAutoFollowEnabled: Boolean,
        isUserScrollInProgress: Boolean,
    ): UserScrollFollowDecision {
        if (!isUserScrollInProgress) {
            return UserScrollFollowDecision.NO_CHANGE
        }
        if (currentScrollValue < previousScrollValue) {
            return if (isAutoFollowEnabled) {
                UserScrollFollowDecision.PAUSE_AUTO_FOLLOW
            } else {
                UserScrollFollowDecision.NO_CHANGE
            }
        }
        if (currentScrollValue > previousScrollValue && isAtBottom && !hasNewerDisplayHistory) {
            return if (!isAutoFollowEnabled) {
                UserScrollFollowDecision.RESUME_AUTO_FOLLOW
            } else {
                UserScrollFollowDecision.NO_CHANGE
            }
        }
        return UserScrollFollowDecision.NO_CHANGE
    }

    fun shouldExecuteAutoFollow(
        isAutoFollowEnabled: Boolean,
        hasNewerDisplayHistory: Boolean,
        isLoadingDisplayWindow: Boolean,
        isUserDragging: Boolean,
        isUserFlingActive: Boolean,
        scrollValue: Int,
        maxValue: Int,
    ): Boolean {
        return isAutoFollowEnabled &&
            !hasNewerDisplayHistory &&
            !isLoadingDisplayWindow &&
            !isUserDragging &&
            !isUserFlingActive &&
            scrollValue < maxValue
    }

    fun resolveFollowScrollMode(
        distancePx: Int,
        isStreamingActive: Boolean,
        snapThresholdPx: Int = CHAT_AUTO_FOLLOW_SNAP_THRESHOLD_PX,
    ): ChatFollowScrollMode {
        if (distancePx <= 0) {
            return ChatFollowScrollMode.NONE
        }
        return if (isStreamingActive && distancePx <= snapThresholdPx.coerceAtLeast(0)) {
            ChatFollowScrollMode.SNAP
        } else {
            ChatFollowScrollMode.SMOOTH
        }
    }
}

/**
 * Coordinates programmatic auto-follow against user drag/fling gestures on a [ScrollState].
 *
 * Isolates [isProgrammaticFollowActive] outside Compose state so scroll animations never trigger
 * recompositions of the chat list.
 */
@Stable
internal class ChatAutoFollowController {
    @Volatile
    var isProgrammaticFollowActive: Boolean = false
        private set

    @Volatile
    var isUserDragging: Boolean = false
        private set

    fun updateUserDragging(dragging: Boolean) {
        isUserDragging = dragging
    }

    fun isUserFlingActive(scrollState: ScrollState, isUserDragging: Boolean = this.isUserDragging): Boolean {
        return !isUserDragging && scrollState.isScrollInProgress && !isProgrammaticFollowActive
    }

    suspend fun followToBottomIfAllowed(
        scrollState: ScrollState,
        targetMaxValue: Int,
        isAutoFollowEnabled: Boolean,
        hasNewerDisplayHistory: Boolean,
        isLoadingDisplayWindow: Boolean,
        isUserDragging: Boolean,
        isStreamingActive: Boolean,
        snapThresholdPx: Int = CHAT_AUTO_FOLLOW_SNAP_THRESHOLD_PX,
    ): Boolean {
        val clampedTarget = targetMaxValue.coerceIn(0, scrollState.maxValue)
        val userFlingActive = isUserFlingActive(scrollState, isUserDragging)
        if (
            !ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                isAutoFollowEnabled = isAutoFollowEnabled,
                hasNewerDisplayHistory = hasNewerDisplayHistory,
                isLoadingDisplayWindow = isLoadingDisplayWindow,
                isUserDragging = isUserDragging,
                isUserFlingActive = userFlingActive,
                scrollValue = scrollState.value,
                maxValue = clampedTarget,
            )
        ) {
            return false
        }

        val mode =
            ChatAutoFollowPolicy.resolveFollowScrollMode(
                distancePx = clampedTarget - scrollState.value,
                isStreamingActive = isStreamingActive,
                snapThresholdPx = snapThresholdPx,
            )
        if (mode == ChatFollowScrollMode.NONE) {
            return false
        }

        isProgrammaticFollowActive = true
        try {
            when (mode) {
                ChatFollowScrollMode.SNAP -> scrollState.scrollTo(clampedTarget)
                ChatFollowScrollMode.SMOOTH -> scrollState.animateScrollTo(clampedTarget)
                ChatFollowScrollMode.NONE -> Unit
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } finally {
            isProgrammaticFollowActive = false
        }
    }

    suspend fun stopProgrammaticFollow(scrollState: ScrollState) {
        if (isProgrammaticFollowActive && scrollState.isScrollInProgress) {
            scrollState.stopScroll()
        }
    }
}

@Composable
internal fun rememberChatAutoFollowController(chatId: String): ChatAutoFollowController {
    return remember(chatId) { ChatAutoFollowController() }
}
