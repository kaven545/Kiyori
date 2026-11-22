package com.kiyori.feature.anime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** 凭据只进入宿主私有加密文件；番剧备份绝不包含凭据。 */
internal class AnimeSyncCredentials(context: Context, private val keyProvider: () -> SecretKey = ::key) {
    private val file = AtomicFile(File(context.filesDir,"anime/sync-secrets.bin"))
    private companion object {
        // 自动同步与设置页会创建不同实例；AtomicFile 的读恢复会移动备份，必须与写入
        // 共用锁，且首次创建 Keystore key 也不能竞争，否则已加密资料可能无法解密。
        val lock = Any()
        fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val alias = "kiyori.anime.sync.v1"
            (store.getKey(alias,null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
    }
    fun read(): JSONObject = synchronized(lock) {
        val bytes = readAnimeAtomicFile(file) ?: return@synchronized JSONObject()
        val j = JSONObject(bytes.toString(Charsets.UTF_8))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,keyProvider(),GCMParameterSpec(128,Base64.getDecoder().decode(j.getString("iv"))))
        JSONObject(cipher.doFinal(Base64.getDecoder().decode(j.getString("data"))).toString(Charsets.UTF_8))
    }
    fun write(j: JSONObject) = synchronized(lock) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,keyProvider())
        val encrypted = JSONObject().put("iv",Base64.getEncoder().encodeToString(cipher.iv))
            .put("data",Base64.getEncoder().encodeToString(cipher.doFinal(j.toString().toByteArray(Charsets.UTF_8))))
        file.baseFile.parentFile?.mkdirs(); val stream = file.startWrite()
        try { stream.write(encrypted.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
    /** 账号和 WebDAV 分别更新同一文件，读改写必须共用锁，防止覆盖另一侧的新配置。 */
    fun update(change: (JSONObject) -> Unit) = synchronized(lock) {
        val current = read(); change(current); write(current)
    }
}
internal data class AnimeDavResponse(val code: Int,val text: String,val etag: String?)
internal fun animeDavEndpoint(raw: String): okhttp3.HttpUrl = animeUrl(raw).toHttpUrl().also {
    require(it.isHttps && it.fragment == null) { "WebDAV 需要不含账号密码或片段的 HTTPS 文件地址" }
}
private val animeDavSyncMutex = Mutex()
internal class AnimeWebDav {
    private val client = OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).callTimeout(30,TimeUnit.SECONDS).build()
    private suspend fun request(request: Request): AnimeDavResponse = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request); continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call,e: IOException) { if(continuation.isActive) continuation.resumeWithException(IOException("WebDAV 请求失败",e)) }
            override fun onResponse(call: Call,response: Response) {
                val result = runCatching { response.use {
                    val body = it.body.source()
                    require(!body.request(16L*1024*1024+1)) { "WebDAV 备份超过 16 MB" }
                    AnimeDavResponse(it.code,body.readUtf8(),it.header("ETag"))
                } }
                if(continuation.isActive) result.fold({ continuation.resume(it) },{ continuation.resumeWithException(it) })
            }
        })
    }
    suspend fun sync(repo: AnimeRepository,url: String,user: String,password: String,selection: AnimeBackupSelection = AnimeBackupSelection(),player: PlayerSettingsStore? = null) = animeDavSyncMutex.withLock {
        val endpoint = animeDavEndpoint(url)
        val auth = Credentials.basic(user,password,Charsets.UTF_8)
        val get = request(Request.Builder().url(endpoint).header("Authorization",auth).build())
        require(get.code in listOf(200,404)) { "WebDAV 读取失败（HTTP ${get.code}）" }
        // 等待资料加载并确认原文件可读；否则首次打开同步页可能上传空的初始状态。
        val local = AnimeRepository.decode(repo.backup())
        val remote = if(get.code == 200) AnimeRepository.decode(get.text) else AnimeLibraryState(loading = false)
        val merged = mergeAnimeLibraries(selectAnimeBackup(local,selection),selectAnimeBackup(remote,selection))
        // 不同步的远端内容原样保留，避免关闭某个选项等价于删除另一设备资料。
        val upload = mergeAnimeLibraries(remote,merged)
        val document = JSONObject(AnimeRepository.encode(upload))
        if(selection.shields) {
            val owner = requireNotNull(player)
            val words = JSONObject(get.text.takeIf { get.code == 200 } ?: "{}").optJSONObject("danmakuShields")?.let { decodePlayerShieldEntries(it.toString()) }.orEmpty()
            val mergedWords = mergePlayerShieldEntries(owner.danmakuShieldEntries(),words)
            projectPlayerShieldWords(mergedWords)
            document.put("danmakuShields",JSONObject(encodePlayerShieldEntries(mergedWords)))
        } else if(get.code == 200) JSONObject(get.text).optJSONObject("danmakuShields")?.let { document.put("danmakuShields",it) }
        if(get.code == 200) require(!get.etag.isNullOrBlank()) { "服务器没有 ETag，无法安全同步；请使用文件备份或支持 ETag 的 WebDAV" }
        val put = Request.Builder().url(endpoint).header("Authorization",auth)
            .header(if(get.code == 404) "If-None-Match" else "If-Match",if(get.code == 404) "*" else requireNotNull(get.etag))
            .put(document.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        val uploaded = request(put)
        require(uploaded.code in 200..299) { if(uploaded.code == 412) "远端已被其他设备修改，请重新同步；未覆盖远端" else "WebDAV 写入失败（HTTP ${uploaded.code}）" }
        if(player != null) restoreAnimeBackup(repo,document.toString(),selection,player)
        else repo.restore(AnimeRepository.encode(merged))
    }
}
internal val bangumiCollectionTypes = mapOf("想看" to 1,"看过" to 2,"在看" to 3,"搁置" to 4,"抛弃" to 5)
internal suspend fun readAnimeBangumi(network: AnimeNetwork,token: String): Pair<String,List<AnimeLibraryEntry>> =
    readAnimeBangumi(network,AnimeBangumiSession.token(token)).let { it.first.username to it.second }
internal suspend fun readAnimeBangumi(network: AnimeNetwork,session: AnimeBangumiSession): Pair<AnimeBangumiProfile,List<AnimeLibraryEntry>> {
    val profile = animeBangumiProfile(network,session)
    val entries = mutableListOf<AnimeLibraryEntry>(); var offset = 0
    do {
        val path = if(session.mode == AnimeBangumiLoginMode.COOKIE) "/collections/subjects?subjectType=2&limit=100&offset=$offset"
            else "/users/${profile.username.toHttpUrlPath()}/collections?subject_type=2&limit=100&offset=$offset"
        val j = JSONObject(network.request(session.request(path)))
        val list = j.getJSONArray("data").animeObjects()
        entries += list.map { parseAnimeBangumiCollection(it,session.mode) }
        offset += list.size
        if(list.isEmpty()) break
    } while(offset < j.getInt("total"))
    return profile to entries
}
private fun String.toHttpUrlPath() = "https://api.bgm.tv/".toHttpUrl().newBuilder().addPathSegment(this).build().encodedPath.removePrefix("/")
internal enum class AnimeSyncPriority(val label: String) { LOCAL("本地优先"), REMOTE("Bangumi 优先"), TIME("最新优先") }
internal data class AnimeBangumiSyncPlan(val uploads: List<AnimeLibraryEntry>,val localUpdates: List<AnimeLibraryEntry>)
internal fun planAnimeBangumiSync(local: List<AnimeLibraryEntry>,remote: List<AnimeLibraryEntry>,priority: AnimeSyncPriority,
    deleted: Map<Long,Long> = emptyMap()): AnimeBangumiSyncPlan {
    val a = local.filter { !it.subject.isSourceSubject && it.subject.id > 0 }.associateBy { it.subject.id }
    val b = remote.filter { !it.subject.isSourceSubject && it.subject.id > 0 }.associateBy { it.subject.id }
    val uploads = mutableListOf<AnimeLibraryEntry>(); val updates = mutableListOf<AnimeLibraryEntry>()
    (a.keys + b.keys).sorted().forEach { id ->
        val here = a[id]; val there = b[id]
        when {
            here == null -> if(requireNotNull(there).updated > (deleted[id] ?: -1)) updates += there
            there == null -> uploads += here
            here.status != there.status || here.review != null && here.review != there.review -> {
                val localWins = priority == AnimeSyncPriority.LOCAL || priority == AnimeSyncPriority.TIME && here.updated >= there.updated
                if(localWins) uploads += here else updates += there
            }
            // 本地未编辑评价时补入账号评价，不能把 null 当成清空远端评价的操作。
            here.review == null && there.review != null -> updates += here.copy(review = there.review)
        }
    }
    return AnimeBangumiSyncPlan(uploads,updates)
}
internal data class AnimeBangumiPreparedSync(val snapshot: AnimeLibraryState,val remote: List<AnimeLibraryEntry>,
    val profile: AnimeBangumiProfile,val plan: AnimeBangumiSyncPlan,val priority: AnimeSyncPriority,val uploadOnly: Boolean)
internal suspend fun prepareAnimeBangumiSync(repo: AnimeRepository,network: AnimeNetwork,session: AnimeBangumiSession,
    priority: AnimeSyncPriority,uploadOnly: Boolean = false): AnimeBangumiPreparedSync {
    val snapshot = AnimeRepository.decode(repo.backup())
    val (profile,remote) = readAnimeBangumi(network,session)
    val plan = if(uploadOnly) AnimeBangumiSyncPlan(snapshot.library.filter { !it.subject.isSourceSubject && it.subject.id > 0 },emptyList())
        else planAnimeBangumiSync(snapshot.library,remote,priority,snapshot.deletedCollections)
    return AnimeBangumiPreparedSync(snapshot,remote,profile,plan,priority,uploadOnly)
}
/** 网络期间的编辑/删除不能被旧快照复活；返回实际应用数，而非计划条数。 */
internal fun applyAnimeBangumiUpdates(current: AnimeLibraryState,snapshot: AnimeLibraryState,updates: List<AnimeLibraryEntry>): AnimeLibraryState {
    val before = snapshot.library.associateBy { it.subject.id }; val now = current.library.associateBy { it.subject.id }
    val changes = updates.filter { next -> now[next.subject.id] == before[next.subject.id] &&
        current.deletedCollections[next.subject.id] == snapshot.deletedCollections[next.subject.id] &&
        next.updated > (current.deletedCollections[next.subject.id] ?: -1) }.map { next ->
        // 收藏接口的 subject 是简版；同步收藏不能清空本地详情页保存的简介、信息与别名。
        now[next.subject.id]?.let { next.copy(subject = it.subject) } ?: next
    }
    val ids = changes.map { it.subject.id }.toSet()
    return current.copy(library = current.library.filter { it.subject.id !in ids } + changes)
}
internal suspend fun pullAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,session: AnimeBangumiSession): String {
    val snapshot = AnimeRepository.decode(repo.backup())
    val (profile,remote) = readAnimeBangumi(network,session)
    val plan = planAnimeBangumiSync(snapshot.library,remote,AnimeSyncPriority.TIME,snapshot.deletedCollections)
    var applied = 0
    repo.update(fromSync = true) { current -> applyAnimeBangumiUpdates(current,snapshot,plan.localUpdates).also { after ->
        applied = after.library.count { it != current.library.firstOrNull { old -> old.subject.id == it.subject.id } }
    } }
    return "读取 ${profile.nickname} 的 ${remote.size} 部收藏，合并 $applied 部；较新的本地编辑与删除保留"
}
internal suspend fun pullAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,token: String): String = animeAccountSyncMutex.withLock {
    pullAnimeBangumi(repo,network,AnimeBangumiSession.token(token))
}
internal suspend fun executeAnimeBangumiSync(repo: AnimeRepository,network: AnimeNetwork,session: AnimeBangumiSession,prepared: AnimeBangumiPreparedSync): String {
    require(animeBangumiProfile(network,session).id == prepared.profile.id) { "账号已变化，请重新预览同步" }
    var uploaded = 0; var skipped = 0
    for(entry in prepared.plan.uploads) {
        val current = repo.state.value
        if(current.library.firstOrNull { it.subject.id == entry.subject.id } != entry ||
            current.deletedCollections[entry.subject.id] != prepared.snapshot.deletedCollections[entry.subject.id]) { skipped++; continue }
        try { publishAnimeReview(network,session,entry); uploaded++ }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { throw IllegalStateException("追番同步未完成：已上传 $uploaded 部；本地资料保留，请重新预览后继续",e) }
    }
    var applied = 0
    repo.update(fromSync = true) { current -> applyAnimeBangumiUpdates(current,prepared.snapshot,prepared.plan.localUpdates).also { after ->
        applied = after.library.count { it != current.library.firstOrNull { old -> old.subject.id == it.subject.id } }
    } }
    return "上传 $uploaded 部，更新本地 $applied 部" + if(skipped > 0) "；$skipped 部本地已变更，请重新预览" else "；远端其他收藏保留"
}
internal suspend fun syncAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,token: String,priority: AnimeSyncPriority): String = animeAccountSyncMutex.withLock {
    syncAnimeBangumi(repo,network,AnimeBangumiSession.token(token),priority)
}
internal suspend fun syncAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,session: AnimeBangumiSession,priority: AnimeSyncPriority): String =
    executeAnimeBangumiSync(repo,network,session,prepareAnimeBangumiSync(repo,network,session,priority))
internal suspend fun pushAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,token: String): String = animeAccountSyncMutex.withLock {
    val session = AnimeBangumiSession.token(token)
    executeAnimeBangumiSync(repo,network,session,prepareAnimeBangumiSync(repo,network,session,AnimeSyncPriority.LOCAL,uploadOnly = true))
}
internal fun animeCollectionPayload(entry: AnimeLibraryEntry) = (entry.review?.json() ?: JSONObject())
    .put("type",bangumiCollectionTypes.getValue(entry.status))
internal suspend fun publishAnimeReview(network: AnimeNetwork,token: String,entry: AnimeLibraryEntry) =
    publishAnimeReview(network,AnimeBangumiSession.token(token),entry)
internal suspend fun publishAnimeReview(network: AnimeNetwork,session: AnimeBangumiSession,entry: AnimeLibraryEntry) {
    require(!entry.subject.isSourceSubject && entry.subject.id > 0) { "来源条目未关联 Bangumi，不能发布 Bangumi 收藏或评分" }
    val payload = animeCollectionPayload(entry)
    if(session.mode == AnimeBangumiLoginMode.COOKIE && entry.review == null) {
        // p1 PUT 省略 rate 会被服务端按 0 处理；读取已有评分后显式保留，避免状态同步清空评分。
        val subject = JSONObject(network.request(session.request("/subjects/${entry.subject.id}")))
        payload.put("rate",subject.optJSONObject("interest")?.optInt("rate") ?: 0)
    }
    val path = if(session.mode == AnimeBangumiLoginMode.COOKIE) "/collections/subjects/${entry.subject.id}" else "/users/-/collections/${entry.subject.id}"
    network.request(session.request(path,if(session.mode == AnimeBangumiLoginMode.COOKIE) "PUT" else "POST",payload))
}

@Composable internal fun AnimeSyncPage(repo: AnimeRepository,network: AnimeNetwork,run: AnimeRun,notice: (String) -> Unit,error: (String) -> Unit,
    collections: Boolean,onBrowserLogin: (String) -> Unit,registerBack: ((() -> Boolean)?) -> Unit = {},onLeave: () -> Unit = {}) {
    val context = LocalContext.current
    val active = com.kiyori.app.ai.components.LocalIsCurrentScreen.current
    val secrets = remember(context) { AnimeSyncCredentials(context) }
    val account = remember(context) { AnimeBangumiAccount.getInstance(context) }
    val accountState by account.state.collectAsState()
    val state by repo.state.collectAsState()
    var configLoaded by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }; var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var exportText by remember { mutableStateOf("") }
    var prepared by remember { mutableStateOf<AnimeBangumiPreparedSync?>(null) }
    var priority by remember { mutableStateOf(AnimeSyncPriority.TIME) }
    var automaticBangumi by remember { mutableStateOf(false) }
    var automaticDav by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(AnimeBackupSelection()) }
    var login by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var configError by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var lastResult by remember { mutableStateOf<String?>(null) }
    var accountId by remember { mutableStateOf(accountState.profile?.id) }
    val interceptBack by rememberUpdatedState(newValue = { if(dirty) { discard = true; true } else false })
    DisposableEffect(Unit) { registerBack { interceptBack() }; onDispose { registerBack(null) } }
    LaunchedEffect(accountState.profile?.id) {
        if(accountId != accountState.profile?.id) { automaticBangumi = false; accountId = accountState.profile?.id }
    }
    val playerSettings = remember(context) { PlayerSettingsStore.getInstance(context) }
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    LaunchedEffect(active,retry) {
        if(!active) return@LaunchedEffect
        try {
            if(!dirty) {
            val j = withContext(Dispatchers.IO) { secrets.read() }
            url = j.optString("url"); user = j.optString("user"); password = j.optString("password")
            priority = AnimeSyncPriority.valueOf(j.optString("priority","TIME")); automaticBangumi = j.optBoolean("automaticBangumi")
            automaticDav = j.optBoolean("automaticDav"); selection = j.optJSONObject("selection")?.let(AnimeBackupSelection::parse) ?: AnimeBackupSelection()
            configLoaded = true; configError = null
            }
            if(collections) account.refresh(network)
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { configError = "同步配置读取失败，原配置保留，请重试" }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri != null) run("导出番剧资料") { writeAnimeDocument(context,uri,exportText); notice("资料已导出；备份不含账号及同步凭据") }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> importUri = uri }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if(!configLoaded && configError == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        configError?.let { message -> AnimePanel("配置读取失败",message) { TextButton({ retry++ }) { Text("重新读取配置") } } }
        lastResult?.let { AnimePanel("最近同步",it) {} }
        if(configLoaded) {
        if(collections) {
            AnimeBangumiAccountCard(accountState) { login = true }
            AnimePanel("本地与 Bangumi", "追番状态、评分、吐槽、标签和收藏可见性可互通；规则、下载和视频秒数进度留在本地。") {
                val eligible = state.library.count { !it.subject.isSourceSubject && it.subject.id > 0 }
                Text("可同步 $eligible 部 · 来源专属 ${state.library.size-eligible} 部",style = MaterialTheme.typography.bodyMedium)
                Text("来源专属条目没有 Bangumi ID，不上传；仍可本地追番和多设备备份。",style = MaterialTheme.typography.bodySmall)
                Text("本地取消追番不删除账号收藏；删除较旧的收藏不会被同步重新加入。",style = MaterialTheme.typography.bodySmall)
                OutlinedButton({ run("读取 Bangumi 追番") { account.withSession { lastResult = pullAnimeBangumi(repo,network,it); notice(requireNotNull(lastResult)) } } },Modifier.fillMaxWidth(),enabled = accountState.mode != null && configLoaded) { Text("从 Bangumi 读取并合并") }
            }
            AnimePanel("同步策略","两边独有的收藏分别加入对方，已有收藏的冲突按策略处理。先预览，再确认写入账号。") {
                AnimeChoiceMenu(priority.label,AnimeSyncPriority.entries.map { it.label }) { label -> priority = AnimeSyncPriority.entries.first { it.label == label }; dirty = true }
                OutlinedButton({ run("预览双向追番同步") { account.withSession { prepared = prepareAnimeBangumiSync(repo,network,it,priority) } } },Modifier.fillMaxWidth(),enabled = accountState.mode != null && configLoaded) { Text("预览双向同步") }
                OutlinedButton({ run("预览本地追番上传") { account.withSession { prepared = prepareAnimeBangumiSync(repo,network,it,AnimeSyncPriority.LOCAL,uploadOnly = true) } } },Modifier.fillMaxWidth(),enabled = accountState.mode != null && configLoaded && eligibleAnimeCount(state) > 0) { Text("预览上传本地追番") }
                AnimeToggleRow("自动同步追番","保存开启后，进入番剧或本地收藏变更会按当前策略同步；会写入 Bangumi",automaticBangumi) { automaticBangumi = it; dirty = true }
                Button({ run("保存追番同步设置") {
                    animeAccountSyncMutex.withLock {
                        val latest = withContext(Dispatchers.IO) { secrets.read() }
                        val session = AnimeBangumiSession.saved(latest)
                        require(!automaticBangumi || session != null) { "请先登录 Bangumi" }
                        if(automaticBangumi) require(animeBangumiProfile(network,requireNotNull(session)).id == accountState.profile?.id) { "账号已变化，请重新配置自动同步" }
                        withContext(Dispatchers.IO) { secrets.update { it.put("priority",priority.name).put("automaticBangumi",automaticBangumi) } }
                    }
                    dirty = false; AnimeAutomaticSync.getInstance(context).trigger(); notice("追番同步设置已保存")
                } },Modifier.fillMaxWidth(),enabled = configLoaded) { Text("保存追番同步设置") }
            }
        } else {
            AnimePanel("资料范围","文件备份与 WebDAV 共用所选范围。恢复按更新时间合并，未选内容保留。账号登录、本机偏好和离线下载文件不进入备份。") {
                for((label,enabled) in listOf("追番与评价" to selection.collections,"观看历史" to selection.history,"来源规则" to selection.rules,"搜索历史" to selection.searches,"弹幕屏蔽词" to selection.shields)) Row(Modifier.fillMaxWidth().toggleable(enabled,role = Role.Checkbox) { checked -> dirty = true; selection = when(label) {
                        "追番与评价" -> selection.copy(collections = checked); "观看历史" -> selection.copy(history = checked)
                        "来源规则" -> selection.copy(rules = checked); "搜索历史" -> selection.copy(searches = checked); else -> selection.copy(shields = checked)
                    } },verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(label,Modifier.weight(1f)); Checkbox(enabled,null)
                }
            }
            AnimePanel("文件备份","保留一份本地 JSON 备份，也可通过文件在设备间传递。") {
                Button({ run("准备备份") { exportText = createAnimeBackup(repo,selection,playerSettings); export.launch("kiyori-anime-backup.json") } },Modifier.fillMaxWidth(),enabled = selection.anySelected()) { Text("导出所选资料") }
                OutlinedButton({ import.launch(arrayOf("application/json","text/*")) },Modifier.fillMaxWidth(),enabled = selection.anySelected()) { Text("导入并合并备份") }
            }
            AnimePanel("WebDAV 多设备同步","填写已有目录中 JSON 文件的 HTTPS 地址。先读取合并，再通过 ETag 防止覆盖其他设备的新资料。") {
                val endpointValid = runCatching { animeDavEndpoint(url) }.isSuccess
                KiyoriOutlinedTextField(url,{ url = it; dirty = true },Modifier.fillMaxWidth(),label = { Text("WebDAV 地址",maxLines = 1) },singleLine = true,
                    isError = url.isNotBlank() && !endpointValid,keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,autoCorrectEnabled = false),
                    supportingText = { if(url.isNotBlank() && !endpointValid) Text("请输入不含账号密码或片段的 HTTPS 文件地址") })
                KiyoriOutlinedTextField(user,{ user = it; dirty = true },Modifier.fillMaxWidth(),label = { Text("用户名") },singleLine = true)
                KiyoriOutlinedTextField(password,{ password = it; dirty = true },Modifier.fillMaxWidth(),label = { Text("密码") },visualTransformation = PasswordVisualTransformation(),singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,autoCorrectEnabled = false))
                OutlinedButton({ run("WebDAV 同步") { AnimeWebDav().sync(repo,url,user,password,selection,playerSettings); lastResult = "WebDAV 多设备同步完成"; notice(requireNotNull(lastResult)) } },Modifier.fillMaxWidth(),enabled = endpointValid && selection.anySelected() && configLoaded) { Text("立即双向同步") }
                AnimeToggleRow("自动多设备同步","保存开启后，在进入番剧和本地资料变更时同步；会写入 WebDAV",automaticDav) { automaticDav = it; dirty = true }
                Button({ run("保存多设备同步设置") {
                    require(!automaticDav || endpointValid && selection.anySelected()) { "启用自动同步需要 HTTPS 文件地址与资料范围" }
                    withContext(Dispatchers.IO) { secrets.update { it.put("url",url).put("user",user).put("password",password)
                        .put("automaticDav",automaticDav).put("selection",selection.json()) } }
                    dirty = false; AnimeAutomaticSync.getInstance(context).trigger(); notice("多设备同步设置已加密保存")
                } },Modifier.fillMaxWidth(),enabled = configLoaded) { Text("保存多设备同步设置") }
            }
        }
        if(dirty) Text("有未保存的同步设置",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.primary)
        }
    }
    if(discard) KiyoriAlertDialog(onDismissRequest = { discard = false },title = { Text("放弃未保存的同步设置？") },
        text = { Text("已保存配置和本地资料保留，本次表单修改将丢弃。") },
        confirmButton = { TextButton({ dirty = false; discard = false; onLeave() }) { Text("放弃修改") } },
        dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } })
    if(login) AnimeBangumiLoginDialog(accountState,network,{ login = false },{ automaticBangumi = false },
        { site -> login = false; onBrowserLogin(site) },{ login = false })
    importUri?.let { uri -> KiyoriAlertDialog(onDismissRequest = { importUri = null },title = { Text("合并所选备份资料？") },
        text = { Text("规则按名称合并，追番和历史采用较新的记录；本地偏好、下载文件与账号凭据保留。旧删除记录不会被复活。") },
        confirmButton = { TextButton({ run("恢复番剧资料") { restoreAnimeBackup(repo,readAnimeDocument(context,uri,16*1024*1024),selection,playerSettings); importUri = null; notice("所选资料已合并") } }) { Text("合并") } },
        dismissButton = { TextButton({ importUri = null }) { Text("取消") } }) }
    prepared?.let { preview ->
        AnimeBangumiSyncPreviewDialog(preview,{ prepared = null }) { run("执行追番同步") {
            account.withSession { lastResult = executeAnimeBangumiSync(repo,network,it,preview); notice(requireNotNull(lastResult)) }; prepared = null
        } }
    }
}

@Composable internal fun AnimeBangumiSyncPreviewDialog(preview: AnimeBangumiPreparedSync,onDismiss: () -> Unit,onConfirm: () -> Unit) {
        val plan = preview.plan
        KiyoriAlertDialog(onDismissRequest = onDismiss,title = { Text(if(preview.uploadOnly) "确认上传本地追番？" else "确认「${preview.priority.label}」同步？") },
            text = { LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("账号：${preview.profile.nickname} · @${preview.profile.username}") }
                item { Text("上传 ${plan.uploads.size} 部 · 更新本地 ${plan.localUpdates.size} 部") }
                item { Text("上传包含本地已保存的评分、吐槽、标签和可见性；远端其他条目不会被删除。") }
                for((label,entries) in listOf("上传" to plan.uploads,"更新本地" to plan.localUpdates)) {
                    if(entries.isNotEmpty()) item { Text(label,style = MaterialTheme.typography.titleSmall) }
                    items(entries,key = { "$label:${it.subject.id}" }) { Text("${it.subject.name} · ${it.status}",style = MaterialTheme.typography.bodySmall) }
                }
                if(plan.uploads.isEmpty() && plan.localUpdates.isEmpty()) item { Text("两边收藏已一致，无需写入。") }
            } },confirmButton = { TextButton(onConfirm,enabled = plan.uploads.isNotEmpty() || plan.localUpdates.isNotEmpty()) { Text("确认同步") } },dismissButton = { TextButton(onDismiss) { Text("取消") } })
}
private fun eligibleAnimeCount(state: AnimeLibraryState) = state.library.count { !it.subject.isSourceSubject && it.subject.id > 0 }
private fun AnimeBackupSelection.anySelected() = collections || history || rules || searches || shields
