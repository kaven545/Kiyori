package com.abrah.nightmare.embedded

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.abrah.nightmare.ui.ShellLoad

/** 宿主只提供外观与呈现容器；模型、工作流和任务状态仍由生成运行时持有。 */
interface ImageGenerationChrome {
    @Composable fun Theme(intent: android.content.Intent? = null, content: @Composable () -> Unit)
    @Composable fun Drawer(open: Boolean, onClose: () -> Unit, onModels: () -> Unit,
        onFlows: () -> Unit, onResults: () -> Unit, flowName: String, flowDirty: Boolean,
        onSaveFlow: () -> Unit, load: ShellLoad?, onSettings: () -> Unit, onAbout: () -> Unit)
    @Composable fun Sheet(onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        onMenu: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit)
}

object ImageGenerationDesign {
    // 上游独立组件测试/预览可不安装宿主；产品 Activity 在进入时强制检查。
    var chrome: ImageGenerationChrome? = null
        private set
    fun install(chrome: ImageGenerationChrome) { this.chrome = chrome }
    fun requireChrome(): ImageGenerationChrome = checkNotNull(chrome) { "Image generation host design is not installed" }
}
