package com.kiyori.feature.camera

import com.kiyori.data.model.PHOTO_AI_HISTORY_GROUP

import com.kiyori.data.model.PHOTO_QUESTION_HISTORY_GROUP

import com.kiyori.data.model.FLOATING_QUESTION_HISTORY_GROUP

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatTurnOptions
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.platform.services.core.ChatSelectionMode
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collect

/** 只持有本工作台的草稿和选中会话；请求、审计、消息与历史仍由原聊天 owner 执行。 */
internal class PhotoWorkbenchViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    val core = ChatServiceCore(application, viewModelScope, ChatSelectionMode.LOCAL_ONLY, initializeFromGlobalSelection = false)
    val history = ChatHistoryManager.getInstance(application)
    val audit = ConversationAuditRepository.from(application)
    var tool by mutableStateOf(PhotoTool.valueOf(saved.get<String>("tool") ?: PhotoTool.QUESTION.name)); private set
    var source by mutableStateOf(saved.get<String>("source")); private set
    var cropped by mutableStateOf(saved.get<String>("cropped")); private set
    var floating by mutableStateOf(saved.get<Boolean>("floating") ?: false); private set
    var chatId by mutableStateOf(saved.get<String>("chatId")); private set
    /** 拍照问 AI 默认发送整图；用户点裁剪图标时才进入框选，框选页返回后保留原图。 */
    var cropRequested by mutableStateOf(saved.get<Boolean>("cropRequested") ?: false); private set
    var boundChatId by mutableStateOf(saved.get<String>("boundChatId")); private set
    private var promptState by mutableStateOf(saved.get<String>("prompt") ?: "")
    var prompt: String
        get() = promptState
        set(value) { promptState = value; saved["prompt"] = value }
    private var followUpState by mutableStateOf(saved.get<String>("followUp") ?: "")
    var followUpDraft: String
        get() = followUpState
        set(value) { followUpState = value; saved["followUp"] = value }
    private var pendingFollowUp: Pair<Long, String>? = null
    var kind by mutableStateOf(QuestionKind.valueOf(saved.get<String>("kind") ?: QuestionKind.AUTO.name)); private set
    var preparing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var preparation: Job? = null
    private var launchedFromChat: Boolean = saved["launchedFromChat"] ?: false

    init {
        viewModelScope.launch {
            core.chatHistory.collect { messages ->
                val pending = pendingFollowUp
                val user = messages.lastOrNull { it.sender == "user" }
                if (pending != null && user != null && user.timestamp > pending.first && user.content.contains(pending.second)) {
                    // 只有原聊天 owner 已保存用户消息后才清空草稿；预检/网络失败不能吞掉追问。
                    followUpDraft = ""; pendingFollowUp = null
                }
            }
        }
        chatId?.let { id -> viewModelScope.launch {
            try { check(core.switchChatLocalAwait(id) { chatId == id }) { "无法恢复图片对话，请从历史重新打开" } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        } }
    }

    val scannerSession = com.kiyori.feature.scanner.ScannerSession()

    fun selectTool(value: PhotoTool) {
        if (tool == PhotoTool.COUNT && value != tool) scannerSession.clear()
        tool = value
        saved["tool"] = value.name
    }
    fun selectKind(value: QuestionKind) { kind = value; saved["kind"] = value.name }
    fun bindCurrentConversation(id: String?) {
        launchedFromChat = true; saved["launchedFromChat"] = true
        boundChatId = id; saved["boundChatId"] = id
    }
    fun acceptImage(uri: Uri, fromScreen: Boolean = false) {
        if (preparing || core.isLoading.value) return
        preparation = viewModelScope.launch {
            preparing = true; clearError()
            try {
                // GetContent 的临时 URI 不能保证进程重建后可读；接收时立即复制至本应用缓存。
                val input = withContext(Dispatchers.IO) {
                    val target = File.createTempFile("photo_input_", ".img", getApplication<Application>().cacheDir)
                    try {
                        getApplication<Application>().contentResolver.openInputStream(uri).use { stream ->
                            checkNotNull(stream) { "图片不可读取，请重新选择" }
                            target.outputStream().use { stream.copyTo(it) }
                        }
                        check(target.length() > 0) { "图片为空，请重新选择" }; Uri.fromFile(target).toString()
                    } catch (failure: Exception) { target.delete(); throw failure }
                }
                // 相机原片与浮球截图已复制为本次源图，立即释放；相册等外部 URI 不属于本应用，不做删除。
                withContext(Dispatchers.IO) { ownedPhotoCacheFile(uri)?.delete(); discardOwned(source, cropped) }
                source = input; saved["source"] = source
                // 拍题与浮球截图先框选；拍照问 AI 与参考相机一致，拍完直接进入提问页并发送整图。
                cropped = if (tool == PhotoTool.ASK_AI && !fromScreen) input else null; saved["cropped"] = cropped
                cropRequested = false; saved["cropRequested"] = false
                floating = fromScreen; saved["floating"] = floating
                chatId = null; saved["chatId"] = null
                if (fromScreen) { boundChatId = null; saved["boundChatId"] = null; launchedFromChat = false; saved["launchedFromChat"] = false; selectTool(PhotoTool.QUESTION) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
            finally { preparing = false }
        }
    }
    fun acceptCrop(uri: Uri) {
        val previous = cropped
        cropped = uri.toString(); saved["cropped"] = cropped; error = null
        cropRequested = false; saved["cropRequested"] = false
        // 拍照问 AI 的待发送图可能就是源图本身，源图要留给再次框选。
        if (previous != cropped && previous != source) discardOwned(previous)
    }
    fun requestCrop() {
        if (preparing || core.isLoading.value || source == null) return
        cropRequested = true; saved["cropRequested"] = true
    }
    fun cancelCrop() { cropRequested = false; saved["cropRequested"] = false }
    fun reportError(message: String) { error = message }
    fun clearError() { error = null; core.getUiStateDelegate().clearError() }
    fun newImage() {
        if (preparing || core.isLoading.value) return
        discardOwned(source, cropped)
        source = null; cropped = null; chatId = null; prompt = ""; followUpDraft = ""; pendingFollowUp = null; floating = false; cropRequested = false
        listOf("source", "cropped", "chatId", "prompt", "floating", "cropRequested").forEach { saved.remove<Any>(it) }
        core.clearAttachments(); clearError()
    }
    fun recrop() {
        if (preparing || core.isLoading.value) return
        // 已发送的图片已复制到会话目录；旧裁剪输出只是缓存中间图，重新框选时立即释放。
        val previous = cropped
        cropped = null; saved["cropped"] = null
        if (previous != source) discardOwned(previous)
    }

    fun openHistory(id: String) {
        if (preparing || core.isLoading.value) return
        preparation = viewModelScope.launch {
            preparing = true; clearError()
            try {
                check(core.switchChatLocalAwait(id) { true }) { "无法打开这条历史记录" }
                chatId = id; saved["chatId"] = id
                val meta = history.getChatHistorySnapshot(id)
                floating = meta?.group == FLOATING_QUESTION_HISTORY_GROUP; saved["floating"] = floating
                selectTool(if (meta?.group == PHOTO_AI_HISTORY_GROUP || id == boundChatId) PhotoTool.ASK_AI else PhotoTool.QUESTION)
                discardOwned(source, cropped)
                source = null; cropped = null; saved["source"] = null; saved["cropped"] = null
                cropRequested = false; saved["cropRequested"] = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
            finally { preparing = false }
        }
    }

    fun send(followUp: String? = null) {
        if (preparing || core.isLoading.value) return
        val image = cropped
        if (chatId == null && image == null) { error = "请先拍照或从相册选图并完成裁剪"; return }
        // 拍照问 AI 未输入问题时直接确认，按参考相机发送默认的「看图说明」问题。
        val askText = prompt.trim().ifBlank { PHOTO_ASK_DEFAULT_QUESTION }
        val question = followUp?.trim() ?: if (tool == PhotoTool.QUESTION) photoQuestionPrompt(kind, prompt) else photoAskPrompt(askText)
        if (question.isBlank()) return
        saved["prompt"] = prompt
        preparation = viewModelScope.launch {
            preparing = true; clearError()
            try {
                // 复用用户的 CHAT 模型映射；不暗中切换 OCR、其他模型或供应商。
                val roleOverride = if (tool == PhotoTool.QUESTION) CharacterCardManager.DEFAULT_CHARACTER_CARD_ID else null
                val targetId = chatId ?: boundChatId?.takeIf { tool == PhotoTool.ASK_AI }
                val config = core.getMessageCoordinationDelegate().resolveInputModelConfig(targetId, roleOverride)
                check(config.enableDirectImageProcessing) { "请在 AI 设置的对话模型配置中启用「直接图片处理」，并选择支持图片的模型后重试。" }
                withTimeout(15_000) { while (core.getEnhancedAiService() == null) delay(25) }
                var id = targetId
                if (id == null) {
                    val group = when { floating -> FLOATING_QUESTION_HISTORY_GROUP; tool == PhotoTool.QUESTION -> PHOTO_QUESTION_HISTORY_GROUP; else -> PHOTO_AI_HISTORY_GROUP }
                    val chat = history.createNewChat(group = group, setAsCurrentChat = false)
                    id = chat.id; chatId = id; saved["chatId"] = id
                    history.updateChatTitle(id, "${group} · ${if (tool == PhotoTool.QUESTION) kind.label else askText.take(28)}")
                    check(core.switchChatLocalAwait(id) { chatId == id }) { "无法准备图片对话" }
                    if (launchedFromChat && tool == PhotoTool.ASK_AI && boundChatId == null) {
                        // 从空的 AI 输入页进入时，首个图片会话成为该页选中对话；首页和浮球不写全局选择。
                        boundChatId = id; saved["boundChatId"] = id; history.setCurrentChatId(id)
                    }
                } else {
                    chatId = id; saved["chatId"] = id
                    check(core.switchChatLocalAwait(id) { chatId == id }) { "无法打开图片对话" }
                }
                core.clearAttachments()
                if (followUp == null && image != null) {
                    // 原附件目录在退出清理后不保证重放。图片留在该聊天专属私有目录，正文仍由原仓储保存。
                    val file = withContext(Dispatchers.IO) {
                        val directory = KiyoriPaths.photoConversationImagesDir(getApplication(), id)
                        val target = File.createTempFile("photo_", ".jpg", directory)
                        try {
                            getApplication<Application>().contentResolver.openInputStream(Uri.parse(image)).use { input ->
                                checkNotNull(input) { "无法读取图片，请重新选图" }
                                target.outputStream().use { output -> input.copyTo(output) }
                            }
                            check(target.length() > 0) { "图片为空，请重新选图" }; target
                        } catch (failure: Exception) { target.delete(); throw failure }
                    }
                    core.getAttachmentDelegate().addAttachments(listOf(AttachmentInfo(filePath = file.absolutePath, fileName = file.name, mimeType = "image/jpeg", fileSize = file.length())))
                }
                if (followUp != null) pendingFollowUp = (core.chatHistory.value.lastOrNull { it.sender == "user" }?.timestamp ?: 0L) to question
                core.sendUserMessage(messageTextOverride = question, roleCardIdOverride = roleOverride,
                    turnOptions = ChatTurnOptions(notifyReply = false))
            } catch (timeout: TimeoutCancellationException) { error = "AI 服务初始化超时，请稍后重试" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
            finally { preparing = false }
        }
    }
    fun cancel() {
        // 等待准备任务的 finally 释放占用，不能在旧 IO 尚未结束时接收下一次发送。
        preparation?.cancel(); chatId?.let(core::cancelMessage)
        error = "已停止本次回答，已保存的内容可在历史中查看"
    }
    private fun fail(failure: Exception) {
        KiyoriLogger.e("PhotoWorkbench", "图片会话操作失败：${failure.javaClass.simpleName}", failure)
        error = failure.message ?: "处理失败，请重试"
    }
    /** 只删除本工作台写入应用缓存的中间图；进程重建需要的文件在页面真正结束前保留。 */
    private fun discardOwned(vararg uris: String?) {
        uris.forEach { value -> value?.let { ownedPhotoCacheFile(Uri.parse(it)) }?.let { file ->
            if (!file.delete() && file.exists()) KiyoriLogger.w("PhotoWorkbench", "无法删除拍照临时文件：${file.name}")
        } }
    }
    private fun ownedPhotoCacheFile(uri: Uri): File? = ownedPhotoCacheFile(getApplication(), uri)
    override fun onCleared() {
        scannerSession.clear()
        chatId?.let(core::cancelMessage)
        discardOwned(source, cropped)
        super.onCleared()
    }
}
