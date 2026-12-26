package com.kiyori.runtime.tools.system

import android.content.Context
import android.content.pm.PackageManager
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.RootCommandExecutionMode
import com.kiyori.data.preferences.androidPermissionPreferences
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.system.ShellIdentity
import com.kiyori.runtime.tools.system.shell.RootShellExecutor
import com.topjohnwu.superuser.Shell
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Root权限授权管理器 提供检查设备是否root、请求root权限等功能 */
object RootAuthorizer {
    private const val TAG = "RootAuthorizer"

    // Root执行器实例
    @Volatile
    private var rootShellExecutor: RootShellExecutor? = null

    @Volatile
    private var appContextRef: Context? = null

    // 状态监听器列表
    private val stateChangeListeners = CopyOnWriteArrayList<() -> Unit>()

    // Root状态流
    private val _isRooted = MutableStateFlow(false)
    val isRooted: StateFlow<Boolean> = _isRooted.asStateFlow()

    // Root访问权限状态流
    private val _hasRootAccess = MutableStateFlow(false)
    val hasRootAccess: StateFlow<Boolean> = _hasRootAccess.asStateFlow()
    
    // 是否使用exec执行命令而不是libsu (适用于KernelSu等情况)
    @Volatile
    private var useExecForCommands = false

    private val knownRootManagerPackages = listOf(
        "com.topjohnwu.magisk",
        "io.github.vvb2060.magisk",
        "io.github.huskydg.magisk",
        "me.weishu.kernelsu",
        "me.weishu.kernelsu.next",
        "com.rifsxd.ksunext",
        "me.bmax.apatch",
        "com.sukisu.ultra",
        "eu.chainfire.supersu",
    )

    private val commonSuPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/vendor/bin/su",
        "/product/bin/su",
        "/su/bin/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
        "/data/adb/magisk/magisk",
        "/magisk/.core/bin/su",
        "/system/app/Superuser.apk",
        "/system/app/SuperSU.apk",
    )

    private fun ensureExecutorInitialized(context: Context?) {
        val appCtx = context?.applicationContext ?: appContextRef ?: return
        appContextRef = appCtx
        if (rootShellExecutor == null) {
            synchronized(this) {
                if (rootShellExecutor == null) {
                    rootShellExecutor = RootShellExecutor(appCtx).also { it.initialize() }
                }
            }
        }
        applyRootExecutionPreferences()
    }

    private fun normalizeSuCommand(command: String?): String {
        val normalized = command?.trim().orEmpty()
        return normalized.ifEmpty { "su" }
    }

    private fun parseSuCommandTokens(command: String): List<String> {
        return normalizeSuCommand(command).split(Regex("\\s+")).filter { it.isNotEmpty() }
    }

    private fun getConfiguredSuCommand(): String {
        return try {
            normalizeSuCommand(androidPermissionPreferences.getCustomSuCommand())
        } catch (e: Exception) {
            AppLogger.w(TAG, "读取自定义su命令失败，回退默认su", e)
            "su"
        }
    }

    private fun buildSuExecCommand(command: String): Array<String> {
        val tokens = parseSuCommandTokens(getConfiguredSuCommand())
        return (tokens + listOf("-c", command)).toTypedArray()
    }

    private fun buildSuVersionCommand(): Array<String> {
        val tokens = parseSuCommandTokens(getConfiguredSuCommand())
        return (tokens + "--version").toTypedArray()
    }

    private fun getRootExecutionModePreference(): RootCommandExecutionMode {
        return try {
            androidPermissionPreferences.getRootExecutionMode()
        } catch (e: Exception) {
            AppLogger.w(TAG, "读取Root执行模式偏好失败，回退自动模式", e)
            RootCommandExecutionMode.AUTO
        }
    }

    private fun applyRootExecutionPreferences() {
        val rootExecutionMode = getRootExecutionModePreference()
        val customSuCommand = if (rootExecutionMode == RootCommandExecutionMode.FORCE_EXEC) {
            getConfiguredSuCommand()
        } else {
            "su"
        }
        rootShellExecutor?.setExecSuCommand(customSuCommand)
    }
    
    // 静态初始化libsu
    init {
        // 确保libsu全局设置已配置
        try {
            // 配置Shell
            Shell.enableVerboseLogging = true
            Shell.setDefaultBuilder(Shell.Builder.create()
                .setFlags(Shell.FLAG_MOUNT_MASTER)
                .setTimeout(10)
            )
            AppLogger.d(TAG, "libsu Shell全局配置已初始化")
        } catch (e: Exception) {
            AppLogger.e(TAG, "libsu Shell全局配置初始化失败", e)
        }
    }

    /** 初始化Root授权器 */
    fun initialize(context: Context) {
        try {
            AppLogger.d(TAG, "初始化RootAuthorizer...")
            ensureExecutorInitialized(context)

            // 检查Root状态
            checkRootStatus(context)
            
            AppLogger.d(TAG, "RootAuthorizer初始化完成")
        } catch (e: Exception) {
            AppLogger.e(TAG, "operation RootAuthorizer failed type=${e.javaClass.simpleName}")
            // 设置默认状态
            _isRooted.value = false
            _hasRootAccess.value = false
        }
    }

    /**
     * 检查设备是否已Root以及应用是否有Root访问权限（只读非侵入式探测，不触发系统授权弹窗）
     * @param context 应用上下文
     * @return 是否已获取Root权限
     */
    fun checkRootStatus(context: Context): Boolean {
        try {
            AppLogger.d(TAG, "检查Root状态...")
            val appCtx = context.applicationContext
            ensureExecutorInitialized(appCtx)

            val rootExecutionMode = getRootExecutionModePreference()
            val libsuGranted =
                if (rootExecutionMode != RootCommandExecutionMode.FORCE_EXEC) {
                    runCatching {
                        Shell.isAppGrantedRoot() == true || Shell.getCachedShell()?.isRoot == true
                    }.getOrDefault(false)
                } else {
                    false
                }

            val deviceRooted = libsuGranted || isDeviceRooted(appCtx)
            _isRooted.value = deviceRooted
            AppLogger.d(TAG, "设备Root状态: $deviceRooted (libsuGranted=$libsuGranted)")

            if (!deviceRooted) {
                _hasRootAccess.value = false
                RootShellExecutor.updateCachedRootAvailability(false)
                notifyStateChanged()
                return false
            }

            useExecForCommands = when (rootExecutionMode) {
                RootCommandExecutionMode.FORCE_EXEC -> true
                RootCommandExecutionMode.FORCE_LIBSU -> false
                RootCommandExecutionMode.AUTO -> useExecForCommands
            }

            rootShellExecutor?.setUseExecMode(useExecForCommands)

            // 只读检查：已通过 libsu 确认授权直接为 true；exec 模式仅在本进程已授予或显式配置 FORCE_EXEC 时验证，
            // 避免打开权限页就意外弹出授权框。
            val hasAccess =
                when {
                    libsuGranted -> true
                    useExecForCommands && (_hasRootAccess.value || rootExecutionMode == RootCommandExecutionMode.FORCE_EXEC) ->
                        checkExecSuAccess()
                    else -> _hasRootAccess.value && (rootShellExecutor?.isAvailable() == true)
                }

            _hasRootAccess.value = hasAccess
            RootShellExecutor.updateCachedRootAvailability(hasAccess)
            AppLogger.d(TAG, "应用Root访问权限: $hasAccess，使用exec模式: $useExecForCommands")

            notifyStateChanged()
            return hasAccess
        } catch (e: Exception) {
            AppLogger.e(TAG, "检查Root状态时出错", e)
            _isRooted.value = false
            _hasRootAccess.value = false
            RootShellExecutor.updateCachedRootAvailability(false)
            notifyStateChanged()
            return false
        }
    }

    /**
     * 判断设备是否已Root（不一定意味着应用有Root权限）
     * 使用多种方法检测设备是否Root
     * @return 设备是否已Root
     */
    fun isDeviceRooted(): Boolean = isDeviceRooted(appContextRef)

    fun isDeviceRooted(context: Context?): Boolean {
        try {
            AppLogger.d(TAG, "检查设备是否已Root...")
            val rootExecutionMode = getRootExecutionModePreference()

            if (rootExecutionMode == RootCommandExecutionMode.FORCE_EXEC) {
                AppLogger.d(TAG, "Root执行模式已手动设为exec，跳过libsu自动检测")
                useExecForCommands = true
                if (checkExecSuAccess()) {
                    return true
                }
            }

            // 方法1: 使用libsu无副作用检查
            if (rootExecutionMode != RootCommandExecutionMode.FORCE_EXEC) {
                try {
                    val isRoot = Shell.isAppGrantedRoot() == true || Shell.getCachedShell()?.isRoot == true
                    if (isRoot) {
                        AppLogger.d(TAG, "libsu检测到设备已Root并授予应用权限")
                        useExecForCommands = false
                        return true
                    }
                } catch (e: Exception) {
                    AppLogger.d(TAG, "libsu检测Root失败: ${e.message}")
                }
            }

            // 方法2: 检查KernelSU / APatch / su --version
            if (rootExecutionMode != RootCommandExecutionMode.FORCE_LIBSU && checkKernelSu()) {
                AppLogger.d(TAG, "检测到su/KernelSU，设备已Root")
                return true
            }

            // 方法3: 检查常见 su 与 Root 二进制路径
            for (path in commonSuPaths) {
                if (File(path).exists()) {
                    AppLogger.d(TAG, "发现su文件: $path")
                    return true
                }
            }

            // 方法4: 遍历 PATH 查找 su
            val pathEnv = System.getenv("PATH").orEmpty()
            if (pathEnv.isNotBlank()) {
                for (dir in pathEnv.split(File.pathSeparatorChar)) {
                    if (dir.isBlank()) continue
                    val candidate = File(dir, "su")
                    if (candidate.exists()) {
                        AppLogger.d(TAG, "在PATH中发现su: ${candidate.absolutePath}")
                        return true
                    }
                }
            }

            // 方法5: 检查常见 Root 管理器应用（兼容 KernelSU / APatch / Magisk 隐藏 su 路径场景）
            val pm = (context ?: appContextRef)?.packageManager
            if (pm != null && hasKnownRootManagerInstalled(pm)) {
                AppLogger.d(TAG, "检测到已安装的Root管理器应用")
                return true
            }

            // 方法6: 检查是否可以执行 which su
            try {
                val process = Runtime.getRuntime().exec(arrayOf("which", "su"))
                val finished = process.waitFor(2, TimeUnit.SECONDS)
                val exitCode = if (finished) process.exitValue() else {
                    process.destroyForcibly()
                    -1
                }
                if (exitCode == 0) {
                    AppLogger.d(TAG, "su命令可用，设备已Root")
                    return true
                }
            } catch (e: Exception) {
                AppLogger.d(TAG, "检查su命令失败: ${e.message}")
            }

            AppLogger.d(TAG, "设备未检测到Root")
            if (rootExecutionMode == RootCommandExecutionMode.AUTO) {
                useExecForCommands = false
            }
            return false
        } catch (e: Exception) {
            AppLogger.e(TAG, "检查设备Root状态时出错", e)
            useExecForCommands = false
            return false
        }
    }

    @Suppress("DEPRECATION")
    private fun hasKnownRootManagerInstalled(pm: PackageManager): Boolean =
        knownRootManagerPackages.any { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: Exception) {
                false
            }
        }
    
    /**
     * 检查是否是KernelSU
     * @return 是否检测到KernelSU
     */
    private fun checkKernelSu(): Boolean {
        try {
            AppLogger.d(TAG, "检查KernelSU...")

            // 执行su --version命令
            val process = Runtime.getRuntime().exec(buildSuVersionCommand())
            val finished = process.waitFor(2, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return false
            }
            val result =
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    reader.readText().trim()
                }
            val exitCode = process.exitValue()
            
            AppLogger.d(TAG, "su --version输出: $result (退出码: $exitCode)")
            
            // 检查输出是否包含KernelSU或APatch
            val isKernelSu =
                result.contains("KernelSU", ignoreCase = true) ||
                    result.contains("APatch", ignoreCase = true)
            if (isKernelSu) {
                AppLogger.d(TAG, "检测到KernelSU/APatch")
                useExecForCommands = true
            }
            
            return isKernelSu || exitCode == 0
        } catch (e: Exception) {
            AppLogger.d(TAG, "检查KernelSU失败: ${e.message}")
            return false
        }
    }
    
    /**
     * 检查通过exec方式执行su命令是否可行
     * @return 是否可以使用exec执行su命令
     */
    private fun checkExecSuAccess(): Boolean {
        try {
            AppLogger.d(TAG, "检查exec su访问权限...")

            // 执行一个简单的测试命令
            val process = Runtime.getRuntime().exec(buildSuExecCommand("echo success"))
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return false
            }
            val result =
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    reader.readText().trim()
                }
            val exitCode = process.exitValue()
            
            AppLogger.d(TAG, "exec su测试结果: $result (退出码: $exitCode)")
            
            return result == "success" && exitCode == 0
        } catch (e: Exception) {
            AppLogger.e(TAG, "检查exec su访问权限失败", e)
            return false
        }
    }

    /**
     * 请求Root权限（尝试获取su权限）
     * 注意：这将触发Root管理应用的权限授予弹窗（如Magisk、KernelSU、APatch等）
     * 全程在后台线程执行，避免阻塞主线程，并在重申授权前清理非 root 缓存 Shell。
     */
    fun requestRootPermission(onResult: (Boolean) -> Unit) {
        requestRootPermission(appContextRef, onResult)
    }

    fun requestRootPermission(context: Context?, onResult: (Boolean) -> Unit) {
        Shell.EXECUTOR.execute {
            try {
                AppLogger.d(TAG, "正在请求Root权限...")
                ensureExecutorInitialized(context)
                val rootExecutionMode = getRootExecutionModePreference()
                val shouldTryExecFirst =
                    rootExecutionMode == RootCommandExecutionMode.FORCE_EXEC ||
                        (rootExecutionMode == RootCommandExecutionMode.AUTO && useExecForCommands)

                if (shouldTryExecFirst) {
                    val granted = requestRootViaExec()
                    if (granted || rootExecutionMode == RootCommandExecutionMode.FORCE_EXEC) {
                        publishRootGrantResult(granted, useExec = true)
                        onResult(granted)
                        return@execute
                    }
                }

                // 若 libsu 此前缓存了非 root Shell，必须先关闭它，否则 Shell.getShell() 会直接复用旧非 root 实例而不触发授权弹窗。
                runCatching {
                    val cached = Shell.getCachedShell()
                    if (cached != null && !cached.isRoot) {
                        cached.close()
                    }
                }

                val shell = Shell.getShell()
                var granted = shell.isRoot
                var resolvedUseExec = false
                if (!granted && rootExecutionMode == RootCommandExecutionMode.AUTO && !shouldTryExecFirst) {
                    // 兼容部分 KernelSU / APatch / 自定义 su 场景：libsu 未拿到 root 时再尝试一次 exec su。
                    if (requestRootViaExec()) {
                        granted = true
                        resolvedUseExec = true
                    }
                }
                AppLogger.d(TAG, "Root权限请求结果: ${if (granted) "已授予" else "已拒绝"} (exec=$resolvedUseExec)")
                publishRootGrantResult(granted, useExec = resolvedUseExec)
                onResult(granted)
            } catch (e: Exception) {
                AppLogger.e(TAG, "请求Root权限时出错", e)
                publishRootGrantResult(false, useExec = useExecForCommands)
                onResult(false)
            }
        }
    }

    private fun requestRootViaExec(): Boolean =
        try {
            val process = Runtime.getRuntime().exec(buildSuExecCommand("echo granted"))
            val result =
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    reader.readLine()?.trim()
                }
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            val exitCode = if (finished) process.exitValue() else {
                process.destroyForcibly()
                -1
            }
            val granted = result == "granted" && exitCode == 0
            AppLogger.d(TAG, "通过exec请求Root权限结果: ${if (granted) "已授予" else "已拒绝"} (exit=$exitCode)")
            granted
        } catch (e: Exception) {
            AppLogger.e(TAG, "通过exec请求Root权限失败", e)
            false
        }

    private fun publishRootGrantResult(granted: Boolean, useExec: Boolean) {
        if (granted) {
            useExecForCommands = useExec
            rootShellExecutor?.setUseExecMode(useExec)
            _isRooted.value = true
        }
        _hasRootAccess.value = granted
        RootShellExecutor.updateCachedRootAvailability(granted)
        notifyStateChanged()
    }

    /**
     * 执行Root命令
     * @param command 要执行的命令
     * @param context 应用上下文
     * @return 命令执行结果
     */
    suspend fun executeRootCommand(command: String, context: Context): Pair<Boolean, String> {
        try {
            AppLogger.d(
                TAG,
                "执行Root命令 (${com.kiyori.runtime.tools.system.shell.ShellCommandDiagnostics.describe(command)})",
            )

            // 检查Root执行器是否可用
            if (rootShellExecutor == null || !_hasRootAccess.value) {
                return Pair(false, context.getString(R.string.root_authorizer_not_initialized))
            }

            // 使用Root执行器执行命令（以ROOT身份）
            val result = rootShellExecutor!!.executeCommand(command, ShellIdentity.ROOT)
            return Pair(result.success, if (result.success) result.stdout else result.stderr)
        } catch (e: Exception) {
            AppLogger.e(TAG, "执行Root命令时出错", e)
            return Pair(false, context.getString(R.string.root_authorizer_execute_error, e.message ?: ""))
        }
    }

    /**
     * 添加状态变更监听器
     * @param listener 状态变更监听器
     */
    fun addStateChangeListener(listener: () -> Unit) {
        stateChangeListeners.add(listener)
    }

    /**
     * 移除状态变更监听器
     * @param listener 状态变更监听器
     */
    fun removeStateChangeListener(listener: () -> Unit) {
        stateChangeListeners.remove(listener)
    }

    /** 通知所有监听器状态已变更 */
    private fun notifyStateChanged() {
        stateChangeListeners.forEach { it.invoke() }
    }
}
