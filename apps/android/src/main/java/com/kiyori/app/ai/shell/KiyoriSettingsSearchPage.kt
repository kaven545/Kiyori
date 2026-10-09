package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSearchTopBar

@Composable
internal fun KiyoriSettingsSearchPage(onBack: () -> Unit, onOpen: (KiyoriSettingsSearchTarget) -> Unit) {
    val context = LocalContext.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val entries = remember(context, configuration) { buildKiyoriSettingsSearchCatalog(context::getString) }
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(entries, query) { searchKiyoriSettings(entries, query) }
    val requester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { requester.requestFocus() }
    KiyoriBrowserTheme {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
            KiyoriSearchTopBar(
                leading = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回设置") } },
                trailing = { IconButton(onClick = { focus.clearFocus() }) { Icon(Icons.Outlined.Search, "搜索设置") } },
            ) {
                KiyoriSearchField(query, { query = it }, Modifier.weight(1f).focusRequester(requester)
                    .semantics { contentDescription = "搜索设置名称或关键词" },
                    placeholder = { Text("搜索设置名称或关键词") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = ""; requester.requestFocus() }, Modifier.size(30.dp)) {
                            Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(18.dp))
                        }
                    })
            }
            if (query.isBlank()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("快速找到设置", style = MaterialTheme.typography.titleMedium)
                    Text("输入设置名称或关键词，例如主题、代理、API Key。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf("主题", "网络代理", "模型", "下载", "权限管理").forEach { term ->
                        Text(term, Modifier.fillMaxWidth().clickable { query = term; focus.clearFocus() }.padding(vertical = 12.dp))
                    }
                }
            } else if (results.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("未找到相关设置\n试试其他名称或关键词", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text("${results.size} 项相关设置", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(results, key = { it.id }) { entry ->
                        Column(Modifier.fillMaxWidth().clickable { focus.clearFocus(); onOpen(entry.target) }.padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.titleSmall)
                            Text(entry.path, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(entry.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}
