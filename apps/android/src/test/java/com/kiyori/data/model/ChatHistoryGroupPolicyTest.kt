package com.kiyori.data.model

import org.junit.Assert.*
import org.junit.Test

class ChatHistoryGroupPolicyTest {
    @Test fun ordinaryChatsDoNotInheritPhotoWorkflows() {
        listOf(null, FLOATING_QUESTION_HISTORY_GROUP, PHOTO_QUESTION_HISTORY_GROUP, PHOTO_AI_HISTORY_GROUP).forEach {
            assertEquals(DEFAULT_AI_HISTORY_GROUP, resolveNewChatHistoryGroup(null, it))
        }
    }

    @Test fun explicitTargetsAndUserGroupsRemainIntact() {
        listOf(FLOATING_QUESTION_HISTORY_GROUP, PHOTO_QUESTION_HISTORY_GROUP, PHOTO_AI_HISTORY_GROUP, "项目讨论").forEach {
            assertEquals(it, resolveNewChatHistoryGroup(it, "其他分组"))
        }
        assertEquals("项目讨论", resolveNewChatHistoryGroup(null, "项目讨论"))
        assertEquals(DEFAULT_AI_HISTORY_GROUP, chatHistoryDisplayGroup(null))
    }
}
