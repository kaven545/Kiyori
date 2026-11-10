package com.kiyori.feature.toolbox.screens.imagegeneration

import com.kiyori.platform.storage.readAtMostBytes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
    var negativeExpanded by rememberSaveable { mutableStateOf(true) }
    var negativeTagsExpanded by rememberSaveable { mutableStateOf(false) }
    var actions by remember { mutableStateOf(false) }
    LaunchedEffect(negative?.isNotBlank()) { if (negative?.isNotBlank() == true) negativeExpanded = true }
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
                    val text = context.contentResolver.openInputStream(uri).use { input -> requireNotNull(input).readAtMostBytes(4 * 1024 * 1024 + 1) }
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
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("提示词", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(enabled = enabled && library != null, onClick = { open = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                    Icon(Icons.Outlined.Sell, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("标签库")
                }
                Box {
                    IconButton(enabled = enabled, onClick = { actions = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreVert, "提示词操作", Modifier.size(18.dp)) }
                    DropdownMenu(actions, { actions = false }) {
                        if (negative != null) DropdownMenuItem(text = { Text("负面提示词") }, onClick = { negativeExpanded = !negativeExpanded; actions = false })
                        if (negative != null) DropdownMenuItem(text = { Text(if (negativeTagsExpanded) "隐藏负面标签" else "显示负面标签") },
                            onClick = { negativeExpanded = true; negativeTagsExpanded = !negativeTagsExpanded; actions = false })
                        DropdownMenuItem(text = { Text("收藏") }, enabled = positive.isNotBlank() && library != null && !busy,
                            onClick = { savingPreset = true; actions = false })
                        DropdownMenuItem(text = { Text("收藏夹 ${library?.presets?.size ?: 0}") }, enabled = library != null,
                            onClick = { open = true; actions = false })
                    }
                }
            }
            KiyoriCompactTextField(positive, onPositive, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "画面描述" },
                shape = MaterialTheme.shapes.medium, enabled = enabled, minLines = 4, maxLines = 6, placeholder = { Text("人物、场景、光线、画风…") })
            PromptChips(positive, library?.tags.orEmpty(), enabled, onPositive)
            if (negative != null) {
                Text("负面提示词", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp).heightIn(min = 48.dp)
                        .clickable(enabled = enabled, role = Role.Button) { negativeExpanded = !negativeExpanded }
                        .wrapContentHeight()
                        .semantics {
                            if (enabled) customActions = listOf(CustomAccessibilityAction(if (negativeTagsExpanded) "隐藏负面标签" else "显示负面标签") {
                                negativeExpanded = true; negativeTagsExpanded = !negativeTagsExpanded; true
                            })
                        })
                if (negativeExpanded) {
                KiyoriCompactTextField(negative, onNegative, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "负面提示词" },
                    shape = MaterialTheme.shapes.small, enabled = enabled, minLines = 1, maxLines = 3, placeholder = { Text("不希望出现的内容") },
                    trailingIcon = { IconButton(enabled = enabled, onClick = { onNegative(""); negativeExpanded = false }) { Icon(Icons.Outlined.Close, "清除负面提示词", Modifier.size(18.dp)) } })
                // 默认紧凑输入；通过菜单或读屏动作展开后，仍复用原标签权重/移除操作。
                if (negativeTagsExpanded) PromptChips(negative, library?.tags.orEmpty(), enabled, onNegative)
                }
            } else Text("此 Anima 执行档固定 CFG=1，不使用负面提示词。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    if (open) com.kiyori.ui.components.KiyoriModalBottomDrawer(onDismissRequest = { open = false }) { dismissDrawer ->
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
                                TextButton(onClick = { onPositive(preset.positive); if (negative != null) onNegative(preset.negative); dismissDrawer() }) { Text("套用收藏") }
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
internal fun PromptChips(text: String, tags: List<LocalPromptTag>, enabled: Boolean, onChange: (String) -> Unit) {
    val translations = remember(tags) { tags.associate { it.english to it.chinese } }
    val tokens = remember(text, translations) { PromptTokens.parse(text, translations::get) }
    var editing by remember { mutableStateOf<String?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tokens.take(40).forEach { token -> key(token.en) {
            val decrease = { onChange(PromptTokens.join(PromptTokens.decreaseWeight(tokens, token.id))) }
            val remove = { onChange(PromptTokens.join(PromptTokens.remove(tokens, token.id))) }
            // 胶囊保持紧凑视觉，独立48dp触控区保留权重/移除操作，避免缩小文字后难以点击。
            Box(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                .combinedClickable(enabled = enabled, role = Role.Button,
                    onClickLabel = "增加标签权重", onClick = { onChange(PromptTokens.join(PromptTokens.increaseWeight(tokens, token.id))) },
                    onLongClickLabel = "编辑标签权重或移除", onLongClick = { editing = token.en })
                .semantics {
                    contentDescription = "${token.zh.ifBlank { token.en }}，${token.en}，权重 ${token.weight}"
                    if (enabled) customActions = listOf(
                        CustomAccessibilityAction("减小权重") { decrease(); true },
                        CustomAccessibilityAction("移除标签") { remove(); true })
                }, contentAlignment = Alignment.Center) {
                Surface(shape = CircleShape,
                    color = if (token.weight > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                    border = null) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(token.zh.ifBlank { token.en }, style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.widthIn(max = 180.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (token.weight > 0) Text("+${token.weight}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                DropdownMenu(expanded = editing == token.en && enabled, onDismissRequest = { editing = null }) {
                    Text(token.en, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 240.dp), style = MaterialTheme.typography.bodySmall)
                    DropdownMenuItem(text = { Text("增加权重 · ${token.weight}/${PromptTokens.MAX_WEIGHT}") }, enabled = token.weight < PromptTokens.MAX_WEIGHT,
                        onClick = { onChange(PromptTokens.join(PromptTokens.increaseWeight(tokens, token.id))); editing = null })
                    DropdownMenuItem(text = { Text("减小权重") }, enabled = token.weight > 0, onClick = { decrease(); editing = null })
                    DropdownMenuItem(text = { Text("移除标签") }, onClick = { remove(); editing = null })
                }
            }
        } }
    }
    if (tokens.size > 40) Text("另有 ${tokens.size - 40} 个标签，请在描述框中编辑。", style = MaterialTheme.typography.bodySmall)
}
