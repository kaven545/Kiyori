package com.kiyori.feature.anime

import android.content.Context
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

internal val animeAccountSyncMutex = Mutex()
internal enum class AnimeBangumiLoginMode(val label: String) { COOKIE("Cookie"), TOKEN("Access Token") }
internal data class AnimeBangumiProfile(val id: Long,val username: String,val nickname: String,val avatar: String) {
    fun json() = JSONObject().put("id",id).put("username",username).put("nickname",nickname).put("avatar",avatar)
    companion object {
        fun parse(j: JSONObject): AnimeBangumiProfile {
            val id = j.getLong("id"); val name = j.getString("username")
            require(id > 0 && name.isNotBlank()) { "Bangumi 未返回有效账号，请检查 Cookie 与原登录 UA" }
            val avatar = j.optJSONObject("avatar")?.optString("medium").orEmpty().ifBlank { j.optString("avatar") }
            return AnimeBangumiProfile(id,name,j.optString("nickname").ifBlank { name },avatar)
        }
    }
}

/** 不使用 data class，避免异常/调试输出通过 toString 泄露凭据；不暴露到 UI 状态流。 */
internal class AnimeBangumiSession private constructor(
    val mode: AnimeBangumiLoginMode,private val value: String,val userAgent: String,
) {
    val base: String get() = if(mode == AnimeBangumiLoginMode.COOKIE) "https://next.bgm.tv/p1" else "https://api.bgm.tv/v0"
    fun request(path: String,method: String = "GET",body: JSONObject? = null): AnimeRuleRequest {
        require(path.startsWith('/') && !path.startsWith("//")) { "无效的 Bangumi 接口路径" }
        return AnimeRuleRequest(base + path,method,buildMap {
            put("User-Agent",userAgent); put("Accept","application/json")
            if(mode == AnimeBangumiLoginMode.COOKIE) { put("Cookie",value); put("Origin","https://next.bgm.tv"); put("Referer","https://next.bgm.tv/") }
            else put("Authorization","Bearer $value")
        },if(body == null) "none" else "json",body)
    }
    fun save(j: JSONObject) {
        j.put("bangumiMode",mode.name).put("bangumiUserAgent",userAgent)
        if(mode == AnimeBangumiLoginMode.COOKIE) { j.put("bangumiCookie",value); j.remove("token") }
        else { j.put("token",value); j.remove("bangumiCookie") }
    }
    override fun toString() = "BangumiSession(${mode.name}, redacted)"
    companion object {
        fun cookie(raw: String,ua: String): AnimeBangumiSession {
            require(raw.length <= 16384 && raw.none { it < ' ' || it > '~' }) { "Cookie 必须是单行请求头，不能包含换行或其他请求头" }
            val allowed = setOf("chii_auth","chiiNextSessionID")
            val fields = linkedMapOf<String,String>()
            raw.trim().removePrefix("Cookie:").trim().split(';').filter { it.isNotBlank() }.forEach {
                val pair = it.trim().split('=',limit = 2)
                require(pair.size == 2 && pair[0].matches(Regex("[A-Za-z0-9_]+"))) { "Cookie 格式无效，应为名称=值，以分号分隔" }
                if(pair[0] in allowed) {
                    require(pair[1].isNotBlank() && pair[1].none { c -> c == ' ' || c == ',' }) { "Cookie 登录字段无效" }
                    require(fields[pair[0]] == null || fields[pair[0]] == pair[1]) { "Cookie 登录字段冲突" }
                    fields[pair[0]] = pair[1]
                }
            }
            require(fields.isNotEmpty()) { "未找到 chii_auth 或 chiiNextSessionID，请先在 Bangumi 登录" }
            val agent = ua.trim()
            require(agent.isNotBlank() && agent.length <= 2048 && agent.all { it in ' '..'~' }) { "请填写原登录浏览器的 User-Agent" }
            // 原始百分号/加号保持不变；旧 chii_auth 的服务端解码密钥包含登录时的 UA。
            return AnimeBangumiSession(AnimeBangumiLoginMode.COOKIE,fields.entries.joinToString("; ") { "${it.key}=${it.value}" },agent)
        }
        fun token(raw: String): AnimeBangumiSession {
            val token = raw.trim()
            require(token.isNotEmpty() && token.length <= 4096 && token.all { it in '!'..'~' }) { "Access Token 必须为单行且不能含空格" }
            return AnimeBangumiSession(AnimeBangumiLoginMode.TOKEN,token,"Kiyori/0.1.0 (https://github.com/Kiyori-CN/Kiyori)")
        }
        fun saved(j: JSONObject): AnimeBangumiSession? = when(j.optString("bangumiMode")) {
            "COOKIE" -> cookie(j.getString("bangumiCookie"),j.getString("bangumiUserAgent"))
            "TOKEN", "" -> j.optString("token").takeIf(String::isNotBlank)?.let(::token)
            else -> error("不支持的 Bangumi 登录方式")
        }
    }
}

internal suspend fun animeBangumiProfile(network: AnimeNetwork,session: AnimeBangumiSession) =
    AnimeBangumiProfile.parse(JSONObject(network.request(session.request("/me"))))

/** p1 当前用户收藏返回完整条目和 interest，时间戳是秒；v0 是 subject + ISO updated_at。 */
internal fun parseAnimeBangumiCollection(j: JSONObject,mode: AnimeBangumiLoginMode): AnimeLibraryEntry {
    val next = mode == AnimeBangumiLoginMode.COOKIE
    val interest = if(next) j.getJSONObject("interest") else j
    val status = bangumiCollectionTypes.entries.firstOrNull { it.value == interest.getInt("type") }?.key ?: error("未知 Bangumi 收藏状态")
    val time = if(next) Math.multiplyExact(interest.getLong("updatedAt"),1000L)
        else java.time.OffsetDateTime.parse(j.getString("updated_at")).toInstant().toEpochMilli()
    require(time >= 0) { "Bangumi 收藏时间无效" }
    return AnimeLibraryEntry(AnimeSubject.parse(if(next) j else j.getJSONObject("subject")),status,time,AnimeReview.parse(interest))
}

internal data class AnimeBangumiAccountState(
    val loaded: Boolean = false,val profile: AnimeBangumiProfile? = null,val mode: AnimeBangumiLoginMode? = null,
    val checking: Boolean = false,val error: String? = null,
)

internal fun animeBangumiConnectionLabel(state: AnimeBangumiAccountState): String = when {
    !state.loaded || state.checking -> "验证中"
    state.error != null -> "待验证"
    state.profile != null -> "已连接"
    else -> "未登录"
}

/** 账号仍使用原同步加密 owner；状态流只投影账号资料，登录不会读写收藏。 */
internal class AnimeBangumiAccount private constructor(context: Context) {
    private val secrets = AnimeSyncCredentials(context)
    private val mutable = MutableStateFlow(AnimeBangumiAccountState())
    val state = mutable.asStateFlow()
    suspend fun refresh(network: AnimeNetwork) = animeAccountSyncMutex.withLock {
        mutable.value = mutable.value.copy(checking = true,error = null)
        try {
            val config = withContext(Dispatchers.IO) { secrets.read() }
            val session = AnimeBangumiSession.saved(config)
            if(session == null) mutable.value = AnimeBangumiAccountState(loaded = true)
            else {
                val cached = config.optJSONObject("bangumiProfile")?.let(AnimeBangumiProfile::parse)
                mutable.value = AnimeBangumiAccountState(true,cached,session.mode,checking = true)
                mutable.value = AnimeBangumiAccountState(true,animeBangumiProfile(network,session),session.mode)
            }
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { mutable.value = mutable.value.copy(loaded = true,error = "账号验证失败，请检查网络或重新登录；本地番剧仍可使用") }
        finally { mutable.value = mutable.value.copy(checking = false) }
    }
    suspend fun login(network: AnimeNetwork,session: AnimeBangumiSession) = animeAccountSyncMutex.withLock {
        val profile = animeBangumiProfile(network,session)
        withContext(Dispatchers.IO) { secrets.update {
            session.save(it); it.put("bangumiProfile",profile.json())
            // 更换账号不能继承上一账号的自动写入授权。
            it.put("automaticBangumi",false)
        }
            // 加密写入后立即发布状态；返回主线程时若取消，两个账号入口仍需看到已提交的事实。
            mutable.value = AnimeBangumiAccountState(true,profile,session.mode)
        }
    }
    suspend fun logout() = animeAccountSyncMutex.withLock {
        withContext(Dispatchers.IO) { secrets.update { j ->
            listOf("bangumiMode","bangumiCookie","bangumiUserAgent","bangumiProfile","token").forEach(j::remove)
            j.put("automaticBangumi",false)
        }
            mutable.value = AnimeBangumiAccountState(loaded = true)
        }
    }
    /** 串行读取已保存凭据，退出/换账号不能与旧账号同步交错。 */
    suspend fun <T> withSession(block: suspend (AnimeBangumiSession) -> T): T = animeAccountSyncMutex.withLock {
        block(requireNotNull(withContext(Dispatchers.IO) { AnimeBangumiSession.saved(secrets.read()) }) { "请先在我的页面登录 Bangumi" })
    }
    companion object {
        @Volatile private var instance: AnimeBangumiAccount? = null
        fun getInstance(context: Context) = instance ?: synchronized(this) { instance ?: AnimeBangumiAccount(context.applicationContext).also { instance = it } }
    }
}

internal val animeBangumiBrowserSites = listOf("https://bgm.tv/","https://bangumi.tv/","https://chii.in/","https://next.bgm.tv/")
internal suspend fun animeBrowserBangumiSession(context: Context,site: String): AnimeBangumiSession = withContext(Dispatchers.Main.immediate) {
    require(site in animeBangumiBrowserSites) { "不支持的 Bangumi 站点" }
    val ids = synchronized(StandardBrowserSessionTools.sessionOrderLock) { StandardBrowserSessionTools.sessionOrder.toList() }
    val ordered = (listOfNotNull(StandardBrowserSessionTools.activeSessionId) + ids.asReversed()).distinct()
    val session = ordered.mapNotNull { StandardBrowserSessionTools.sessions[it] }.firstOrNull {
        it.profile == WebSessionProfile.NORMAL && runCatching { it.currentUrl.toHttpUrl().host == site.toHttpUrl().host }.getOrDefault(false)
    }
    val ua = session?.appliedUserAgent?.takeIf(String::isNotBlank) ?: resolveWebSessionUserAgent(
        WebSessionBrowserSettingsStore.getInstance(context).state.value,site,null).userAgent
    AnimeBangumiSession.cookie(android.webkit.CookieManager.getInstance().getCookie(site).orEmpty(),ua)
}
