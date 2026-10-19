package com.kiyori.platform.accounts.doubao

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.webkit.CookieManager
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.runtime.api.speech.SpeechHttpTranscription
import java.io.File
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class DoubaoAccount(val name: String, val verifiedAt: Long)

/** STT、TTS 与账号页共用；StateFlow 永不包含 Cookie，凭据不进入备份或导出。 */
internal class DoubaoAccountRepository private constructor(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts/doubao.v1"))
    private val mutex = Mutex()
    private val state = MutableStateFlow<DoubaoAccount?>(null)
    val account = state.asStateFlow()
    private var loaded = false
    private var cookie: String? = null
    private val client = OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.AI_SERVICES)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()

    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { loadLocked() } }
    suspend fun credential(): String? = withContext(Dispatchers.IO) { mutex.withLock { loadLocked(); cookie } }
    suspend fun login(raw: String) = withContext(Dispatchers.IO) {
        val normalized = parseDoubaoCookie(raw)
        mutex.withLock {
            val request = Request.Builder().url("https://www.doubao.com/passport/account/info/v2/?aid=497858")
                .header("Cookie", normalized).header("User-Agent", USER_AGENT).build()
            val result = try {
                JSONObject(SpeechHttpTranscription.readText(client, request, maxBytes = 512 * 1024L))
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { error("豆包账号验证请求失败，请检查网络后重试") }
            val data = result.optJSONObject("data")
            check(result.optString("message") == "success" && data != null && !data.optBoolean("is_visitor_account", true)
                && data.optString("user_id").isNotBlank() && data.optLong("user_id", 0) > 0) { "豆包登录已失效或仍是游客，请重新登录" }
            val name = data.optString("name").ifBlank { "豆包账号" }.take(80)
            val verified = DoubaoAccount(name, System.currentTimeMillis())
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                write(JSONObject().put("cookie", normalized).put("name", verified.name).put("verifiedAt", verified.verifiedAt))
                cookie = normalized; state.value = verified; loaded = true
                com.kiyori.runtime.api.voice.VoiceServiceFactory.resetInstance()
            }
        }
    }
    suspend fun importBrowser() {
        val raw = withContext(Dispatchers.Main.immediate) { CookieManager.getInstance().getCookie("https://www.doubao.com/").orEmpty() }
        check(raw.isNotBlank()) { "未找到豆包登录信息，请先在 Kiyori 普通浏览模式完成登录" }
        login(raw)
    }
    suspend fun logout() = withContext(Dispatchers.IO) {
        mutex.withLock {
            withContext(NonCancellable) {
                file.delete()
                check(!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) { "移除豆包账号失败" }
                cookie = null; state.value = null; loaded = true
                com.kiyori.runtime.api.voice.VoiceServiceFactory.resetInstance()
            }
        }
    }
    private fun loadLocked() {
        if (loaded) return
        if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
            try {
                val bytes = file.openRead().use { input -> require(input.channel.size() in 29..65536); input.readBytes() }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                cipher.updateAAD(AAD)
                val json = JSONObject(cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8))
                cookie = parseDoubaoCookie(json.getString("cookie"))
                state.value = DoubaoAccount(json.getString("name"), json.getLong("verifiedAt"))
            } catch (failure: Exception) { error("无法读取本机加密豆包账号，请移除后重新登录") }
        }
        loaded = true
    }
    private fun write(json: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true)); cipher.updateAAD(AAD)
        val payload = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        check(file.baseFile.parentFile!!.let { it.isDirectory || it.mkdirs() }) { "无法创建账号目录" }
        val output = file.startWrite()
        try { output.write(payload); file.finishWrite(output) }
        catch (failure: Exception) { file.failWrite(output); error("豆包账号保存失败，原有账号保持不变") }
    }
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "账号密钥不可用" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36"
        private const val ALIAS = "kiyori.doubao.account.v1"
        private val AAD = "Kiyori.Doubao.Account.v1".toByteArray(Charsets.UTF_8)
        @Volatile private var instance: DoubaoAccountRepository? = null
        fun getInstance(context: Context): DoubaoAccountRepository = instance ?: synchronized(this) {
            instance ?: DoubaoAccountRepository(context.applicationContext).also { instance = it }
        }
    }
}

internal fun parseDoubaoCookie(raw: String): String {
    val input = raw.trim().removePrefix("Cookie:").trim()
    require(input.length in 1..32768 && input.none { it.code < 32 || it.code == 127 }) { "Cookie 格式无效或超过大小上限" }
    val fields = linkedMapOf<String, String>()
    input.split(';').filter(String::isNotBlank).forEach { field ->
        val name = field.substringBefore('=').trim()
        val value = field.substringAfter('=', "").trim()
        require(name.matches(Regex("[A-Za-z0-9_\\-]+")) && value.isNotBlank() && !fields.containsKey(name)) { "Cookie 字段无效或重复" }
        // 排除页面性能/行为统计 Cookie，保留服务所需的登录和设备字段。
        if (!name.startsWith("hook_slardar_") && !name.startsWith("_ga") && !name.startsWith("_gid")) fields[name] = value
    }
    require(!fields["sessionid"].isNullOrBlank() || !fields["sessionid_ss"].isNullOrBlank()) { "Cookie 缺少豆包 sessionid 登录信息" }
    return fields.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
