package com.kiyori.runtime.tools

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.terminal.provider.type.TerminalType
import com.ai.assistance.operit.terminal.utils.SSHConfigManager
import com.kiyori.platform.storage.ArtifactPathRules
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import com.ai.assistance.operit.terminal.provider.filesystem.PRootMountMapping
import org.json.JSONArray
import org.json.JSONObject

/** 只投影已存在的工作区绑定，不建立第二份对话或路径状态。 */
internal object ArtifactStorageAccess {
    /** 投影终端既有绑定合同，不启动 Linux、不探测写入，也不把 SSH 当成本地共享。 */
    fun discovery(context: Context): JSONObject {
        val local = linuxIsLocal(context)
        val mounts = JSONArray()
        if (local) {
            val androidPath = PRootMountMapping.currentEmulatedStoragePath()
            listOf(PRootMountMapping.guestSdcardPath(), androidPath).distinct().forEach { linuxPath ->
                mounts.put(JSONObject().put("androidPath", androidPath).put("linuxPath", linuxPath).put("rw", true))
            }
        }
        return JSONObject().put("linuxIsLocal", local).put("mounts", mounts)
            .put("mountsSource", "configured_local_terminal_bindings")
            .put("mountsAccess", "Subject to Android storage permissions; not a live read/write probe")
            .put("inlineTextChars", ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS)
    }
    fun currentChatId(): String? = ToolExecutionManager.currentToolRuntimeContext()?.callerChatId

    private fun workspace(context: Context, chatId: String?) =
        if (chatId.isNullOrBlank()) null else runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(context).chatDao().getChatById(chatId)
        }

    fun root(context: Context, environment: String, chatId: String? = currentChatId()): String {
        val chat = workspace(context, chatId)
        return ArtifactPathRules.projectRoot(
            { KiyoriArtifactStoragePolicy.root(context, environment) }, environment, chat?.workspace, chat?.workspaceEnv,
        )
    }

    fun paths(context: Context, chatId: String? = currentChatId()): KiyoriArtifactStoragePolicy.Roots {
        val chat = workspace(context, chatId)
        fun resolve(environment: String) = ArtifactPathRules.projectRoot(
            { KiyoriArtifactStoragePolicy.root(context, environment) }, environment, chat?.workspace, chat?.workspaceEnv,
        )
        return KiyoriArtifactStoragePolicy.Roots(resolve("android"), resolve("linux"))
    }

    fun linuxIsLocal(context: Context): Boolean {
        // provider 才是实际执行环境；仅在它尚未初始化时读取当前会话/已保存连接偏好。
        val manager = TerminalManager.getInstance(context)
        val type = manager.activeEnvironmentType.value
            ?: manager.terminalState.value.currentSession?.terminalType
            ?: if (SSHConfigManager(context).isEnabled()) TerminalType.SSH else TerminalType.LOCAL
        return type != TerminalType.SSH
    }
}
