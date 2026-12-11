package com.abrah.nightmare.embedded

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.abrah.nightmare.ui.ShellLoad

/** 模块测试只测原组件/作品窗口；真实宿主设计、分类导航和抽屉由 app 的组件测试覆盖。 */
object ImageGenerationComponentTestChrome : ImageGenerationChrome {
    @Composable override fun Theme(intent: android.content.Intent?, content: @Composable () -> Unit) {
        MaterialTheme(colorScheme = darkColorScheme(), content = content)
    }
    @Composable override fun Drawer(open: Boolean, onClose: () -> Unit, onModels: () -> Unit,
        onFlows: () -> Unit, onResults: () -> Unit, flowName: String, flowDirty: Boolean,
        modelCount: Int?, flowCount: Int?, resultCount: Int?, onSettings: () -> Unit,
        workflows: List<String>, onOpenWorkflow: (String) -> Unit,
        onRenameWorkflow: (String, String) -> Boolean, onDeleteWorkflow: (String) -> Boolean,
        onMoveWorkflow: (String, Int) -> Unit, workflowError: String?, onDismissWorkflowError: () -> Unit,
        validateWorkflowName: (String) -> String?, onHome: () -> Unit, currentView: com.abrah.nightmare.MainView?) {
        check(!open) { "Side drawer belongs to the host component suite" }
    }
    @Composable override fun TopBar(title: String, onMenu: () -> Unit, modifier: Modifier,
        actions: @Composable () -> Unit) {
        Row(modifier.fillMaxWidth()) {
            IconButton(onClick = onMenu, modifier = Modifier.semantics { contentDescription = "Menu" }) { Text("☰") }
            Text(title, Modifier.weight(1f))
            actions()
        }
    }
    @Composable override fun SearchField(value: String, onValueChange: (String) -> Unit,
        modifier: Modifier, placeholder: String) {
        androidx.compose.material3.TextField(value, onValueChange, modifier, placeholder = { Text(placeholder) })
    }
    @Composable override fun Preview(onDismiss: () -> Unit, content: @Composable () -> Unit) {
        Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false), content = content)
    }
    @Composable override fun Page(title: String, onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        fixedHeader: Boolean, headerAction: (@Composable () -> Unit)?, onMenu: (() -> Unit)?,
        content: @Composable ColumnScope.() -> Unit) {
        Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize()) { Text(title); headerAction?.invoke(); content() }
            overlay()
        }
    }
    @Composable override fun Sheet(onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        onMenu: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
        Page("", onDismiss, overlay, content = content)
    }
    @Composable override fun SettingsCategories(labels: List<String>, initialPage: Int, keys: List<String>,
        content: @Composable (Int) -> Unit) { content(initialPage.coerceIn(labels.indices)) }
    @Composable override fun Device(caps: com.abrah.nightmare.DeviceProbe.Caps, load: ShellLoad?,
        onDismiss: () -> Unit, capabilities: @Composable () -> Unit) {
        Page("设备信息", onDismiss, {}) { capabilities() }
    }
}
