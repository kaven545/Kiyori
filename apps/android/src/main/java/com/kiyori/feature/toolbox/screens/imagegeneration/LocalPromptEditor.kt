package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.data.imagegeneration.*
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun LocalPromptEditor(positive: String, onPositive: (String) -> Unit, negative: String? = null,
    onNegative: (String) -> Unit = {}, enabled: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { LocalPromptLibraryStore(context) }
    var library by remember { mutableStateOf<LocalPromptLibrary?>(null) }
    var open by rememberSaveable { mutableStateOf(false) }
    var useNegative by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<LocalPromptTag?>(null) }
    var presetName by rememberSaveable { mutableStateOf("") }
    var savingPreset by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try { library = withContext(Dispatchers.IO) { store.load() } }
        catch (failure: Exception) { error = localImageFailure(failure) }
    }
    fun update(next: LocalPromptLibrary) { scope.launch {
        busy = true
        try { withContext(Dispatchers.IO) { store.save(next) }; library = next; error = null }
        catch (failure: Exception) { error = localImageFailure(failure) }
        finally { busy = false }
    } }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && library != null) scope.launch {
            busy = true
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri).use { input -> requireNotNull(input).readNBytes(4 * 1024 * 1024 + 1) }
                    require(text.size <= 4 * 1024 * 1024) { "ANIMA_LOCAL_TAGS_INVALID" }
                    LocalPromptLibraryStore.parse(text.toString(Charsets.UTF_8))
                }
                val current = requireNotNull(library)
                val keys = parsed.map { it.category to it.english }.toSet()
                val next = current.copy(tags = current.tags.filterNot { it.category to it.english in keys } + parsed)
                withContext(Dispatchers.IO) { store.save(next) }; library = next
            } catch (failure: Exception) { error = localImageFailure(failure) }
            finally { busy = false }
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("提示词", style = MaterialTheme.typography.titleMedium)
                TextButton(enabled = enabled && library != null, onClick = { open = true }) { Text("标签库") }
            }
            KiyoriCompactTextField(positive, onPositive, label = { Text("画面描述") }, modifier = Modifier.fillMaxWidth(),
                enabled = enabled, minLines = 3, maxLines = 8, placeholder = { Text("人物、场景、光线、画风…") })
            PromptChips(positive, library?.tags.orEmpty(), enabled, onPositive)
            if (negative != null) {
                KiyoriCompactTextField(negative, onNegative, label = { Text("负面提示词") }, modifier = Modifier.fillMaxWidth(),
                    enabled = enabled, minLines = 2, maxLines = 5, placeholder = { Text("不希望出现的内容") })
                PromptChips(negative, library?.tags.orEmpty(), enabled, onNegative)
            } else Text("此 Anima 执行档固定 CFG=1，不使用负面提示词。", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = enabled && positive.isNotBlank() && library != null && !busy, onClick = { savingPreset = true }) { Text("收藏提示词") }
                TextButton(enabled = enabled && library != null, onClick = { open = true }) { Text("${library?.presets?.size ?: 0} 个收藏 · ${library?.tags?.size ?: 0} 个标签") }
            }
            Text("点击标签加权，点减号逐级减权或移除。直接编辑保留原文；括号组和显式权重不会被拆散。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val current = library
        Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("提示词库", style = MaterialTheme.typography.titleLarge)
            if (negative != null) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("加入正面", "加入负面").forEachIndexed { i, label -> SegmentedButton(selected = useNegative == (i == 1),
                    onClick = { useNegative = i == 1 }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) } }
            }
            KiyoriCompactTextField(query, { query = it }, label = { Text("搜索中文 / 英文标签") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row {
                TextButton(enabled = !busy && current != null, onClick = { import.launch(arrayOf("text/*", "application/octet-stream")) }) { Text("导入词库") }
                if (category.isNotEmpty()) TextButton(onClick = { category = category.substringBeforeLast('/', "") }) { Text("返回上级") }
                TextButton(onClick = { category = ""; query = "" }) { Text("全部") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (query.isBlank() && category.isEmpty() && current != null) {
                    items(current.presets, key = { "preset:${it.name}" }) { preset ->
                        OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                            Text(preset.name, style = MaterialTheme.typography.titleSmall)
                            Text(preset.positive, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                            Row {
                                TextButton(onClick = { onPositive(preset.positive); if (negative != null) onNegative(preset.negative); open = false }) { Text("套用收藏") }
                                TextButton(enabled = !busy, onClick = { update(current.copy(presets = current.presets.filterNot { it.name == preset.name })) }) { Text("移除收藏") }
                            }
                        } }
                    }
                }
                val prefix = if (category.isEmpty()) "" else "$category/"
                if (query.isBlank()) {
                    val children = current?.tags.orEmpty().mapNotNull { tag ->
                        if (!tag.category.startsWith(prefix)) null else tag.category.removePrefix(prefix).takeIf { it.isNotEmpty() }?.substringBefore('/')
                    }.distinct().sorted()
                    items(children, key = { "category:$prefix$it" }) { child ->
                        OutlinedButton(onClick = { category = prefix + child }, modifier = Modifier.fillMaxWidth()) { Text("$child  ›") }
                    }
                }
                val shown = current?.tags.orEmpty().filter { tag ->
                    if (query.isNotBlank()) tag.chinese.contains(query, true) || tag.english.contains(query, true)
                    else tag.category == category
                }.sortedBy { it.english }
                items(shown, key = { "${it.category}|${it.english}" }) { tag ->
                    val field = if (useNegative && negative != null) negative else positive
                    val selected = PromptTokens.parse(field).any { it.en == tag.english }
                    ListItem(headlineContent = { Text(tag.chinese.ifEmpty { tag.english }) }, supportingContent = { Text("${tag.english} · ${tag.category}") },
                        leadingContent = { Checkbox(selected, enabled = enabled, onCheckedChange = { checked ->
                            val tokens = PromptTokens.parse(field)
                            val next = if (checked) PromptTokens.add(tokens, tag.english, tag.chinese) else tokens.filterNot { it.en == tag.english }
                            if (useNegative && negative != null) onNegative(PromptTokens.join(next)) else onPositive(PromptTokens.join(next))
                        }) }, trailingContent = { TextButton(enabled = !busy, onClick = { pendingDelete = tag }) { Text("删除") } })
                }
            }
        }
    }
    pendingDelete?.let { tag -> AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("删除标签？") }, text = { Text("${tag.chinese} · ${tag.english}\n当前描述和已保存作品保留。") },
        confirmButton = { TextButton(onClick = { library?.let { update(it.copy(tags = it.tags - tag)) }; pendingDelete = null }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }) }
    if (savingPreset) AlertDialog(onDismissRequest = { savingPreset = false }, title = { Text("收藏提示词") },
        text = { KiyoriCompactTextField(presetName, { presetName = it.take(80) }, label = { Text("收藏名称 · 同名替换") }, singleLine = true) },
        confirmButton = { TextButton(enabled = presetName.isNotBlank() && !busy, onClick = {
            library?.let { current -> update(current.copy(presets = current.presets.filterNot { it.name == presetName.trim() } +
                LocalPromptPreset(presetName.trim(), positive, negative.orEmpty()))) }; savingPreset = false
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { savingPreset = false }) { Text("取消") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptChips(text: String, tags: List<LocalPromptTag>, enabled: Boolean, onChange: (String) -> Unit) {
    val translations = remember(tags) { tags.associate { it.english to it.chinese } }
    val tokens = remember(text, translations) { PromptTokens.parse(text, translations::get) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tokens.take(40).forEach { token ->
            InputChip(selected = token.weight > 0, enabled = enabled,
                onClick = { onChange(PromptTokens.join(PromptTokens.increaseWeight(tokens, token.id))) },
                label = { Column { Text(PromptTokens.render(token), maxLines = 2); if (token.zh.isNotEmpty()) Text(token.zh, style = MaterialTheme.typography.labelSmall) } },
                trailingIcon = { TextButton(enabled = enabled, contentPadding = PaddingValues(0.dp), modifier = Modifier.sizeIn(minWidth = 32.dp, minHeight = 32.dp), onClick = {
                    onChange(PromptTokens.join(if (token.weight > 0) PromptTokens.decreaseWeight(tokens, token.id) else PromptTokens.remove(tokens, token.id)))
                }) { Text("−") } })
        }
    }
    if (tokens.size > 40) Text("另有 ${tokens.size - 40} 个标签，请在描述框中编辑。", style = MaterialTheme.typography.bodySmall)
}
