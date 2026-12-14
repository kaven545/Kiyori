package com.kiyori.platform.storage

import java.io.File
import java.util.Locale

/**
 * 对话工作区 / 目录运行环境的唯一规范化入口。
 *
 * 历史代码混用了 `null`、空字符串与 `"android"` 表示 Android 本地环境，导致
 * Web 预览服务、工作区配置读取和文件工具之间频繁出现 `Unsupported workspace environment`。
 * 所有读写边界均通过本文件归一化：
 * - Android 本地：`normalizeWorkspaceEnv(...) == null`
 * - Linux 终端：`"linux"`
 * - 远程 SSH：`"ssh"`
 * - SAF 授权书签：`"repo:<bookmark>"`
 */
enum class WorkspaceEnvironmentKind {
    ANDROID_LOCAL,
    LINUX,
    REMOTE_SSH,
    SAF_BOOKMARK,
}

object WorkspaceEnvironment {

    const val ENV_LINUX = "linux"
    const val ENV_SSH = "ssh"
    const val SAF_PREFIX = "repo:"

    /**
     * 将外部或持久化环境值归一化为单一标准：
     * Android 本地统一为 `null`（与 Room `chats.workspaceEnv` 和标准本地文件工具契约一致）。
     */
    fun normalize(rawEnv: String?): String? {
        val trimmed = rawEnv?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("android", ignoreCase = true)) {
            return null
        }
        if (trimmed.equals(ENV_LINUX, ignoreCase = true)) {
            return ENV_LINUX
        }
        if (trimmed.equals(ENV_SSH, ignoreCase = true) || trimmed.equals("remote", ignoreCase = true)) {
            return ENV_SSH
        }
        if (trimmed.startsWith(SAF_PREFIX, ignoreCase = true)) {
            return trimmed
        }
        return trimmed
    }

    fun isAndroidLocal(rawEnv: String?): Boolean {
        val trimmed = rawEnv?.trim().orEmpty()
        return trimmed.isEmpty() || trimmed.equals("android", ignoreCase = true)
    }

    fun isLinux(rawEnv: String?): Boolean =
        rawEnv?.trim()?.equals(ENV_LINUX, ignoreCase = true) == true

    fun isRemoteSsh(rawEnv: String?): Boolean {
        val trimmed = rawEnv?.trim().orEmpty()
        return trimmed.equals(ENV_SSH, ignoreCase = true) || trimmed.equals("remote", ignoreCase = true)
    }

    fun isSafBookmark(rawEnv: String?, path: String? = null): Boolean {
        val envTrimmed = rawEnv?.trim().orEmpty()
        if (envTrimmed.startsWith(SAF_PREFIX, ignoreCase = true) && envTrimmed.length > SAF_PREFIX.length) {
            return true
        }
        val pathTrimmed = path?.trim().orEmpty()
        return pathTrimmed.startsWith(SAF_PREFIX, ignoreCase = true) && pathTrimmed.length > SAF_PREFIX.length
    }

    fun classify(path: String?, rawEnv: String?): WorkspaceEnvironmentKind = when {
        isSafBookmark(rawEnv, path) -> WorkspaceEnvironmentKind.SAF_BOOKMARK
        isLinux(rawEnv) -> WorkspaceEnvironmentKind.LINUX
        isRemoteSsh(rawEnv) -> WorkspaceEnvironmentKind.REMOTE_SSH
        isAndroidLocal(rawEnv) -> WorkspaceEnvironmentKind.ANDROID_LOCAL
        else -> WorkspaceEnvironmentKind.REMOTE_SSH
    }

    /**
     * 根据目录路径安全推导规范化的 `workspaceEnv`。
     * - `repo:<id>[/sub]` -> `"repo:<id>"`
     * - Android 本地目录（`/storage/`、`/sdcard`、`/data/`、`/mnt/sdcard` 或本机已存在的目录）-> `null`
     * - Linux 路径（`/workspace`、`/root`、`/home` 等）-> `"linux"`
     */
    fun inferForPath(path: String): String? {
        val trimmed = path.trim()
        if (trimmed.startsWith(SAF_PREFIX, ignoreCase = true)) {
            val remainder = trimmed.substring(SAF_PREFIX.length)
            val repoName = remainder.substringBefore('/').trim()
            return if (repoName.isNotEmpty()) "$SAF_PREFIX$repoName" else trimmed
        }
        val lowered = trimmed.lowercase(Locale.ROOT)
        if (
            lowered.startsWith("/storage/") ||
            lowered == "/sdcard" ||
            lowered.startsWith("/sdcard/") ||
            lowered.startsWith("/data/") ||
            lowered.startsWith("/mnt/sdcard")
        ) {
            return null
        }
        val localFile = File(trimmed)
        if (localFile.isAbsolute && localFile.exists() && localFile.isDirectory) {
            return null
        }
        return ENV_LINUX
    }

    /** 将环境规范值映射为工具参数所需的显式 environment 字段。 */
    fun toToolEnvironment(rawEnv: String?, path: String? = null): String {
        val normalized = normalize(rawEnv)
        if (normalized != null) return normalized
        if (isSafBookmark(rawEnv, path)) {
            return inferForPath(path.orEmpty()) ?: "android"
        }
        return "android"
    }
}

/** 工作区环境未就绪或不可达时的可诊断异常，供 UI 展示精准修复指引而非泛化报错。 */
class WorkspaceEnvironmentUnavailableException(
    message: String,
    cause: Throwable? = null,
) : java.io.IOException(message, cause)
