package com.ai.assistance.operit.api.chat.llmprovider

/** 已知生成截断，不是可重试传输异常；不允许将未闭合的工具参数交付执行。 */
internal class ModelOutputLimitException(val diagnostic: String) : IllegalStateException(diagnostic)

internal fun Throwable.isModelOutputLimit(): Boolean =
    generateSequence(this) { it.cause }.take(8).any { it is ModelOutputLimitException }
