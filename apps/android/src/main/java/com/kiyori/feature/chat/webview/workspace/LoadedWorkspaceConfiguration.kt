package com.kiyori.feature.chat.webview.workspace

import com.ai.assistance.operit.core.workspace.WorkspaceConfig
import com.ai.assistance.operit.terminal.provider.filesystem.FileSystemProvider

/** 页面借用读取配置时的实际 provider 身份，不创建或持有另一连接生命周期。 */
internal data class LoadedWorkspaceConfiguration(
    val config: WorkspaceConfig,
    val fileSystem: FileSystemProvider? = null,
    val environment: String? = null,
    val hasExplicitConfig: Boolean = false,
    val hasStaticWebEntry: Boolean = false,
    val configPath: String? = null,
    val usedLegacyOperitConfig: Boolean = false,
) {
    /** 仅当目录存在显式启用服务的配置，或根目录下包含静态 Web 入口（index.html/htm）时才自动拉起本地预览服务。 */
    val shouldAutoStartPreviewServer: Boolean
        get() = config.server.enabled && (hasExplicitConfig || hasStaticWebEntry)
}
