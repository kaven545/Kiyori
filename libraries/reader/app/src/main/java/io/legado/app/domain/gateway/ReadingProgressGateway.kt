package io.legado.app.domain.gateway

import io.legado.app.domain.model.ReadingProgress
import kotlinx.coroutines.flow.Flow

/** 菜单拉取只授予读取权。弹窗等待期间仍需核对发起读取的账号。 */
interface ReadingProgressPull {
    fun isCurrent(): Boolean
    suspend fun read(): ProgressReadResult
}

sealed interface ProgressReadResult {
    data class Found(val progress: ReadingProgress) : ProgressReadResult
    data object Absent : ProgressReadResult
    data object Failed : ProgressReadResult
}

interface ReadingProgressGateway {
    val isConfigured: Boolean

    /**
     * 云端进度同步可用性的变更流。
     *
     * 只读一次 [isConfigured] 会拿到快照：后端的网络初始化晚到或失败时，
     * UI 侧的状态会永久停留在「未配置」。故显式建模成流。
     */
    val isConfiguredFlow: Flow<Boolean>

    /** 补齐缺失的云端配置（幂等；已初始化成功时为 no-op）。 */
    suspend fun ensureConfigured()

    /** 仅实现自动同步的网关不授予菜单读取权。调用方须提示失败，不可改走自动同步。 */
    fun beginPull(name: String, author: String): ReadingProgressPull? = null
    suspend fun getProgress(name: String, author: String): ReadingProgress?
    suspend fun uploadProgress(progress: ReadingProgress): Long?
}
