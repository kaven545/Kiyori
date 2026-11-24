package com.kiyori.runtime.tools.builtin

import android.content.Context
import com.ai.assistance.operit.core.tools.defaultTool.standard.*
import com.kiyori.data.preferences.androidPermissionPreferences
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.runtime.tools.builtin.accessbility.*
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilityDeviceInfoToolExecutor
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilityFileSystemTools
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilitySystemOperationTools
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilityUITools
import com.kiyori.runtime.tools.builtin.admin.*
import com.kiyori.runtime.tools.builtin.admin.AdminDeviceInfoToolExecutor
import com.kiyori.runtime.tools.builtin.admin.AdminFileSystemTools
import com.kiyori.runtime.tools.builtin.admin.AdminSystemOperationTools
import com.kiyori.runtime.tools.builtin.admin.AdminUITools
import com.kiyori.runtime.tools.builtin.debugger.*
import com.kiyori.runtime.tools.builtin.debugger.DebuggerDeviceInfoToolExecutor
import com.kiyori.runtime.tools.builtin.debugger.DebuggerFileSystemTools
import com.kiyori.runtime.tools.builtin.debugger.DebuggerSystemOperationTools
import com.kiyori.runtime.tools.builtin.debugger.DebuggerUITools
import com.kiyori.runtime.tools.builtin.root.*
import com.kiyori.runtime.tools.builtin.root.RootDeviceInfoToolExecutor
import com.kiyori.runtime.tools.builtin.root.RootFileSystemTools
import com.kiyori.runtime.tools.builtin.root.RootSystemOperationTools
import com.kiyori.runtime.tools.builtin.root.RootUITools
import com.kiyori.runtime.tools.builtin.standard.*
import com.kiyori.runtime.tools.builtin.standard.MemoryQueryToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import com.kiyori.runtime.tools.builtin.standard.StandardCalculator
import com.kiyori.runtime.tools.builtin.standard.StandardCharacterCardSettingsTools
import com.kiyori.runtime.tools.builtin.standard.StandardChatManagerTool
import com.kiyori.runtime.tools.builtin.standard.StandardDeviceInfoToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardFFmpegConvertToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardFFmpegInfoToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardFFmpegProbeToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardFFmpegToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools
import com.kiyori.runtime.tools.builtin.standard.StandardHttpTools
import com.kiyori.runtime.tools.builtin.standard.StandardIntentToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardMusicPlaybackTools
import com.kiyori.runtime.tools.builtin.standard.StandardSendBroadcastToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardShellToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardSoftwareSettingsModifyTools
import com.kiyori.runtime.tools.builtin.standard.StandardSystemOperationTools
import com.kiyori.runtime.tools.builtin.standard.StandardTerminalCommandExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardUITools
import com.kiyori.runtime.tools.builtin.standard.StandardWebVisitTool
import com.kiyori.runtime.tools.builtin.standard.StandardWorkflowTools
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer

/** 工具获取器 - 按系统实际授权能力路由（无障碍、Shizuku、Root 并存生效，无需互斥切换）。 */
object ToolGetter {

    private fun isLiveShizukuAuthorized(): Boolean {
        val status = ShizukuAuthorizer.getStatusSnapshot()
        return status.serviceRunning && status.binderAlive && status.permissionGranted
    }

    private fun currentLiveShizukuUid(): Int? {
        val status = ShizukuAuthorizer.getStatusSnapshot()
        return if (status.serviceRunning && status.binderAlive && status.permissionGranted) status.uid else null
    }

    private fun isLiveRootAuthorized(): Boolean = RootAuthorizer.hasRootAccess.value

    private fun isLiveAccessibilityReady(context: Context): Boolean =
        UIHierarchyManager.isServiceEnabled(context) && !UIHierarchyManager.hasLegacyServiceEnabled(context)

    internal fun resolvePrivilegedCapabilityLevel(
        configured: AndroidPermissionLevel?,
        authorizedShizuku: Boolean,
        authorizedRoot: Boolean = false,
        shizukuUid: Int? = null,
    ): AndroidPermissionLevel? = when {
        configured == AndroidPermissionLevel.ROOT -> AndroidPermissionLevel.ROOT
        configured == AndroidPermissionLevel.ADMIN -> AndroidPermissionLevel.ADMIN
        authorizedRoot && configured != AndroidPermissionLevel.DEBUGGER && shizukuUid != 0 -> AndroidPermissionLevel.ROOT
        authorizedShizuku -> AndroidPermissionLevel.DEBUGGER
        configured == AndroidPermissionLevel.DEBUGGER -> AndroidPermissionLevel.DEBUGGER
        authorizedRoot -> AndroidPermissionLevel.ROOT
        else -> null
    }

    /**
     * 获取文件系统工具
     * @param context 应用上下文
     * @return 根据实际授权能力的文件系统工具实现（Shizuku / Root 授权后自动生效）
     */
    fun getFileSystemTools(context: Context): StandardFileSystemTools {
        val configured = androidPermissionPreferences.getPreferredPermissionLevel()
        return when (
            fileSystemPermissionLevel(
                configured = configured,
                authorizedShizuku = isLiveShizukuAuthorized(),
                authorizedRoot = isLiveRootAuthorized(),
                shizukuUid = currentLiveShizukuUid(),
            )
        ) {
            AndroidPermissionLevel.ROOT -> RootFileSystemTools(context)
            AndroidPermissionLevel.ADMIN -> AdminFileSystemTools(context)
            AndroidPermissionLevel.DEBUGGER -> DebuggerFileSystemTools(context)
            AndroidPermissionLevel.ACCESSIBILITY -> AccessibilityFileSystemTools(context)
            AndroidPermissionLevel.STANDARD -> StandardFileSystemTools(context)
        }
    }

    internal fun fileSystemPermissionLevel(
        configured: AndroidPermissionLevel?,
        authorizedShizuku: Boolean,
        authorizedRoot: Boolean = false,
        shizukuUid: Int? = null,
    ): AndroidPermissionLevel =
        resolvePrivilegedCapabilityLevel(configured, authorizedShizuku, authorizedRoot, shizukuUid)
            ?: AndroidPermissionLevel.STANDARD

    /**
     * 获取Shell工具执行器
     * @param context 应用上下文
     * @return 根据首选权限级别的Shell工具执行器实现
     */
    fun getShellToolExecutor(context: Context): StandardShellToolExecutor {
        return StandardShellToolExecutor(context)
    }

    internal fun uiPermissionLevel(
        configured: AndroidPermissionLevel?,
        accessibilityEnabled: Boolean,
        authorizedShizuku: Boolean,
        authorizedRoot: Boolean = false,
    ): AndroidPermissionLevel =
        resolvePrivilegedCapabilityLevel(configured, authorizedShizuku, authorizedRoot)
            ?: if (accessibilityEnabled || configured == AndroidPermissionLevel.ACCESSIBILITY) {
                AndroidPermissionLevel.ACCESSIBILITY
            } else {
                AndroidPermissionLevel.STANDARD
            }

    /**
     * 获取UI工具
     * @param context 应用上下文
     * @return 根据实时能力的UI工具实现（DebuggerUITools / RootUITools 继承 AccessibilityUITools，
     *         主屏优先走无障碍节点/手势/截图，同时保留 Shizuku/Root 按键与虚拟屏能力）
     */
    fun getUITools(context: Context): StandardUITools {
        val configured = androidPermissionPreferences.getPreferredPermissionLevel()
        return when (
            uiPermissionLevel(
                configured = configured,
                accessibilityEnabled = isLiveAccessibilityReady(context),
                authorizedShizuku = isLiveShizukuAuthorized(),
                authorizedRoot = isLiveRootAuthorized(),
            )
        ) {
            AndroidPermissionLevel.ROOT -> RootUITools(context)
            AndroidPermissionLevel.ADMIN -> AdminUITools(context)
            AndroidPermissionLevel.DEBUGGER -> DebuggerUITools(context)
            AndroidPermissionLevel.ACCESSIBILITY -> AccessibilityUITools(context)
            AndroidPermissionLevel.STANDARD -> StandardUITools(context)
        }
    }

    internal fun systemOperationPermissionLevel(
        configured: AndroidPermissionLevel?,
        accessibilityEnabled: Boolean,
        authorizedShizuku: Boolean,
        authorizedRoot: Boolean = false,
    ): AndroidPermissionLevel =
        resolvePrivilegedCapabilityLevel(configured, authorizedShizuku, authorizedRoot)
            ?: if (accessibilityEnabled || configured == AndroidPermissionLevel.ACCESSIBILITY) {
                AndroidPermissionLevel.ACCESSIBILITY
            } else {
                AndroidPermissionLevel.STANDARD
            }

    /**
     * 获取系统操作工具
     * @param context 应用上下文
     * @return 根据实时能力的系统操作工具实现
     */
    fun getSystemOperationTools(context: Context): StandardSystemOperationTools {
        val configured = androidPermissionPreferences.getPreferredPermissionLevel()
        return when (
            systemOperationPermissionLevel(
                configured = configured,
                accessibilityEnabled = isLiveAccessibilityReady(context),
                authorizedShizuku = isLiveShizukuAuthorized(),
                authorizedRoot = isLiveRootAuthorized(),
            )
        ) {
            AndroidPermissionLevel.ROOT -> RootSystemOperationTools(context)
            AndroidPermissionLevel.ADMIN -> AdminSystemOperationTools(context)
            AndroidPermissionLevel.DEBUGGER -> DebuggerSystemOperationTools(context)
            AndroidPermissionLevel.ACCESSIBILITY -> AccessibilitySystemOperationTools(context)
            AndroidPermissionLevel.STANDARD -> StandardSystemOperationTools(context)
        }
    }

    /**
     * 获取设备信息工具执行器
     * @param context 应用上下文
     * @return 根据实时能力的设备信息工具执行器实现
     */
    fun getDeviceInfoToolExecutor(context: Context): StandardDeviceInfoToolExecutor {
        val configured = androidPermissionPreferences.getPreferredPermissionLevel()
        return when (
            systemOperationPermissionLevel(
                configured = configured,
                accessibilityEnabled = isLiveAccessibilityReady(context),
                authorizedShizuku = isLiveShizukuAuthorized(),
                authorizedRoot = isLiveRootAuthorized(),
            )
        ) {
            AndroidPermissionLevel.ROOT -> RootDeviceInfoToolExecutor(context)
            AndroidPermissionLevel.ADMIN -> AdminDeviceInfoToolExecutor(context)
            AndroidPermissionLevel.DEBUGGER -> DebuggerDeviceInfoToolExecutor(context)
            AndroidPermissionLevel.ACCESSIBILITY -> AccessibilityDeviceInfoToolExecutor(context)
            AndroidPermissionLevel.STANDARD -> StandardDeviceInfoToolExecutor(context)
        }
    }

    /**
     * 获取HTTP工具
     * @param context 应用上下文
     * @return HTTP工具实现（只有标准版本）
     */
    fun getHttpTools(context: Context): StandardHttpTools {
        return StandardHttpTools(context)
    }

    /**
     * 获取Web访问工具
     * @param context 应用上下文
     * @return Web访问工具实现（只有标准版本）
     */
    fun getWebVisitTool(context: Context): StandardWebVisitTool {
        return StandardWebVisitTool(context)
    }

    /**
     * 获取会话型 Web 工具
     * @param context 应用上下文
     * @return 会话型 Web 工具实现（标准权限级别）
     */
    fun getBrowserSessionTools(context: Context): StandardBrowserSessionTools {
        return StandardBrowserSessionTools.getSharedInstance(context)
    }

    /**
     * 获取Intent工具执行器
     * @param context 应用上下文
     * @return Intent工具执行器实现（只有标准版本）
     */
    fun getIntentToolExecutor(context: Context): StandardIntentToolExecutor {
        return StandardIntentToolExecutor(context)
    }

    /**
     * 获取发送广播工具执行器
     * @param context 应用上下文
     * @return 发送广播工具执行器实现（只有标准版本）
     */
    fun getSendBroadcastToolExecutor(context: Context): StandardSendBroadcastToolExecutor {
        return StandardSendBroadcastToolExecutor(context)
    }

    /**
     * 获取终端命令执行器
     * @param context 应用上下文
     * @return 终端命令执行器实现（只有标准版本）
     */
    fun getTerminalCommandExecutor(context: Context): StandardTerminalCommandExecutor {
        return StandardTerminalCommandExecutor(context)
    }

    /**
     * 获取音乐播放工具执行器
     * @param context 应用上下文
     * @return 音乐播放工具执行器实现（标准版本）
     */
    fun getMusicPlaybackTools(context: Context): StandardMusicPlaybackTools {
        return StandardMusicPlaybackTools(context)
    }

    /**
     * 获取内存查询工具执行器
     * @param context 应用上下文
     * @return 内存查询工具执行器实现（只有标准版本）
     */
    fun getMemoryQueryToolExecutor(context: Context): MemoryQueryToolExecutor {
        return MemoryQueryToolExecutor(context)
    }

    /**
     * 获取FFmpeg工具执行器
     * @param context 应用上下文
     * @return FFmpeg工具执行器实现（只有标准版本）
     */
    fun getFFmpegToolExecutor(context: Context): StandardFFmpegToolExecutor {
        return StandardFFmpegToolExecutor(context)
    }


    /**
     * 获取FFmpeg信息工具执行器
     * @return FFmpeg信息工具执行器实现（只有标准版本）
     */
    fun getFFmpegInfoToolExecutor(context: Context): StandardFFmpegInfoToolExecutor {
        return StandardFFmpegInfoToolExecutor(context)
    }

    /**
     * 获取 Android FFprobe 工具执行器
     * @return FFprobe 工具执行器实现（只有标准版本）
     */
    fun getFFmpegProbeToolExecutor(context: Context): StandardFFmpegProbeToolExecutor {
        return StandardFFmpegProbeToolExecutor(context)
    }

    /**
     * 获取FFmpeg转换工具执行器
     * @param context 应用上下文
     * @return FFmpeg转换工具执行器实现（只有标准版本）
     */
    fun getFFmpegConvertToolExecutor(context: Context): StandardFFmpegConvertToolExecutor {
        return StandardFFmpegConvertToolExecutor(context)
    }

    /**
     * 获取计算器
     * @return 计算器实现（只有标准版本）
     */
    fun getCalculator() = StandardCalculator

    /**
     * 获取工作流工具
     * @param context 应用上下文
     * @return 工作流工具实现（只有标准版本）
     */
    fun getWorkflowTools(context: Context): StandardWorkflowTools {
        return StandardWorkflowTools(context)
    }

    /**
     * 获取对话管理工具
     * @param context 应用上下文
     * @return 对话管理工具实现（只有标准版本）
     */
    fun getChatManagerTool(context: Context): StandardChatManagerTool {
        return StandardChatManagerTool(context)
    }

    /**
     * 获取软件设置修改工具
     * @param context 应用上下文
     * @return 软件设置修改工具实现（标准版本）
     */
    fun getSoftwareSettingsModifyTools(context: Context): StandardSoftwareSettingsModifyTools {
        return StandardSoftwareSettingsModifyTools(context)
    }

    /** 获取 ToolPkg 软件设置命名空间使用的角色卡管理工具。 */
    fun getCharacterCardSettingsTools(context: Context): StandardCharacterCardSettingsTools {
        return StandardCharacterCardSettingsTools(context)
    }
}
