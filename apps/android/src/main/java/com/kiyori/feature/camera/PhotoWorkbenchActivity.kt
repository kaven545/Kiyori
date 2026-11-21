package com.kiyori.feature.camera

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.kiyori.app.theme.KiyoriTheme

/** 首页搜索框相机与 AI 附件「拍照」的统一入口；不经过一次性组合状态，避免重组时重复启动。 */
internal fun launchPhotoWorkbench(context: Context, tool: PhotoTool = PhotoTool.QUESTION, useCurrentChat: Boolean = false, chatId: String? = null) {
    val intent = PhotoWorkbenchActivity.intent(context, tool, useCurrentChat, chatId)
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

class PhotoWorkbenchActivity : ComponentActivity() {
    private val model: PhotoWorkbenchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 相机工作台始终为黑底，系统栏使用浅色图标，与取景页一致。
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(Color.BLACK))
        if (savedInstanceState == null) acceptIntent(intent)
        setContent { KiyoriTheme { PhotoWorkbenchScreen(model, ::finish) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); acceptIntent(intent) }
    private fun acceptIntent(intent: Intent) {
        val image = intent.data
        if (image != null) {
            if (model.preparing || model.core.isLoading.value) model.reportError("上一张图片正在回答，请先停止或等待完成，再点击搜题球取图")
            else model.acceptImage(image, fromScreen = true)
        } else if (model.source == null && model.chatId == null) {
            val tool = intent.getStringExtra(EXTRA_TOOL)?.let { name -> PhotoTool.entries.firstOrNull { it.name == name } } ?: PhotoTool.QUESTION
            model.selectTool(tool)
            if (intent.getBooleanExtra(EXTRA_CURRENT_CHAT, false)) model.bindCurrentConversation(intent.getStringExtra(EXTRA_CHAT_ID))
        }
    }
    override fun onStart() { super.onStart(); PhotoQuestionFloatingService.setWorkbenchVisible(this, true) }
    override fun onStop() { PhotoQuestionFloatingService.setWorkbenchVisible(this, false); super.onStop() }
    companion object {
        private const val EXTRA_TOOL = "photo_tool"
        private const val EXTRA_CURRENT_CHAT = "photo_current_chat"
        private const val EXTRA_CHAT_ID = "photo_chat_id"
        internal fun intent(context: Context, tool: PhotoTool = PhotoTool.QUESTION, useCurrentChat: Boolean = false, chatId: String? = null) = Intent(context, PhotoWorkbenchActivity::class.java).putExtra(EXTRA_TOOL, tool.name).putExtra(EXTRA_CURRENT_CHAT, useCurrentChat).putExtra(EXTRA_CHAT_ID, chatId)
        internal fun screenshotIntent(context: Context, uri: android.net.Uri) = Intent(context, PhotoWorkbenchActivity::class.java).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
