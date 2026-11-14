package io.legado.app.embedded

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.Modifier

/** 只传入无状态设计值；阅读进程不能为获取主题而启动宿主的数据或网络 owner。 */
class ReaderDesign(
    val colorScheme: (darkTheme: Boolean) -> ColorScheme,
    val typography: Typography,
    val shapes: Shapes,
    /** 同一 APK 内的宿主 Material View 主题，供尚未迁至 Compose 的阅读页面使用。 */
    val legacyTheme: Int = 0,
    val chrome: ReaderChrome? = null,
    val legacySheetTheme: Int = 0,
)

/** 宿主无状态 UI 插槽；阅读仍持有导航、弹层与配置，库不反向依赖宿主模块。 */
interface ReaderChrome {
    @Composable fun SettingsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
        androidx.compose.material3.Icon(icon, contentDescription = null)
    }
    fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog)
    @Composable fun NavigationBar(modifier: Modifier, content: @Composable RowScope.() -> Unit)
    @Composable fun RowScope.NavigationItem(selected: Boolean, onClick: () -> Unit, label: String,
        modifier: Modifier, icon: @Composable () -> Unit)
    @Composable fun Sheet(visible: Boolean, onDismiss: () -> Unit, gesturesEnabled: Boolean,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit)
}

internal object ReaderDesignOwner {
    var design: ReaderDesign? = null
        private set

    fun install(design: ReaderDesign) {
        check(this.design == null) { "阅读设计只能在进程初始化时安装一次" }
        this.design = design
    }
}

internal val LocalReaderDesign = staticCompositionLocalOf { ReaderDesignOwner.design }

/** 仅在“我的”入口使用设置首页图标，不改变正文工具图标。 */
internal val LocalReaderSettingsIcons = staticCompositionLocalOf { false }
