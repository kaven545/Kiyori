package com.kiyori.runtime.tools.agent

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import java.util.Locale

/**
 * 手机自动化任务启动策略：
 * - RESUME：优先把后台已有应用任务直接切回前台（或迁移至虚拟屏），保留用户停留的当前页面，未运行时再启动；
 * - CURRENT：不启动也不切换应用，直接从当前可见页面继续；
 * - FRESH：显式从应用入口重新打开（冷启/回到首页）。
 */
enum class PhoneAgentLaunchMode(val wireValue: String) {
    RESUME("resume"),
    CURRENT("current"),
    FRESH("fresh");

    companion object {
        fun parse(raw: String?, hasTargetApp: Boolean): PhoneAgentLaunchMode {
            val normalized = raw?.trim()?.lowercase(Locale.US).orEmpty()
            if (normalized.isEmpty()) {
                return if (hasTargetApp) RESUME else CURRENT
            }
            return when (normalized) {
                "resume", "continue", "keep", "keep_page", "background" -> RESUME
                "current", "current_screen", "screen", "none" -> CURRENT
                "fresh", "restart", "relaunch", "cold", "home" -> FRESH
                else -> throw IllegalArgumentException(
                    "Invalid launch_mode '$raw'. Supported values: 'resume', 'current', 'fresh'.",
                )
            }
        }
    }
}

/** 已发现的后台/最近应用任务快照。 */
data class BackgroundAppTask(
    val taskId: Int?,
    val packageName: String,
    val topActivity: String?,
    val displayId: Int?,
    val appLabel: String,
    val source: String,
)

/**
 * 解析并恢复 Android 后台已有任务，避免 `am start -n` 等无 LAUNCHER 标记的调用
 * 触发 `singleTask`/`SplashActivity` 把用户原本停留好的页面重置回首页。
 */
object BackgroundAppTaskManager {
    private const val TAG = "BackgroundAppTaskManager"

    private val PREVIOUS_APP_ALIASES = setOf(
        "previous",
        "last",
        "recent",
        "prev",
        "上一个",
        "上一个应用",
        "刚刚",
        "刚才",
        "刚才的应用",
        "后台应用",
    )

    private val IGNORED_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.shell",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
    )

    private val taskHeaderRegex = Regex("""(?:Task|TaskRecord)\{[^}]*#(\d+)[^}]*\}""")
    private val affinityPackageRegex = Regex("""\bA=(?:\d+:)?([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)""")
    private val realActivityRegex = Regex("""(?:realActivity|origActivity)=([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)/([^\s}]+)""")
    private val topActivityRegex = Regex("""(?:topActivity|topResumedActivity)=ComponentInfo\{([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)/([^}]+)\}""")
    private val activityRecordRegex = Regex("""ActivityRecord\{[^}]*\s+u\d+\s+([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)/([^\s}]+)""")
    private val displayIdRegex = Regex("""\b(?:mDisplayId|displayId)=(\d+)""")
    private val displaySectionRegex = Regex("""^\s*Display #(\d+)\b""")

    fun isPreviousAppAlias(rawTarget: String?): Boolean {
        val cleaned = rawTarget?.trim()?.lowercase(Locale.US).orEmpty()
        return cleaned.isNotEmpty() && cleaned in PREVIOUS_APP_ALIASES
    }

    /**
     * 解析 `dumpsys activity recents` 或 `dumpsys activity tasks` 输出中的活动任务列表（按原顺序保留 MRU 优先级）。
     * 纯 JVM 函数，供单元测试直接验证 Android 10–16 及主流 OEM 的不同格式。
     */
    internal fun parseTasksFromDumpsys(
        output: String,
        hostPackage: String,
        launcherPackages: Set<String> = emptySet(),
    ): List<BackgroundAppTask> {
        if (output.isBlank()) return emptyList()

        val result = mutableListOf<BackgroundAppTask>()
        val seenPackages = linkedSetOf<String>()

        var currentDisplayId: Int? = null
        var taskId: Int? = null
        var taskPackage: String? = null
        var taskTopActivity: String? = null
        var taskDisplayId: Int? = null
        var taskIsHome = false

        fun flushCurrent() {
            val pkg = taskPackage?.trim().orEmpty()
            if (pkg.isNotEmpty() &&
                !taskIsHome &&
                pkg != hostPackage &&
                pkg !in IGNORED_PACKAGES &&
                pkg !in launcherPackages &&
                seenPackages.add(pkg)
            ) {
                result.add(
                    BackgroundAppTask(
                        taskId = taskId,
                        packageName = pkg,
                        topActivity = taskTopActivity,
                        displayId = taskDisplayId ?: currentDisplayId,
                        appLabel = pkg,
                        source = "shizuku_tasks",
                    ),
                )
            }
            taskId = null
            taskPackage = null
            taskTopActivity = null
            taskDisplayId = null
            taskIsHome = false
        }

        for (line in output.lineSequence()) {
            val sectionMatch = displaySectionRegex.find(line)
            if (sectionMatch != null) {
                flushCurrent()
                currentDisplayId = sectionMatch.groupValues[1].toIntOrNull()
                continue
            }

            val headerMatch = taskHeaderRegex.find(line)
            if (headerMatch != null) {
                flushCurrent()
                taskId = headerMatch.groupValues[1].toIntOrNull()
                taskIsHome = line.contains("type=home", ignoreCase = true) ||
                    line.contains("ACTIVITY_TYPE_HOME", ignoreCase = true)
                taskPackage = affinityPackageRegex.find(line)?.groupValues?.getOrNull(1)
                taskDisplayId = displayIdRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: currentDisplayId
                continue
            }

            if (taskId == null) continue

            if (line.contains("type=home", ignoreCase = true) ||
                line.contains("ACTIVITY_TYPE_HOME", ignoreCase = true)
            ) {
                taskIsHome = true
            }

            displayIdRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { d ->
                taskDisplayId = d
            }

            topActivityRegex.find(line)?.let { m ->
                val pkg = m.groupValues[1]
                val act = normalizeActivityComponent(pkg, m.groupValues[2])
                if (taskPackage == null) taskPackage = pkg
                taskTopActivity = act
            }

            if (taskTopActivity == null) {
                activityRecordRegex.find(line)?.let { m ->
                    val pkg = m.groupValues[1]
                    val act = normalizeActivityComponent(pkg, m.groupValues[2])
                    if (taskPackage == null) taskPackage = pkg
                    taskTopActivity = act
                }
            }

            realActivityRegex.find(line)?.let { m ->
                val pkg = m.groupValues[1]
                val act = normalizeActivityComponent(pkg, m.groupValues[2])
                if (taskPackage == null) taskPackage = pkg
                if (taskTopActivity == null) taskTopActivity = act
            }
        }
        flushCurrent()

        return result
    }

    private fun normalizeActivityComponent(pkg: String, rawAct: String): String {
        val cleaned = rawAct.trim()
        return when {
            cleaned.startsWith(".") -> "$pkg$cleaned"
            cleaned.contains('.') -> cleaned
            else -> "$pkg.$cleaned"
        }
    }

    private fun resolveLauncherPackages(context: Context): Set<String> {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun resolveAppLabel(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() } ?: packageName
        } catch (_: Exception) {
            packageName
        }
    }

    /**
     * 按实时权限查询近期后台应用（按最近使用优先排序）：
     * 1. 已授权 Shizuku/Root：读取 `dumpsys activity recents` / `dumpsys activity tasks` 获取精准 taskId、topActivity 与 displayId；
     * 2. 内置无障碍：补充无障碍服务观察到的最近外部前台应用队列；
     * 3. UsageStats（已授权时）：补充最近 30 分钟的前台应用记录。
     */
    suspend fun listRecentBackgroundApps(context: Context, limit: Int = 8): List<BackgroundAppTask> {
        val hostPkg = context.packageName
        val launchers = resolveLauncherPackages(context)
        val merged = linkedMapOf<String, BackgroundAppTask>()

        if (AndroidShellExecutor.isPrivilegedExecutionConfiguredOrAvailable()) {
            val recentsOut = try {
                AndroidShellExecutor.executePrivilegedShellCommand("dumpsys activity recents")
            } catch (e: Exception) {
                KiyoriLogger.w(TAG, "dumpsys activity recents failed: ${e.message}")
                null
            }
            if (recentsOut != null && recentsOut.success && recentsOut.stdout.isNotBlank()) {
                parseTasksFromDumpsys(recentsOut.stdout, hostPkg, launchers).forEach { task ->
                    merged.putIfAbsent(
                        task.packageName,
                        task.copy(appLabel = resolveAppLabel(context, task.packageName)),
                    )
                }
            }

            if (merged.isEmpty()) {
                val tasksOut = try {
                    AndroidShellExecutor.executePrivilegedShellCommand("dumpsys activity tasks")
                } catch (e: Exception) {
                    KiyoriLogger.w(TAG, "dumpsys activity tasks failed: ${e.message}")
                    null
                }
                if (tasksOut != null && tasksOut.success && tasksOut.stdout.isNotBlank()) {
                    parseTasksFromDumpsys(tasksOut.stdout, hostPkg, launchers).forEach { task ->
                        merged.putIfAbsent(
                            task.packageName,
                            task.copy(appLabel = resolveAppLabel(context, task.packageName)),
                        )
                    }
                }
            }
        }

        // 补充无障碍观察到的最近外部应用
        UIHierarchyManager.getRecentExternalPackages()
            .filter { it != hostPkg && it !in IGNORED_PACKAGES && it !in launchers }
            .forEach { pkg ->
                merged.putIfAbsent(
                    pkg,
                    BackgroundAppTask(
                        taskId = null,
                        packageName = pkg,
                        topActivity = null,
                        displayId = 0,
                        appLabel = resolveAppLabel(context, pkg),
                        source = "accessibility",
                    ),
                )
            }

        // 若仍为空且用户已授予 UsageStats 权限，补充最近 30 分钟内打开过的应用
        if (merged.isEmpty() && hasUsageStatsPermission(context)) {
            queryUsageStatsRecentPackages(context, hostPkg, launchers).forEach { pkg ->
                merged.putIfAbsent(
                    pkg,
                    BackgroundAppTask(
                        taskId = null,
                        packageName = pkg,
                        topActivity = null,
                        displayId = 0,
                        appLabel = resolveAppLabel(context, pkg),
                        source = "usage_stats",
                    ),
                )
            }
        }

        return merged.values.take(limit.coerceIn(1, 20))
    }

    /** 查找指定包名在后台或任一显示屏上正在运行的任务。 */
    suspend fun findRunningTask(context: Context, packageName: String): BackgroundAppTask? {
        val target = packageName.trim()
        if (target.isEmpty()) return null
        if (!AndroidShellExecutor.isPrivilegedExecutionConfiguredOrAvailable()) return null
        val hostPkg = context.packageName
        val launchers = resolveLauncherPackages(context)

        // 优先查询 tasks（包含虚拟屏与当前活跃任务），再查 recents
        for (cmd in listOf("dumpsys activity tasks", "dumpsys activity recents")) {
            val res = try {
                AndroidShellExecutor.executePrivilegedShellCommand(cmd)
            } catch (_: Exception) {
                null
            } ?: continue
            if (!res.success || res.stdout.isBlank()) continue
            val found = parseTasksFromDumpsys(res.stdout, hostPkg, launchers)
                .firstOrNull { it.packageName == target }
            if (found != null) {
                return found.copy(appLabel = resolveAppLabel(context, found.packageName))
            }
        }
        return null
    }

    /** 将已有任务无重置地切回前台或迁移到目标显示屏（优先 Shower Binder，其次 `am display move-stack`）。 */
    suspend fun moveExistingTaskToDisplay(taskId: Int, targetDisplayId: Int): Boolean {
        if (taskId <= 0) return false
        // 1) 优先通过已连接的 Shower 服务调用 IActivityTaskManager.moveRootTaskToDisplay / moveTaskToFront
        val movedViaBinder = try {
            if (targetDisplayId == 0) {
                ShowerController.moveTaskToDisplay(taskId, 0) || ShowerController.moveTaskToFront(taskId)
            } else {
                ShowerController.moveTaskToDisplay(taskId, targetDisplayId)
            }
        } catch (e: Exception) {
            KiyoriLogger.w(TAG, "Binder moveTask($taskId -> display $targetDisplayId) failed: ${e.message}")
            false
        }
        if (movedViaBinder) {
            if (targetDisplayId == 0) {
                runCatching { ShowerController.moveTaskToFront(taskId) }
            }
            return true
        }

        // 2) 回退到特权 shell `am display move-stack <taskId> <displayId>`
        if (AndroidShellExecutor.isPrivilegedExecutionConfiguredOrAvailable()) {
            val cmd = "am display move-stack $taskId $targetDisplayId"
            val result = try {
                AndroidShellExecutor.executePrivilegedShellCommand(cmd)
            } catch (e: Exception) {
                KiyoriLogger.w(TAG, "Shell '$cmd' failed: ${e.message}")
                null
            }
            if (result != null && result.success) {
                return true
            }
        }
        return false
    }

    /** 在主屏上把指定后台 taskId 原样切回前台（不发送新 Intent，不重置 Activity 栈）。 */
    suspend fun bringExistingTaskToFrontOnMain(taskId: Int, currentDisplayId: Int?): Boolean {
        if (taskId <= 0) return false
        if (currentDisplayId != null && currentDisplayId != 0) {
            moveExistingTaskToDisplay(taskId, 0)
        }
        return try {
            ShowerController.moveTaskToFront(taskId)
        } catch (e: Exception) {
            KiyoriLogger.w(TAG, "bringExistingTaskToFrontOnMain($taskId) failed: ${e.message}")
            false
        }
    }

    /**
     * 精确核验并迁移指定会话任务回主屏（修复 B04）：
     * 只接受匹配具体 `(taskId, packageName, sourceDisplayId)` 的唯一任务；
     * 若缺失、已消失或出现歧义，绝不回退挑选同屏其他任务或跨屏同包任务。
     */
    suspend fun moveVerifiedTaskToMain(
        context: Context,
        sourceDisplayId: Int,
        expectedTaskId: Int?,
        expectedPackage: String?,
    ): com.kiyori.runtime.tools.agent.session.MoveTaskResult {
        if (sourceDisplayId <= 0) {
            return com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "INVALID_SOURCE_DISPLAY",
                message = "无效的源虚拟屏标识，未执行任务迁移。",
            )
        }
        val pkg = expectedPackage?.trim()?.takeIf { it.isNotEmpty() }
            ?: return com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "MISSING_TARGET_PACKAGE",
                message = "缺少明确的应用包名，已保留原虚拟屏窗口。",
            )
        val tasks = queryCurrentTasks(context)
        val matchingOnSource = tasks.filter { task ->
            task.displayId == sourceDisplayId &&
                task.packageName == pkg &&
                (expectedTaskId == null || expectedTaskId <= 0 || task.taskId == expectedTaskId)
        }
        if (matchingOnSource.isEmpty()) {
            return com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "TASK_NOT_FOUND_ON_SOURCE_DISPLAY",
                message = "未在当前虚拟屏找到匹配的原始任务，已保留原窗口以免误移其他任务。",
            )
        }
        if (matchingOnSource.size > 1 && (expectedTaskId == null || expectedTaskId <= 0)) {
            return com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "AMBIGUOUS_SOURCE_TASK",
                message = "检测到多个同名应用任务，无法唯一确认原任务，已保留原窗口。",
            )
        }
        val exactTask = matchingOnSource.single()
        val taskId = exactTask.taskId?.takeIf { it > 0 }
            ?: return com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "MISSING_TASK_ID",
                message = "系统未提供有效的任务编号，无法安全移回主屏。",
            )
        val moved = moveExistingTaskToDisplay(taskId, 0)
        if (!moved) {
            return com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "MOVE_REJECTED",
                message = "移回主屏未成功，原虚拟屏已暂停并保留。",
            )
        }
        runCatching { ShowerController.moveTaskToFront(taskId) }
        val afterTasks = queryCurrentTasks(context)
        val verifiedOnMain = afterTasks.any { it.taskId == taskId && it.displayId == 0 && it.packageName == pkg }
        return if (verifiedOnMain || afterTasks.isEmpty()) {
            com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = true,
                message = "已将目标应用移回主屏并停止自动操作。",
                targetDisplayId = 0,
                verifiedTaskId = taskId,
            )
        } else {
            com.kiyori.runtime.tools.agent.session.MoveTaskResult(
                success = false,
                reasonCode = "MOVE_UNVERIFIED",
                message = "已尝试移回主屏，但未能核实同一任务出现在主屏，请手动检查。",
            )
        }
    }

    private suspend fun queryCurrentTasks(context: Context): List<BackgroundAppTask> {
        val hostPkg = context.packageName
        val launchers = resolveLauncherPackages(context)
        val tasksOut = try {
            AndroidShellExecutor.executePrivilegedShellCommand("dumpsys activity tasks")
        } catch (_: Exception) {
            null
        }
        return if (tasksOut != null && tasksOut.success) {
            parseTasksFromDumpsys(tasksOut.stdout, hostPkg, launchers)
        } else {
            emptyList()
        }
    }

    /** 将指定显示屏上正在运行的应用任务移回主屏（严格限定源屏且优先精确包名，绝不跨屏挑错任务）。 */
    suspend fun moveDisplayTopTaskToMain(context: Context, virtualDisplayId: Int, preferredPackage: String? = null): Boolean {
        if (virtualDisplayId <= 0) return false
        if (!preferredPackage.isNullOrBlank()) {
            return moveVerifiedTaskToMain(
                context = context,
                sourceDisplayId = virtualDisplayId,
                expectedTaskId = null,
                expectedPackage = preferredPackage,
            ).success
        }
        val tasksOnDisplay = queryCurrentTasks(context).filter { it.displayId == virtualDisplayId }
        val uniqueTask = tasksOnDisplay.singleOrNull() ?: return false
        val taskId = uniqueTask.taskId?.takeIf { it > 0 } ?: return false
        val moved = moveExistingTaskToDisplay(taskId, 0)
        if (moved) {
            runCatching { ShowerController.moveTaskToFront(taskId) }
        }
        return moved
    }

    @Suppress("DEPRECATION")
    private fun hasUsageStatsPermission(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    private fun queryUsageStatsRecentPackages(
        context: Context,
        hostPkg: String,
        launchers: Set<String>,
    ): List<String> {
        return try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyList()
            val end = System.currentTimeMillis()
            val start = end - 30 * 60 * 1000L
            val events = manager.queryEvents(start, end)
            val event = UsageEvents.Event()
            val ordered = ArrayList<String>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForeground = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
                if (isForeground) {
                    val pkg = event.packageName
                    if (!pkg.isNullOrBlank() && pkg != hostPkg && pkg !in IGNORED_PACKAGES && pkg !in launchers) {
                        ordered.add(pkg)
                    }
                }
            }
            ordered.asReversed().distinct().take(8)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
