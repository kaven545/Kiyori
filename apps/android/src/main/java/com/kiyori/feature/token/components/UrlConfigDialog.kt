package com.kiyori.feature.token.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.token.model.TabConfig
import com.ai.assistance.operit.ui.features.token.model.UrlConfig
import com.kiyori.design.theme.KiyoriToolboxTheme
import com.kiyori.platform.network.isServiceWebsiteUrl
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField

@Composable
fun UrlConfigDialog(currentConfig: UrlConfig, onSave: (UrlConfig) -> Unit, onDismiss: () -> Unit,
    saving: Boolean = false, error: String? = null) {
    var name by remember { mutableStateOf(currentConfig.name) }
    var signInUrl by remember { mutableStateOf(currentConfig.signInUrl) }
    val tabs = remember { mutableStateListOf<TabConfig>().apply {
        repeat(4) { add(currentConfig.tabs.getOrNull(it) ?: TabConfig("", "")) }
    } }
    val prepared = tabs.filter { it.title.isNotBlank() || it.url.isNotBlank() }
    val valid = name.isNotBlank() && isServiceWebsiteUrl(signInUrl) && prepared.isNotEmpty() &&
        prepared.all { it.title.isNotBlank() && isServiceWebsiteUrl(it.url) }
    KiyoriToolboxTheme {
        KiyoriAlertDialog(onDismissRequest = { if (!saving) onDismiss() },
            title = { Text(stringResource(R.string.custom_url_config)) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    KiyoriCompactTextField(name, { name = it }, label = { Text(stringResource(R.string.config_name_label)) }, singleLine = true, enabled = !saving)
                    KiyoriCompactTextField(signInUrl, { signInUrl = it }, label = { Text(stringResource(R.string.signin_url)) },
                        singleLine = true, enabled = !saving, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        isError = signInUrl.isNotBlank() && !isServiceWebsiteUrl(signInUrl))
                    Text("填写 1–4 个栏目；未使用的栏目请同时留空名称和地址。仅支持 HTTP / HTTPS。", style = MaterialTheme.typography.bodySmall)
                    tabs.forEachIndexed { index, tab ->
                        Text(stringResource(R.string.tab_number, index + 1), style = MaterialTheme.typography.titleSmall)
                        KiyoriCompactTextField(tab.title, { tabs[index] = tab.copy(title = it) }, label = { Text(stringResource(R.string.title_label)) }, singleLine = true, enabled = !saving)
                        KiyoriCompactTextField(tab.url, { tabs[index] = tab.copy(url = it) }, label = { Text(stringResource(R.string.url_label)) },
                            singleLine = true, enabled = !saving, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            isError = tab.url.isNotBlank() && !isServiceWebsiteUrl(tab.url))
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = {
                onSave(UrlConfig(name.trim(), signInUrl.trim(), prepared.map { TabConfig(it.title.trim(), it.url.trim()) }))
            }, enabled = valid && !saving) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
