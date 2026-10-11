package com.kiyori.feature.anime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.kiyori.runtime.player.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
}
internal data class AnimeDavResponse(val code: Int,val text: String,val etag: String?)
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
                    val body = it.body?.source()
                    require(body == null || !body.request(16L*1024*1024+1)) { "WebDAV 备份超过 16 MB" }
                    AnimeDavResponse(it.code,body?.readUtf8().orEmpty(),it.header("ETag"))
                } }
                if(continuation.isActive) result.fold({ continuation.resume(it) },{ continuation.resumeWithException(it) })
            }
        })
    }
    suspend fun sync(repo: AnimeRepository,url: String,user: String,password: String,selection: AnimeBackupSelection = AnimeBackupSelection(),player: PlayerSettingsStore? = null) = animeDavSyncMutex.withLock {
        val endpoint = animeUrl(url).toHttpUrl()
        require(endpoint.isHttps) { "WebDAV 凭据需要 HTTPS" }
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
private val animeAccountSyncMutex = Mutex()
internal suspend fun readAnimeBangumi(network: AnimeNetwork,token: String): Pair<String,List<AnimeLibraryEntry>> {
    require(token.isNotBlank()) { "请先配置 Bangumi Access Token" }
    val headers = mapOf("Authorization" to "Bearer $token")
    val user = JSONObject(network.request(AnimeRuleRequest("https://api.bgm.tv/v0/me",headers = headers))).getString("username")
    val entries = mutableListOf<AnimeLibraryEntry>(); var offset = 0
    do {
        val url = "https://api.bgm.tv/v0/users".toHttpUrl().newBuilder().addPathSegment(user).addPathSegment("collections")
            .addQueryParameter("subject_type","2").addQueryParameter("limit","100").addQueryParameter("offset","$offset").build()
        val j = JSONObject(network.request(AnimeRuleRequest(url.toString(),headers = headers)))
        val list = j.optJSONArray("data").animeObjects()
        list.forEach { entry ->
            val status = bangumiCollectionTypes.entries.firstOrNull { it.value == entry.getInt("type") }?.key ?: error("未知收藏类型")
            val timestamp = java.time.OffsetDateTime.parse(entry.getString("updated_at")).toInstant().toEpochMilli()
            entries += AnimeLibraryEntry(AnimeSubject.parse(entry.getJSONObject("subject")),status,timestamp,AnimeReview.parse(entry))
        }
        offset += list.size; if(list.isEmpty()) break
    } while(offset < j.optInt("total"))
    return user to entries
}
internal suspend fun pullAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,token: String): String = animeAccountSyncMutex.withLock {
    val (user,entries) = readAnimeBangumi(network,token)
    repo.update(fromSync = true) { mergeAnimeLibraries(it,AnimeLibraryState(library = entries,loading = false)) }
    "已同步 $user 的 ${entries.size} 部追番"
}
internal enum class AnimeSyncPriority(val label: String) { LOCAL("本地优先"), REMOTE("Bangumi 优先"), TIME("最新优先") }
internal data class AnimeBangumiSyncPlan(val uploads: List<AnimeLibraryEntry>,val localUpdates: List<AnimeLibraryEntry>)
internal fun planAnimeBangumiSync(local: List<AnimeLibraryEntry>,remote: List<AnimeLibraryEntry>,priority: AnimeSyncPriority): AnimeBangumiSyncPlan {
    val a = local.filter { !it.subject.isSourceSubject }.associateBy { it.subject.id }; val b = remote.filter { !it.subject.isSourceSubject }.associateBy { it.subject.id }
    val uploads = mutableListOf<AnimeLibraryEntry>(); val updates = mutableListOf<AnimeLibraryEntry>()
    (a.keys + b.keys).sorted().forEach { id ->
        val here = a[id]; val there = b[id]
        when {
            here == null -> updates += requireNotNull(there)
            there == null -> uploads += here
            here.status != there.status || here.review != null && here.review != there.review -> {
                val localWins = priority == AnimeSyncPriority.LOCAL || priority == AnimeSyncPriority.TIME && here.updated >= there.updated
                if(localWins) uploads += here else updates += there
            }
        }
    }
    return AnimeBangumiSyncPlan(uploads,updates)
}
internal suspend fun syncAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,token: String,priority: AnimeSyncPriority): String = animeAccountSyncMutex.withLock {
    val snapshot = AnimeRepository.decode(repo.backup()).library
    val (_,remote) = readAnimeBangumi(network,token)
    val plan = planAnimeBangumiSync(snapshot,remote,priority)
    for(entry in plan.uploads) publishAnimeReview(network,token,entry)
    repo.update(fromSync = true) { current ->
        val before = snapshot.associateBy { it.subject.id }
        val changes = plan.localUpdates.filter { next -> current.library.firstOrNull { it.subject.id == next.subject.id } == before[next.subject.id] }
        val ids = changes.map { it.subject.id }.toSet()
        current.copy(library = current.library.filter { it.subject.id !in ids } + changes)
    }
    "已上传 ${plan.uploads.size} 部，更新本地 ${plan.localUpdates.size} 部"
}
internal suspend fun pushAnimeBangumi(repo: AnimeRepository,network: AnimeNetwork,token: String): String = animeAccountSyncMutex.withLock {
    val entries = AnimeRepository.decode(repo.backup()).library.filter { !it.subject.isSourceSubject }
    for(entry in entries) publishAnimeReview(network,token,entry)
    "已上传 ${entries.size} 部追番及本地评分吐槽；远端其他条目保留"
}
internal fun animeCollectionPayload(entry: AnimeLibraryEntry) = (entry.review?.json() ?: JSONObject())
    .put("type",bangumiCollectionTypes.getValue(entry.status))
internal suspend fun publishAnimeReview(network: AnimeNetwork,token: String,entry: AnimeLibraryEntry) {
    require(!entry.subject.isSourceSubject && entry.subject.id > 0) { "来源条目未关联 Bangumi，不能发布 Bangumi 收藏或评分" }
    require(token.isNotBlank()) { "请先在同步备份中保存 Bangumi Access Token" }
    network.request(AnimeRuleRequest("https://api.bgm.tv/v0/users/-/collections/${entry.subject.id}",
        "POST",mapOf("Authorization" to "Bearer $token"),"json",animeCollectionPayload(entry)))
}

@Composable internal fun AnimeSyncPage(repo: AnimeRepository,network: AnimeNetwork,run: AnimeRun,notice: (String) -> Unit,error: (String) -> Unit) {
    val context = LocalContext.current
    val secrets = remember(context) { AnimeSyncCredentials(context) }
    var url by remember { mutableStateOf("") }; var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }; var token by remember { mutableStateOf("") }
    var exportText by remember { mutableStateOf("") }
    var confirmPush by remember { mutableStateOf(false) }
    var confirmSync by remember { mutableStateOf(false) }
    var priority by remember { mutableStateOf(AnimeSyncPriority.TIME) }
    var automaticBangumi by remember { mutableStateOf(false) }
    var automaticDav by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(AnimeBackupSelection()) }
    val playerSettings = remember(context) { PlayerSettingsStore.getInstance(context) }
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    LaunchedEffect(Unit) {
        try { val j = withContext(Dispatchers.IO) { secrets.read() }; url = j.optString("url"); user = j.optString("user"); password = j.optString("password"); token = j.optString("token")
            priority = AnimeSyncPriority.valueOf(j.optString("priority","TIME")); automaticBangumi = j.optBoolean("automaticBangumi")
            automaticDav = j.optBoolean("automaticDav"); selection = j.optJSONObject("selection")?.let(AnimeBackupSelection::parse) ?: AnimeBackupSelection() }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { error("同步凭据读取失败，请重新配置") }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri != null) run("导出番剧资料") { writeAnimeDocument(context,uri,exportText); notice("资料已导出；备份不含同步凭据") }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> importUri = uri }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp,vertical = 6.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimePanel("本地备份","所选内容用于文件备份、恢复和 WebDAV，同步凭据不进入备份。") {
        for((label,enabled) in listOf("追番" to selection.collections,"观看历史" to selection.history,"规则" to selection.rules,"搜索历史" to selection.searches,"弹幕屏蔽词" to selection.shields)) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f)); Checkbox(enabled,{ checked -> selection = when(label) {
                "追番" -> selection.copy(collections = checked); "观看历史" -> selection.copy(history = checked); "规则" -> selection.copy(rules = checked)
                "搜索历史" -> selection.copy(searches = checked); else -> selection.copy(shields = checked)
            } })
        }
        Button({ run("准备备份") { exportText = createAnimeBackup(repo,selection,playerSettings); export.launch("kiyori-anime-backup.json") } },Modifier.fillMaxWidth()) { Text("导出所选资料") }
        OutlinedButton({ import.launch(arrayOf("application/json","text/*")) },Modifier.fillMaxWidth()) { Text("导入并合并备份") }
        }
        AnimePanel("WebDAV 同步","填写已有目录中 JSON 文件的 HTTPS 地址。资料按更新时间合并，ETag 保护并发写入。") {
        OutlinedTextField(url,{ url = it },Modifier.fillMaxWidth(),label = { Text("HTTPS 备份文件地址") },singleLine = true)
        OutlinedTextField(user,{ user = it },Modifier.fillMaxWidth(),label = { Text("用户名") },singleLine = true)
        OutlinedTextField(password,{ password = it },Modifier.fillMaxWidth(),label = { Text("密码") },visualTransformation = PasswordVisualTransformation(),singleLine = true)
        Button({ run("WebDAV 同步") { AnimeWebDav().sync(repo,url,user,password,selection,playerSettings); notice("WebDAV 同步完成") } },Modifier.fillMaxWidth(),enabled = url.isNotBlank()) { Text("立即双向同步") }
        AnimeToggleRow("自动 WebDAV","进入番剧与资料变更后同步，会写入服务器",automaticDav) { automaticDav = it }
        }
        AnimePanel("Bangumi 账号","使用个人设置中的 Access Token。仅同步本地已有条目的追番和评价，远端其他条目保留。") {
        OutlinedTextField(token,{ token = it },Modifier.fillMaxWidth(),label = { Text("Access Token") },visualTransformation = PasswordVisualTransformation(),singleLine = true)
        OutlinedButton({ run("读取 Bangumi 收藏") { notice(pullAnimeBangumi(repo,network,token)) } },Modifier.fillMaxWidth(),enabled = token.isNotBlank()) { Text("读取并合并 Bangumi 追番") }
        OutlinedButton({ confirmPush = true },Modifier.fillMaxWidth(),enabled = token.isNotBlank()) { Text("上传追番状态至 Bangumi") }
        AnimeChoiceMenu(priority.label,AnimeSyncPriority.entries.map { it.label },{ label -> priority = AnimeSyncPriority.entries.first { it.label == label } })
        OutlinedButton({ confirmSync = true },Modifier.fillMaxWidth(),enabled = token.isNotBlank()) { Text("按策略双向同步") }
        AnimeToggleRow("自动同步","进入番剧与追番变更后按策略同步，会写入账号",automaticBangumi) { automaticBangumi = it }
        }
        Button({ run("保存同步配置") {
            if(token.isNotBlank()) network.request(AnimeRuleRequest("https://api.bgm.tv/v0/me",headers = mapOf("Authorization" to "Bearer $token")))
            require(!automaticBangumi || token.isNotBlank()) { "启用自动同步前需要有效账号" }
            require(!automaticDav || url.isNotBlank() && url.startsWith("https://")) { "启用自动 WebDAV 前需要 HTTPS 文件地址" }
            withContext(Dispatchers.IO) { secrets.write(secrets.read().put("url",url).put("user",user).put("password",password).put("token",token)
                .put("priority",priority.name).put("automaticBangumi",automaticBangumi).put("automaticDav",automaticDav).put("selection",selection.json())) }; AnimeAutomaticSync.getInstance(context).trigger(); notice("同步配置已验证并加密保存")
        } },Modifier.fillMaxWidth()) { Text("保存同步配置") }
    }
    importUri?.let { uri -> AlertDialog(onDismissRequest = { importUri = null },title = { Text("合并备份？") },text = { Text("规则按名称合并，追番和历史采用较新的记录；现有同步凭据保留。") },
        confirmButton = { TextButton({ run("恢复番剧资料") { restoreAnimeBackup(repo,readAnimeDocument(context,uri,16*1024*1024),selection,playerSettings); importUri = null; notice("所选资料已合并") } }) { Text("合并") } },
        dismissButton = { TextButton({ importUri = null }) { Text("取消") } }) }
    if(confirmPush) AlertDialog(onDismissRequest = { confirmPush = false },title = { Text("上传本地追番及吐槽？") },text = { Text("将更新 Bangumi 账号对应条目的收藏状态，以及本地已保存的评分、吐槽与标签；未出现在本地的远端条目保留。") },
        confirmButton = { TextButton({ run("上传 Bangumi 追番") { notice(pushAnimeBangumi(repo,network,token)); confirmPush = false } }) { Text("上传") } },
        dismissButton = { TextButton({ confirmPush = false }) { Text("取消") } })
    if(confirmSync) AlertDialog(onDismissRequest = { confirmSync = false },title = { Text("按「${priority.label}」双向同步？") },
        text = { Text("本地独有条目上传，远端独有条目加入本地；冲突按所选策略更新状态与已保存的评价。远端条目不会被删除。") },
        confirmButton = { TextButton({ run("双向同步 Bangumi") { notice(syncAnimeBangumi(repo,network,token,priority)); confirmSync = false } }) { Text("确认同步") } },
        dismissButton = { TextButton({ confirmSync = false }) { Text("取消") } })
}
