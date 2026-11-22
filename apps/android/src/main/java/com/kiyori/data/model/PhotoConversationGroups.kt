package com.kiyori.data.model

/** 已保存聊天的分类标识；保持原值，历史 UI 与相机消费同一份合同，不迁移数据。 */
internal const val FLOATING_QUESTION_HISTORY_GROUP = "悬浮搜题"
internal const val PHOTO_QUESTION_HISTORY_GROUP = "拍题"
internal const val PHOTO_AI_HISTORY_GROUP = "拍照问AI"

/** 默认对话分类也作为旧版未分组记录的显示名称；不改写已有记录。 */
internal const val DEFAULT_AI_HISTORY_GROUP = "AI对话"

internal fun chatHistoryDisplayGroup(group: String?): String = group ?: DEFAULT_AI_HISTORY_GROUP

/** 普通新建不能因最近打开过拍题记录而继承专用分类；显式目标和自建分组仍保留。 */
internal fun resolveNewChatHistoryGroup(explicitGroup: String?, inheritedGroup: String?): String =
    explicitGroup ?: when (inheritedGroup) {
        null, FLOATING_QUESTION_HISTORY_GROUP, PHOTO_QUESTION_HISTORY_GROUP, PHOTO_AI_HISTORY_GROUP ->
            DEFAULT_AI_HISTORY_GROUP
        else -> inheritedGroup
    }
