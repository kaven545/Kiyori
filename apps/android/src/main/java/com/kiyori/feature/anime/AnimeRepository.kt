package com.kiyori.feature.anime

import android.content.Context
import android.util.AtomicFile
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** 让 AtomicFile 恢复中断写入的 .bak；仅真正不存在时才视为空资料。 */
internal fun readAnimeAtomicFile(file: AtomicFile): ByteArray? = try {
    file.openRead().use { it.readBytes() }
} catch(e: FileNotFoundException) {
    if(file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
    null
}

internal data class AnimeLibraryState(
    val rules: List<AnimeRule> = emptyList(), val disabled: Set<String> = emptySet(),
    val library: List<AnimeLibraryEntry> = emptyList(), val history: List<AnimeHistoryEntry> = emptyList(),
    val repository: String = KAZUMI_RULE_REPOSITORY, val loading: Boolean = true, val error: String? = null,
    val ruleUpdated: Map<String,Long> = emptyMap(),val deletedRules: Map<String,Long> = emptyMap(),
    val deletedCollections: Map<Long,Long> = emptyMap(),val deletedHistory: Map<String,Long> = emptyMap(),
    val searches: Map<String,Long> = emptyMap(),val deletedSearches: Map<String,Long> = emptyMap(),
    val privateMode: Boolean = false,
    val downloads: Map<String,AnimeHistoryEntry> = emptyMap(),
    val aliases: Map<Long,AnimeAliasEntry> = emptyMap(),
    val collectionPreferences: AnimeCollectionPreferences = AnimeCollectionPreferences(),
    val bangumiAccess: AnimeBangumiAccess = AnimeBangumiAccess.MIRROR,
    val rulesMirror: AnimeRulesMirror = AnimeRulesMirror.GH_PROXY,
)

/** 番剧事实唯一 owner；先原子落盘再发布，不保存 Cookie、播放签名地址或 WebSession。 */
internal class AnimeRepository internal constructor(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val file = AtomicFile(File(context.filesDir,"anime/library.json"))
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutable = MutableStateFlow(AnimeLibraryState())
    val state = mutable.asStateFlow()
    val collectionChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val backupChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val ready = scope.async {
        try {
            val current = readAnimeAtomicFile(file)?.let { decode(it.toString(Charsets.UTF_8)) }
                ?: AnimeLibraryState(loading = false)
            val next = withBundledAnimeRules(current,readBundledAnimeRules(context.assets))
            // 初始化也先落盘后发布；不覆盖已有同名规则或删除标记。
            if(next != current || !file.baseFile.exists()) persist(next)
            mutable.value = next
        } catch(e: CancellationException) {
            throw e
        } catch(e: Exception) {
            KiyoriLogger.e("AnimeRepository", "读取番剧资料失败", e)
            mutable.value = mutable.value.copy(loading = false,error = "番剧资料读取失败，原文件已保留；请导出并检查后恢复")
        }
    }
    private fun persist(state: AnimeLibraryState) {
        val bytes = encode(state,includeLocalSettings = true).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16*1024*1024) { "番剧资料超过 16 MB 限制，请移除不需要的规则或历史" }
        file.baseFile.parentFile?.mkdirs()
        val stream = file.startWrite()
        try { stream.write(bytes); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
    suspend fun update(fromSync: Boolean = false,change: (AnimeLibraryState) -> AnimeLibraryState) {
        ready.await()
        mutex.withLock {
            check(mutable.value.error == null) { mutable.value.error.orEmpty() }
            val next = change(mutable.value)
            // 一旦开始提交，就必须把已落盘事实发布给唯一 owner；跨 dispatcher 返回时的
            // prompt cancellation 不能留下旧内存状态，否则下一次修改会覆盖刚保存的资料。
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable + ioDispatcher) {
                persist(next)
                val collectionChanged = mutable.value.library != next.library
                val backupChanged = mutable.value.rules != next.rules || mutable.value.disabled != next.disabled || mutable.value.ruleUpdated != next.ruleUpdated ||
                    mutable.value.library != next.library || mutable.value.history != next.history || mutable.value.searches != next.searches || mutable.value.aliases != next.aliases ||
                    mutable.value.deletedCollections != next.deletedCollections || mutable.value.deletedHistory != next.deletedHistory ||
                    mutable.value.deletedRules != next.deletedRules || mutable.value.deletedSearches != next.deletedSearches || mutable.value.repository != next.repository
                mutable.value = next
                if(collectionChanged && !fromSync) collectionChanges.tryEmit(Unit)
                if(backupChanged && !fromSync) backupChanges.tryEmit(Unit)
            }
        }
    }
    suspend fun importRules(input: String): AnimeRuleImport {
        val parsed = withContext(Dispatchers.Default) { importAnimeRules(input) }
        if(parsed.rules.isNotEmpty()) update { s ->
            val rules = s.rules.associateByTo(linkedMapOf()) { it.key }
            parsed.rules.forEach { rules[it.key] = it }
            require(rules.size <= 500) { "规则数量超过 500 条限制" }
            val now = System.currentTimeMillis()
            s.copy(rules = rules.values.toList(),ruleUpdated = s.ruleUpdated + parsed.rules.associate { it.key to now })
        }
        return parsed
    }
    suspend fun toggleRule(rule: AnimeRule,enabled: Boolean) = update {
        it.copy(disabled = if(enabled) it.disabled - rule.key else it.disabled + rule.key,ruleUpdated = it.ruleUpdated + (rule.key to System.currentTimeMillis()))
    }
    suspend fun deleteRule(rule: AnimeRule) = update { it.copy(rules = it.rules.filter { r -> r.key != rule.key },disabled = it.disabled - rule.key,
        deletedRules = it.deletedRules + (rule.key to System.currentTimeMillis())) }
    suspend fun removeDeprecatedRules(): Int {
        var removed = 0
        update { s ->
            val targets = s.rules.filter { it.isDeprecated }.map { it.key }.toSet()
            removed = targets.size
            if (targets.isEmpty()) s
            else {
                val now = System.currentTimeMillis()
                s.copy(
                    rules = s.rules.filterNot { it.key in targets },
                    disabled = s.disabled - targets,
                    deletedRules = s.deletedRules + targets.associateWith { now },
                )
            }
        }
        return removed
    }
    suspend fun collect(subject: AnimeSubject,status: String) = update { s ->
        require(status in listOf("取消追番","在看","想看","看过","搁置","抛弃"))
        val now = System.currentTimeMillis()
        s.copy(library = s.library.filter { it.subject.id != subject.id } +
            if(status == "取消追番") emptyList() else listOf(AnimeLibraryEntry(subject,status,now,s.library.firstOrNull { it.subject.id == subject.id }?.review)),
            deletedCollections = if(status == "取消追番") s.deletedCollections + (subject.id to now) else s.deletedCollections)
    }
    suspend fun history(entry: AnimeHistoryEntry) = update { s ->
        if(s.privateMode) s else s.copy(history = (listOf(entry.copy(updated = System.currentTimeMillis())) + s.history.filter { it.identity != entry.identity }).take(2000))
    }
    suspend fun saveReview(subject: AnimeSubject,status: String,review: AnimeReview) = update { s ->
        require(status in bangumiCollectionTypes)
        s.copy(library = s.library.filter { it.subject.id != subject.id } + AnimeLibraryEntry(subject,status,System.currentTimeMillis(),review))
    }
    suspend fun rememberSearch(keyword: String) = update { s ->
        val value = keyword.trim()
        require(value.length <= 200) { "搜索词不能超过 200 字符" }
        if(s.privateMode || value.isBlank()) s else s.copy(searches = (s.searches + (value to System.currentTimeMillis()))
            .entries.sortedByDescending { it.value }.take(10).associate { it.toPair() })
    }
    suspend fun removeSearches(values: Set<String>) = update { s ->
        s.copy(searches = s.searches - values,deletedSearches = s.deletedSearches + values.associateWith { System.currentTimeMillis() })
    }
    suspend fun removeHistories(ids: Set<Long>) = update { s ->
        s.copy(history = s.history.filter { it.subject.id !in ids },deletedHistory = s.deletedHistory +
            s.history.filter { it.subject.id in ids }.associate { it.identity to System.currentTimeMillis() })
    }
    suspend fun removeHistory(id: Long) = update { s -> s.copy(history = s.history.filter { h -> h.subject.id != id },
        deletedHistory = s.deletedHistory + s.history.filter { it.subject.id == id }.associate { it.identity to System.currentTimeMillis() }) }
    suspend fun associateDownload(taskId: String,entry: AnimeHistoryEntry) = update { s -> s.copy(downloads = s.downloads + (taskId to entry)) }
    suspend fun removeDownload(taskId: String) = update { s -> s.copy(downloads = s.downloads - taskId) }
    suspend fun removeDownloads(taskIds: Set<String>) = update { s -> s.copy(downloads = s.downloads - taskIds) }
    suspend fun saveAliases(subject: AnimeSubject,values: List<String>) = update { s ->
        val entry = AnimeAliasEntry(values.map(String::trim).filter(String::isNotBlank).distinct(),System.currentTimeMillis())
        s.copy(aliases = s.aliases + (subject.id to entry))
    }
    suspend fun collectMany(subjects: List<AnimeSubject>,status: String) = update { s ->
        require(status in collectionFilters.drop(1) + "取消追番")
        val ids = subjects.map { it.id }.toSet(); val now = System.currentTimeMillis()
        s.copy(library = s.library.filter { it.subject.id !in ids } + if(status == "取消追番") emptyList() else subjects.distinctBy { it.id }.map { subject ->
            AnimeLibraryEntry(subject,status,now,s.library.firstOrNull { it.subject.id == subject.id }?.review)
        },deletedCollections = if(status == "取消追番") s.deletedCollections + ids.associateWith { now } else s.deletedCollections)
    }
    suspend fun backup(): String {
        ready.await()
        check(state.value.error == null) { state.value.error.orEmpty() }
        return withContext(Dispatchers.Default) { encode(state.value) }
    }
    suspend fun restore(raw: String) {
        val incoming = withContext(Dispatchers.Default) { decode(raw) }
        update(fromSync = true) { current -> mergeAnimeLibraries(current,incoming) }
    }
    companion object {
        @Volatile private var instance: AnimeRepository? = null
        fun getInstance(context: Context): AnimeRepository = instance ?: synchronized(this) {
            instance ?: AnimeRepository(context.applicationContext).also { instance = it }
        }
        fun encode(s: AnimeLibraryState,includeLocalSettings: Boolean = false) = JSONObject().put("schema",1)
            .put("rules",JSONArray(s.rules.map { it.json })).put("disabled",JSONArray(s.disabled.toList()))
            .put("library",JSONArray(s.library.map { it.json() })).put("history",JSONArray(s.history.map { it.json() }))
            .put("repository",s.repository).put("ruleUpdated",JSONObject(s.ruleUpdated)).put("deletedRules",JSONObject(s.deletedRules))
            .put("deletedCollections",JSONObject(s.deletedCollections.mapKeys { it.key.toString() })).put("deletedHistory",JSONObject(s.deletedHistory))
            .put("searches",JSONObject(s.searches)).put("deletedSearches",JSONObject(s.deletedSearches))
            .put("aliases",JSONObject(s.aliases.mapKeys { it.key.toString() }.mapValues { it.value.json() }))
            .apply { if(includeLocalSettings) {
                put("privateMode",s.privateMode)
                put("downloads",JSONObject(s.downloads.mapValues { it.value.json() }))
                put("collectionPreferences",s.collectionPreferences.json())
                put("bangumiAccess",s.bangumiAccess.id)
                put("rulesMirror",s.rulesMirror.id)
            } }.toString(2)
        fun decode(raw: String): AnimeLibraryState {
            require(raw.toByteArray(Charsets.UTF_8).size <= 16*1024*1024) { "备份超过 16 MB" }
            val j = JSONObject(raw)
            require(j.getInt("schema") == 1) { "不支持的番剧备份版本" }
            val rules = j.getJSONArray("rules").animeObjects().map(AnimeRule::parse)
            require(rules.size <= 500) { "规则数量超过限制" }
            require(rules.map { it.key }.distinct().size == rules.size) { "备份包含重复规则名称" }
            val library = j.getJSONArray("library").animeObjects().map {
                val status = it.getString("status")
                require(status in listOf("在看","想看","看过","搁置","抛弃"))
                AnimeLibraryEntry(AnimeSubject.parse(it.getJSONObject("subject")),status,it.getLong("updated"),it.optJSONObject("review")?.let(AnimeReview::parse))
            }
            val disabled = j.optJSONArray("disabled")
            fun timestamps(field: String): Map<String,Long> {
                val values = j.optJSONObject(field) ?: return emptyMap()
                return values.keys().asSequence().associateWith { key -> values.getLong(key).also { require(it >= 0) } }
            }
            return AnimeLibraryState(rules, if(disabled == null) emptySet() else (0 until disabled.length()).map { disabled.getString(it) }.toSet(),
                library, j.getJSONArray("history").animeObjects().map(AnimeHistoryEntry::parse),
                normalizedRepository(j.optString("repository",KAZUMI_RULE_REPOSITORY)),loading = false,
                ruleUpdated = timestamps("ruleUpdated"),deletedRules = timestamps("deletedRules"),
                deletedCollections = timestamps("deletedCollections").mapKeys { it.key.toLong() },deletedHistory = timestamps("deletedHistory"),
                searches = timestamps("searches").also { values -> require(values.keys.all { it.isNotBlank() && it.length <= 200 }) },
                deletedSearches = timestamps("deletedSearches"),privateMode = j.optBoolean("privateMode"),
                downloads = j.optJSONObject("downloads")?.let { values -> values.keys().asSequence().associateWith { AnimeHistoryEntry.parse(values.getJSONObject(it)) } }.orEmpty(),
                aliases = j.optJSONObject("aliases")?.let { values -> values.keys().asSequence().associate { key -> key.toLong().also { require(it > 0) } to AnimeAliasEntry.parse(values.getJSONObject(key)) } }.orEmpty(),
                collectionPreferences = j.optJSONObject("collectionPreferences")?.let(AnimeCollectionPreferences::parse) ?: AnimeCollectionPreferences(),
                bangumiAccess = AnimeBangumiAccess.fromId(j.optString("bangumiAccess", AnimeBangumiAccess.MIRROR.id)),
                rulesMirror = AnimeRulesMirror.fromId(j.optString("rulesMirror", AnimeRulesMirror.GH_PROXY.id)))
        }
    }
}
internal fun mergeAnimeLibraries(local: AnimeLibraryState,remote: AnimeLibraryState): AnimeLibraryState {
    fun <K> timestamps(a: Map<K,Long>,b: Map<K,Long>) = (a.keys + b.keys).associateWith { maxOf(a[it] ?: 0,b[it] ?: 0) }
    val ruleTime = timestamps(local.ruleUpdated,remote.ruleUpdated)
    val removedRules = timestamps(local.deletedRules,remote.deletedRules)
    val removedCollections = timestamps(local.deletedCollections,remote.deletedCollections)
    val removedHistory = timestamps(local.deletedHistory,remote.deletedHistory)
    val removedSearches = timestamps(local.deletedSearches,remote.deletedSearches)
    val rules = remote.rules.associateByTo(linkedMapOf()) { it.key }
    local.rules.forEach { rule -> if((local.ruleUpdated[rule.key] ?: 0) >= (remote.ruleUpdated[rule.key] ?: 0)) rules[rule.key] = rule }
    val filtered = rules.values.filter { rule -> (removedRules[rule.key] ?: -1) < (ruleTime[rule.key] ?: 0) }
    require(filtered.size <= 500) { "合并后规则数量超过 500 条限制" }
    return local.copy(rules = filtered,disabled = filtered.filter { rule ->
        // 老备份没有 ruleUpdated；仅存在远端的规则不能因时间戳同为 0 被误判为本地所有。
        val owner = if(local.rules.any { it.key == rule.key } &&
            (remote.rules.none { it.key == rule.key } || (local.ruleUpdated[rule.key] ?: 0) >= (remote.ruleUpdated[rule.key] ?: 0))) local else remote
        rule.key in owner.disabled
    }.map { it.key }.toSet(),ruleUpdated = ruleTime,deletedRules = removedRules,
        library = (remote.library + local.library).groupBy { it.subject.id }.values.map { it.maxBy { item -> item.updated } }
            .filter { (removedCollections[it.subject.id] ?: -1) < it.updated },deletedCollections = removedCollections,
        history = (remote.history + local.history).groupBy { it.identity }.values.map { it.maxBy { item -> item.updated } }
            .filter { (removedHistory[it.identity] ?: -1) < it.updated }.sortedByDescending { it.updated }.take(2000),deletedHistory = removedHistory,
        searches = timestamps(local.searches,remote.searches).filter { (name,time) -> (removedSearches[name] ?: -1) < time }
            .entries.sortedByDescending { it.value }.take(10).associate { it.toPair() },deletedSearches = removedSearches,
        aliases = (local.aliases.keys + remote.aliases.keys).associateWith { id ->
            listOfNotNull(local.aliases[id],remote.aliases[id]).maxBy { it.updated }
        })
}
