package com.kiyori.feature.toolbox.screens.shellexecutor

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.R
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shell命令管理器 - 负责命令执行、历史记录管理等
 */
class ShellCommandManager(private val context: Context) {
    
    /**
     * 获取预设命令列表
     */
    fun getPresetCommands(): List<PresetCommand> {
        return listOf(
            PresetCommand(
                name = context.getString(R.string.shell_cmd_test),
                command = context.getString(R.string.shell_cmd_test_command),
                description = context.getString(R.string.shell_cmd_test_desc),
                category = CommandCategory.SYSTEM,
                icon = Icons.Outlined.Check
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_sys_info),
                command = context.getString(R.string.shell_cmd_sys_info_cmd),
                description = context.getString(R.string.shell_cmd_sys_info_desc),
                category = CommandCategory.SYSTEM,
                icon = Icons.Outlined.Info
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_disk),
                command = context.getString(R.string.shell_cmd_disk_cmd),
                description = context.getString(R.string.shell_cmd_disk_desc),
                category = CommandCategory.SYSTEM,
                icon = Icons.Outlined.Storage
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_memory),
                command = context.getString(R.string.shell_cmd_memory_cmd),
                description = context.getString(R.string.shell_cmd_memory_desc),
                category = CommandCategory.HARDWARE,
                icon = Icons.Outlined.Memory
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_cpu),
                command = context.getString(R.string.shell_cmd_cpu_cmd),
                description = context.getString(R.string.shell_cmd_cpu_desc),
                category = CommandCategory.HARDWARE,
                icon = Icons.Outlined.SettingsApplications
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_network),
                command = context.getString(R.string.shell_cmd_network_cmd),
                description = context.getString(R.string.shell_cmd_network_desc),
                category = CommandCategory.NETWORK,
                icon = Icons.Outlined.Wifi
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_route),
                command = context.getString(R.string.shell_cmd_route_cmd),
                description = context.getString(R.string.shell_cmd_route_desc),
                category = CommandCategory.NETWORK,
                icon = Icons.Outlined.Router
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_connection),
                command = context.getString(R.string.shell_cmd_connection_cmd),
                description = context.getString(R.string.shell_cmd_connection_desc),
                category = CommandCategory.NETWORK,
                icon = Icons.Outlined.NetworkCheck
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_installed_apps),
                command = context.getString(R.string.shell_cmd_installed_apps_cmd),
                description = context.getString(R.string.shell_cmd_installed_apps_desc),
                category = CommandCategory.PACKAGE,
                icon = Icons.Outlined.Apps
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_system_apps),
                command = context.getString(R.string.shell_cmd_system_apps_cmd),
                description = context.getString(R.string.shell_cmd_system_apps_desc),
                category = CommandCategory.PACKAGE,
                icon = Icons.Outlined.Android
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_3rd_apps),
                command = context.getString(R.string.shell_cmd_3rd_apps_cmd),
                description = context.getString(R.string.shell_cmd_3rd_apps_desc),
                category = CommandCategory.PACKAGE,
                icon = Icons.Outlined.AppShortcut
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_current_dir),
                command = context.getString(R.string.shell_cmd_current_dir_cmd),
                description = context.getString(R.string.shell_cmd_current_dir_desc),
                category = CommandCategory.FILE,
                icon = Icons.Outlined.Folder
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_root_dir),
                command = context.getString(R.string.shell_cmd_root_dir_cmd),
                description = context.getString(R.string.shell_cmd_root_dir_desc),
                category = CommandCategory.FILE,
                icon = Icons.Outlined.FolderOpen
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_storage),
                command = context.getString(R.string.shell_cmd_storage_cmd),
                description = context.getString(R.string.shell_cmd_storage_desc),
                category = CommandCategory.FILE,
                icon = Icons.Outlined.SdCard
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_process),
                command = context.getString(R.string.shell_cmd_process_cmd),
                description = context.getString(R.string.shell_cmd_process_desc),
                category = CommandCategory.SYSTEM,
                icon = Icons.AutoMirrored.Outlined.ViewList
            ),
            PresetCommand(
                name = context.getString(R.string.shell_cmd_properties),
                command = context.getString(R.string.shell_cmd_properties_cmd),
                description = context.getString(R.string.shell_cmd_properties_desc),
                category = CommandCategory.SYSTEM,
                icon = Icons.Outlined.Settings
            )
        )
    }
    
    /**
     * 执行Shell命令
     */
    suspend fun executeCommand(command: String): CommandRecord {
        val result = withContext(Dispatchers.IO) {
            AndroidShellExecutor.executeShellCommand(command)
        }
        
        val record = CommandRecord(
            command = command,
            result = result,
            timestamp = System.currentTimeMillis()
        )
        
        return record
    }
    
}
