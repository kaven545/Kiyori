package com.kiyori.feature.chat.components.part

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.kiyori.design.theme.rememberKiyoriReducedMotion

internal data class TraceDrawerOpenRequest(
    val chatId: String?,
    val groupKey: String,
    val timeline: ExecutionTimeline?,
    val renderStep: @Composable (ExecutionTraceEntry, Int?) -> Unit,
)

/**
 * Stable chat-level host for the single active [TraceTimelineDrawer].
 *
 * Hoisting the Dialog out of individual Markdown `RenderGroup` items ensures that
 * streaming-to-static renderer handover, list item recycling, or upstream message inserts
 * NEVER unmount/remount the Dialog window or flash the modal scrim.
 */
@Stable
internal class ChatTraceDrawerHostState {
    var activeReader by mutableStateOf<TraceReader?>(null)
        private set
    var activeChatId by mutableStateOf<String?>(null)
        private set
    var activeTimeline by mutableStateOf<ExecutionTimeline?>(null)
        private set
    var activeRenderStep by mutableStateOf<(@Composable (ExecutionTraceEntry, Int?) -> Unit)?>(null)
        private set

    fun openTrace(request: TraceDrawerOpenRequest) {
        val existing = activeReader
        if (existing != null && existing.groupKey == request.groupKey) {
            activeTimeline = request.timeline ?: activeTimeline
            activeRenderStep = request.renderStep
            return
        }
        activeChatId = request.chatId
        activeTimeline = request.timeline
        activeRenderStep = request.renderStep
        activeReader = TraceReader(
            groupKey = request.groupKey,
            initialIndex = request.timeline?.entries?.lastIndex ?: 0,
            pendingInitialJump = request.timeline == null,
        )
    }

    fun updateActiveGroup(
        groupKey: String,
        timeline: ExecutionTimeline?,
        renderStep: @Composable (ExecutionTraceEntry, Int?) -> Unit,
    ) {
        if (activeReader?.groupKey != groupKey) return
        if (timeline != null) {
            activeTimeline = timeline
        }
        activeRenderStep = renderStep
    }

    fun closeIfChatChanged(currentChatId: String?) {
        if (activeReader != null && activeChatId != currentChatId) {
            dismiss()
        }
    }

    fun dismiss() {
        activeReader = null
        activeChatId = null
        activeTimeline = null
        activeRenderStep = null
    }
}

internal val LocalChatTraceDrawerHost = staticCompositionLocalOf<ChatTraceDrawerHostState?> { null }

@Composable
internal fun rememberChatTraceDrawerHostState(): ChatTraceDrawerHostState =
    remember { ChatTraceDrawerHostState() }

@Composable
internal fun ChatTraceDrawerHostProvider(
    state: ChatTraceDrawerHostState,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalChatTraceDrawerHost provides state) {
        content()
        val reader = state.activeReader
        val renderStep = state.activeRenderStep
        if (reader != null && renderStep != null) {
            TraceTimelineDrawer(
                reader = reader,
                timeline = state.activeTimeline,
                reducedMotion = rememberKiyoriReducedMotion(),
                onDismiss = state::dismiss,
                renderStep = renderStep,
            )
        }
    }
}
