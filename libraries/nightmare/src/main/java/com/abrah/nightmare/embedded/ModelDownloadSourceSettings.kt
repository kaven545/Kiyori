package com.abrah.nightmare.embedded

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.Prefs
import com.abrah.nightmare.R
import java.net.URI
import java.util.Locale

/** 校验下载前缀，保留合法路径；凭据、查询和片段不能参与文件路径拼接。 */
internal fun validatedModelDownloadBase(value: String): String? = runCatching {
    val uri = URI(value.trim())
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    if (scheme !in setOf("https", "http") || uri.host.isNullOrBlank() ||
        uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
        (uri.port != -1 && uri.port !in 1..65535)) return null
    // 只规范 scheme、主机和结尾斜杠；模型下载器仍使用原 Prefs 作为唯一事实。
    URI("$scheme://${uri.rawAuthority.lowercase(Locale.ROOT)}${uri.rawPath.orEmpty()}")
        .toASCIIString().trimEnd('/') + "/"
}.getOrNull()

/** 显式提交自定义源，失焦和返回均不会把未校验草稿写入偏好。 */
@Composable
fun ModelDownloadSourceSettings(base: String, onBase: (String) -> Unit) {
    val isPreset = base == Prefs.HF_ORIGIN || base == Prefs.HF_MIRROR
    var customPicked by rememberSaveable(base) { mutableStateOf(!isPreset) }
    var draft by rememberSaveable(base) { mutableStateOf(if (isPreset) "" else base) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val normalized = validatedModelDownloadBase(draft)
    val invalid = (draft.isNotBlank() || attempted) && normalized == null
    val focus = LocalFocusManager.current
    val save = {
        attempted = true
        if (normalized != null) {
            if (normalized != base) onBase(normalized)
            focus.clearFocus()
        }
    }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.nightmare_download_source), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.kiyori_source_scope), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.selectableGroup()) {
                DownloadSourceOption(stringResource(R.string.nightmare_source_huggingface), Prefs.HF_ORIGIN,
                    !customPicked && base == Prefs.HF_ORIGIN) {
                    customPicked = false; attempted = false; focus.clearFocus(); onBase(Prefs.HF_ORIGIN)
                }
                DownloadSourceOption(stringResource(R.string.nightmare_source_mirror), Prefs.HF_MIRROR,
                    !customPicked && base == Prefs.HF_MIRROR) {
                    customPicked = false; attempted = false; focus.clearFocus(); onBase(Prefs.HF_MIRROR)
                }
                DownloadSourceOption(stringResource(R.string.nightmare_source_custom), null, customPicked) {
                    customPicked = true; attempted = false
                }
            }
            if (customPicked) {
                OutlinedTextField(draft, { draft = it }, singleLine = true,
                    label = { Text(stringResource(R.string.kiyori_source_url)) },
                    placeholder = { Text("https://example.com/") },
                    supportingText = { Text(stringResource(if (invalid) R.string.kiyori_source_invalid else R.string.kiyori_source_hint)) },
                    isError = invalid, shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }), modifier = Modifier.fillMaxWidth())
                Button(onClick = { save() }, enabled = normalized != null && normalized != base,
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.kiyori_source_save))
                }
            }
            Text(stringResource(R.string.kiyori_source_active, base), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (customPicked && normalized != base) Text(stringResource(R.string.kiyori_source_unsaved),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DownloadSourceOption(label: String, detail: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
