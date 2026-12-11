package com.abrah.nightmare.embedded

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.ui.ShellLoad

/** 宿主只提供外观与呈现容器；模型、工作流和任务状态仍由生成运行时持有。 */
interface ImageGenerationChrome {
    @Composable fun Theme(intent: android.content.Intent? = null, content: @Composable () -> Unit)
    @Composable fun Drawer(open: Boolean, onClose: () -> Unit, onModels: () -> Unit,
        onFlows: () -> Unit, onResults: () -> Unit, flowName: String, flowDirty: Boolean,
        modelCount: Int?, flowCount: Int?, resultCount: Int?, onSettings: () -> Unit,
        workflows: List<String> = emptyList(), onOpenWorkflow: (String) -> Unit = {},
        onRenameWorkflow: (String, String) -> Boolean = { _, _ -> false }, onDeleteWorkflow: (String) -> Boolean = { false },
        onMoveWorkflow: (String, Int) -> Unit = { _, _ -> }, workflowError: String? = null,
        onDismissWorkflowError: () -> Unit = {}, validateWorkflowName: (String) -> String? = { null },
        onHome: () -> Unit = {}, currentView: com.abrah.nightmare.MainView? = null)
    @Composable fun TopBar(title: String, onMenu: () -> Unit, modifier: Modifier = Modifier,
        actions: @Composable () -> Unit)
    @Composable fun SearchField(value: String, onValueChange: (String) -> Unit,
        modifier: Modifier = Modifier, placeholder: String)
    @Composable fun Page(title: String, onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        fixedHeader: Boolean = false, headerAction: (@Composable () -> Unit)? = null,
        onMenu: (() -> Unit)? = null,
        content: @Composable ColumnScope.() -> Unit)
    @Composable fun SettingsCategories(labels: List<String>, initialPage: Int, keys: List<String> = labels,
        content: @Composable (Int) -> Unit)
    @Composable fun Preview(onDismiss: () -> Unit, content: @Composable () -> Unit)
    @Composable fun Device(caps: com.abrah.nightmare.DeviceProbe.Caps, load: ShellLoad?,
        onDismiss: () -> Unit, capabilities: @Composable () -> Unit)
    @Composable fun Sheet(onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        onMenu: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit)
    @Composable fun AlertDialog(
        onDismissRequest: () -> Unit,
        confirmButton: @Composable () -> Unit,
        dismissButton: (@Composable () -> Unit)? = null,
        title: (@Composable () -> Unit)? = null,
        text: (@Composable () -> Unit)? = null,
    ) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = title,
            text = text,
        )
    }
}

/** 回到原工作台，仅关闭管理目的地和设备弹层，不新建流程或改变任务。 */
fun openImageGenerationHome(vm: com.abrah.nightmare.HarnessViewModel) {
    vm.setDeviceInfoVisible(false)
    vm.closeLibrary()
    vm.setCanvasVisible(true)
}

object ImageGenerationDesign {
    // 上游独立组件测试/预览可不安装宿主；产品 Activity 在进入时强制检查。
    var chrome: ImageGenerationChrome? = null
        private set
    fun install(chrome: ImageGenerationChrome) { this.chrome = chrome }
    fun requireChrome(): ImageGenerationChrome = checkNotNull(chrome) { "Image generation host design is not installed" }
}

/** 统一弹窗入口：优先使用 Kiyori 28dp M3 对话框，上游无宿主单测时回退标准 AlertDialog。 */
@Composable
fun NightmareAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: androidx.compose.ui.window.DialogProperties = androidx.compose.ui.window.DialogProperties(),
) {
    val host = ImageGenerationDesign.chrome
    if (host != null && icon == null && modifier == Modifier && properties == androidx.compose.ui.window.DialogProperties()) {
        host.AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = title,
            text = text,
        )
    } else {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            icon = icon,
            title = title,
            text = text,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
            properties = properties,
        )
    }
}

/** 明确的外部页面请求必须关闭互斥管理页，不能让旧模型页继续遮住设置。 */
fun applyInitialImageGenerationView(vm: com.abrah.nightmare.HarnessViewModel, destination: String?) {
    when (destination) {
        "settings" -> {
            vm.setDeviceInfoVisible(false)
            vm.closeLibrary()
            vm.setCanvasVisible(false)
        }
        "models" -> {
            vm.setDeviceInfoVisible(false)
            vm.setCanvasVisible(true)
            vm.setModelsVisible(true)
        }
    }
}
