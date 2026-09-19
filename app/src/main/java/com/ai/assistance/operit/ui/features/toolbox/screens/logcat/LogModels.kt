package com.ai.assistance.operit.ui.features.toolbox.screens.logcat


import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSemanticColors
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.resolveKiyoriSemanticColors

/** 日志记录数据类 */
data class LogRecord(
        val message: String,
        val level: LogLevel,
        val timestamp: Long = System.currentTimeMillis(),
        val tag: String? = null,
        val pid: String? = null,
        val tid: String? = null
)

/** 日志级别只持有身份；前景/容器通过宿主主题成对解析。 */
enum class LogLevel(val displayName: String, val symbol: String) {
    VERBOSE("详细", "V"), DEBUG("调试", "D"), INFO("信息", "I"),
    WARNING("警告", "W"), ERROR("错误", "E"), FATAL("致命", "F"),
    SILENT("静默", "S"), UNKNOWN("未知", "?")
}

internal fun resolveLogLevelColors(level: LogLevel, isDark: Boolean): KiyoriSemanticColors {
    val tone = when (level) {
        LogLevel.DEBUG -> KiyoriSemanticTone.BLUE
        LogLevel.INFO -> KiyoriSemanticTone.GREEN
        LogLevel.WARNING -> KiyoriSemanticTone.ORANGE
        LogLevel.ERROR -> KiyoriSemanticTone.RED
        LogLevel.FATAL -> KiyoriSemanticTone.PURPLE
        else -> null
    }
    return if (tone == null) resolveKiyoriIconColors(KiyoriIconRole.NEUTRAL, isDark)
        else resolveKiyoriSemanticColors(tone, isDark)
}
