package com.kiyori.ui.components

import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KiyoriSnackbarFeedbackTest {
    @Test fun rapidMessagesKeepOnlyTheNewestPendingRequest() = runTest {
        val host = SnackbarHostState()
        val feedback = KiyoriSnackbarFeedback(host, backgroundScope)
        feedback.show("第一条")
        feedback.show("第二条")
        feedback.show("最新一条")
        runCurrent()
        assertEquals("最新一条", host.currentSnackbarData?.visuals?.message)
        host.currentSnackbarData?.dismiss()
        runCurrent()
        assertNull(host.currentSnackbarData)
    }

    @Test fun newestMessageReplacesTheVisibleOneAndLeavesNoOldQueue() = runTest {
        val host = SnackbarHostState()
        val feedback = KiyoriSnackbarFeedback(host, backgroundScope)
        feedback.show("已显示")
        runCurrent()
        assertEquals("已显示", host.currentSnackbarData?.visuals?.message)
        feedback.show("替换旧消息")
        feedback.show("最后消息")
        runCurrent()
        assertEquals("最后消息", host.currentSnackbarData?.visuals?.message)
        host.currentSnackbarData?.dismiss()
        runCurrent()
        assertNull(host.currentSnackbarData)
    }
}
