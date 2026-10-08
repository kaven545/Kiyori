package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.system.OsConstants
import com.kiyori.runtime.tools.builtin.standard.CrossDeviceMoveException
import com.kiyori.runtime.tools.builtin.standard.FileCopyErrorCode
import com.kiyori.runtime.tools.builtin.standard.LocalCopyException
import java.nio.file.Path

/** 最小文件系统原语；不支持时明确失败，禁止退回可能覆盖目标的 rename/move。 */
internal object NativeNoReplaceCommit {
    init { System.loadLibrary("kiyori_fileops") }

    private external fun renameNoReplace(sourceUtf8: ByteArray, destinationUtf8: ByteArray): Int

    fun commit(source: Path, destination: Path) {
        val sourceText = source.toString()
        val destinationText = destination.toString()
        require('\u0000' !in sourceText && '\u0000' !in destinationText)
        // JNI Modified UTF-8 不能保真 emoji 路径，显式传递文件系统 UTF-8 字节。
        val error = renameNoReplace(sourceText.toByteArray(Charsets.UTF_8), destinationText.toByteArray(Charsets.UTF_8))
        if (error == 0) return
        // 只有 EXDEV 证明此次 rename 未生效且需要跨挂载点算法；不得从通用失败或文案推断。
        if (error == OsConstants.EXDEV) throw CrossDeviceMoveException()
        val code = when (error) {
            OsConstants.EEXIST, OsConstants.ENOTEMPTY -> FileCopyErrorCode.CONFLICT
            OsConstants.ENOSYS, OsConstants.EINVAL, OsConstants.EOPNOTSUPP -> FileCopyErrorCode.UNSUPPORTED
            else -> FileCopyErrorCode.FAILED
        }
        val message = when (code) {
            FileCopyErrorCode.CONFLICT -> "目标已存在"
            FileCopyErrorCode.UNSUPPORTED -> "当前文件系统不支持原子不覆盖提交"
            else -> "文件提交失败（errno=$error），源项目保留"
        }
        throw LocalCopyException(code, message)
    }
}
