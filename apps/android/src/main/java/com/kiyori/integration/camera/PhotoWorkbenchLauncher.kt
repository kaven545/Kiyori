package com.kiyori.integration.camera

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.kiyori.feature.camera.PhotoTool
import com.kiyori.feature.camera.PhotoWorkbenchActivity

/** 首页只请求拍题入口，不依赖 feature 的内部模式或会话状态。 */
internal fun launchPhotoWorkbench(context: Context) {
    launch(context, PhotoWorkbenchActivity.intent(context))
}

internal fun launchPhotoScanner(context: Context) {
    launch(context, PhotoWorkbenchActivity.intent(context, PhotoTool.COUNT))
}

/** AI 附件入口传递既有聊天身份，真正的选中与持久化仍由原聊天 owner 决定。 */
internal fun launchPhotoAttachmentWorkbench(context: Context, chatId: String?) {
    launch(context, PhotoWorkbenchActivity.intent(context, PhotoTool.ASK_AI, useCurrentChat = true, chatId = chatId))
}

private fun launch(context: Context, intent: Intent) {
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}
