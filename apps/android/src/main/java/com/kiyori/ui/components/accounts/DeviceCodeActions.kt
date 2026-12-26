package com.kiyori.ui.components.accounts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes

/** GitHub 和 Codex 都由官方页面接收设备码，WebView 只收到公开网址，不拼接或注入验证码。 */
@Composable
internal fun DeviceCodeActions(
    code: String,
    site: AccountSite,
    validity: String,
    enabled: Boolean,
    onOpen: (String) -> Unit,
) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    var picking by remember(code) { mutableStateOf(false) }
    var problem by remember(code) { mutableStateOf<String?>(null) }
    fun copy(): Boolean {
        copied = context.copyLoginSecret("设备验证码", code)
        problem = if (copied) null else "无法复制，请手动选择验证码"
        return copied
    }
    fun open(block: () -> Unit) {
        problem = try {
            block()
            null
        } catch (_: RuntimeException) { "无法打开浏览器，请手动访问 ${site.url} 并输入验证码" }
    }
    Surface(
        Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SelectionContainer {
                Text(code, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold)
            }
            Text(validity, style = MaterialTheme.typography.bodySmall)
        }
    }
    Button(
        onClick = { if (copy()) open { onOpen(site.url) } },
        enabled = enabled, shape = KiyoriUiShapes.control, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text("复制验证码并打开授权页") }
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton({ copy() }, enabled = enabled) { Text(if (copied) "验证码已复制" else "只复制验证码") }
        TextButton({ open { onOpen(site.url) } }, enabled = enabled) { Text("打开授权页") }
        TextButton({ picking = true }, enabled = enabled) { Text("其他浏览器") }
    }
    problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    if (picking && enabled) LoginBrowserPicker(
        onDismiss = { picking = false },
        onSelect = { browser ->
            picking = false
            open { context.startActivity(browser.intent(site.url)) }
        },
    )
}
