package io.legado.app.embedded

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf

/** 只传入无状态设计值；阅读进程不能为获取主题而启动宿主的数据或网络 owner。 */
class ReaderDesign(
    val colorScheme: (darkTheme: Boolean) -> ColorScheme,
    val typography: Typography,
    val shapes: Shapes,
    /** 同一 APK 内的宿主 Material View 主题，供尚未迁至 Compose 的阅读页面使用。 */
    val legacyTheme: Int = 0,
)

internal object ReaderDesignOwner {
    var design: ReaderDesign? = null
        private set

    fun install(design: ReaderDesign) {
        check(this.design == null) { "阅读设计只能在进程初始化时安装一次" }
        this.design = design
    }
}

internal val LocalReaderDesign = staticCompositionLocalOf { ReaderDesignOwner.design }
