package com.kiyori.feature.token.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.token.model.TabConfig
import com.ai.assistance.operit.ui.features.token.model.UrlConfig
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriToolboxTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.network.isServiceWebsiteUrl
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton

@Composable
fun UrlConfigDialog(
    currentConfig: UrlConfig,
    onSave: (UrlConfig) -> Unit,
    onDismiss: () -> Unit,
    saving: Boolean = false,
    error: String? = null,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    var name by remember { mutableStateOf(currentConfig.name) }
    var signInUrl by remember { mutableStateOf(currentConfig.signInUrl) }
    val tabs = remember {
        mutableStateListOf<TabConfig>().apply {
            repeat(4) { add(currentConfig.tabs.getOrNull(it) ?: TabConfig("", "")) }
        }
    }
    val prepared = tabs.filter { it.title.isNotBlank() || it.url.isNotBlank() }
    val valid = name.isNotBlank() && isServiceWebsiteUrl(signInUrl) && prepared.isNotEmpty() &&
        prepared.all { it.title.isNotBlank() && isServiceWebsiteUrl(it.url) }
    KiyoriToolboxTheme {
        val surfaces = kiyoriSurfaceColors()
        KiyoriAlertDialog(
            onDismissRequest = { if (!saving) onDismiss() },
            containerColor = surfaces.popup,
            properties = DialogProperties(
                dismissOnBackPress = !saving,
                dismissOnClickOutside = !saving,
            ),
            modifier = Modifier.imePadding(),
            title = {
                Text(
                    text = stringResource(R.string.custom_url_config),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AnimatedVisibility(
                        visible = saving,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    KiyoriCompactTextField(
                        name,
                        { name = it },
                        label = { Text(stringResource(R.string.config_name_label)) },
                        singleLine = true,
                        enabled = !saving,
                    )
                    KiyoriCompactTextField(
                        signInUrl,
                        { signInUrl = it },
                        label = { Text(stringResource(R.string.signin_url)) },
                        singleLine = true,
                        enabled = !saving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        isError = signInUrl.isNotBlank() && !isServiceWebsiteUrl(signInUrl),
                    )
                    Text(
                        "快捷栏目（1–4 项，仅支持 HTTP/HTTPS）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    tabs.forEachIndexed { index, tab ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = KiyoriUiShapes.control,
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        stringResource(R.string.tab_number, index + 1),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (tab.title.isNotBlank() || tab.url.isNotBlank()) {
                                        IconButton(
                                            onClick = { tabs[index] = TabConfig("", "") },
                                            enabled = !saving,
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Clear, "清空栏目", Modifier.size(18.dp))
                                        }
                                    }
                                }
                                KiyoriCompactTextField(
                                    tab.title,
                                    { tabs[index] = tab.copy(title = it) },
                                    label = { Text(stringResource(R.string.title_label)) },
                                    singleLine = true,
                                    enabled = !saving,
                                )
                                KiyoriCompactTextField(
                                    tab.url,
                                    { tabs[index] = tab.copy(url = it) },
                                    label = { Text(stringResource(R.string.url_label)) },
                                    singleLine = true,
                                    enabled = !saving,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    isError = tab.url.isNotBlank() && !isServiceWebsiteUrl(tab.url),
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = error != null,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        error?.let { message ->
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.save),
                    onClick = {
                        onSave(
                            UrlConfig(
                                name.trim(),
                                signInUrl.trim(),
                                prepared.map { TabConfig(it.title.trim(), it.url.trim()) },
                            ),
                        )
                    },
                    enabled = valid,
                    busy = saving,
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    enabled = !saving,
                )
            },
        )
    }
}
