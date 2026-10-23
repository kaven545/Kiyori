package com.kiyori.runtime.browser.browser

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class BrowserTranslationProvider(val label: String, val endpoint: String, val help: String) {
    LIBRE("LibreTranslate（自建免费 / 托管）", "https://libretranslate.com/translate", "https://docs.libretranslate.com/guides/api_usage/"),
    BAIDU("百度通用翻译", "https://fanyi-api.baidu.com/api/trans/vip/translate", "https://fanyi-api.baidu.com/doc/21"),
    DEEPL_FREE("DeepL API Free", "https://api-free.deepl.com/v2/translate", "https://developers.deepl.com/docs/getting-started/auth"),
    DEEPL_PRO("DeepL API Pro", "https://api.deepl.com/v2/translate", "https://developers.deepl.com/docs/getting-started/auth"),
    MICROSOFT("Microsoft Translator", "https://api.cognitive.microsofttranslator.com/translate", "https://learn.microsoft.com/azure/ai-services/translator/text-translation/quickstart/rest-api"),
    MODEL("大模型 · Chat Completions", "", "https://platform.openai.com/docs/api-reference/chat/create"),
    DEEPSEEK("DeepSeek · deepseek-flash", "https://api.deepseek.com/chat/completions", "https://api-docs.deepseek.com/zh-cn/api/create-chat-completion"),
}

internal data class BrowserTranslationConfig(
    val provider: BrowserTranslationProvider = BrowserTranslationProvider.LIBRE,
    val endpoint: String = BrowserTranslationProvider.LIBRE.endpoint,
    val key: String = "",
    val appId: String = "",
    val region: String = "",
    val model: String = "",
    val source: String = "auto",
    val target: String = "zh-Hans",
)

/** 独立翻译配置只存 no-backup；失败保持可见，不能用空配置覆盖无法解密的配置。 */
internal class BrowserTranslationConfigStore(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "browser-translation-v1.enc"))
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "${contextPackage}-browser-translation-v1"
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private val contextPackage = context.applicationContext.packageName

    private fun read(): JSONObject? {
        // AtomicFile 的旧备份可能是中断写入后的唯一已提交版本，必须交给 openRead 恢复。
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        val bytes = file.readFully()
        require(bytes.size > 28) { "翻译配置文件损坏" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
    }

    private fun decode(root: JSONObject?, provider: BrowserTranslationProvider?): BrowserTranslationConfig {
            val selected = provider ?: root?.getString("selected")?.let(BrowserTranslationProvider::valueOf) ?: BrowserTranslationProvider.LIBRE
            val json = root?.getJSONObject("profiles")?.optJSONObject(selected.name)
                ?: return BrowserTranslationConfig(provider = selected, endpoint = selected.endpoint, model = if (selected == BrowserTranslationProvider.DEEPSEEK) "deepseek-flash" else "")
            return BrowserTranslationConfig(BrowserTranslationProvider.valueOf(json.getString("provider")), json.getString("endpoint"),
                json.getString("key"), json.getString("appId"), json.getString("region"), json.getString("model"), json.getString("source"), json.getString("target"))
    }

    suspend fun load(provider: BrowserTranslationProvider? = null): BrowserTranslationConfig = withContext(Dispatchers.IO) {
        synchronized(lock) { decode(read(), provider) }
    }

    // 自动翻译必须基于用户实际保存的选择，不能把空配置当作向默认公共主机发送正文的授权。
    suspend fun loadSaved(): BrowserTranslationConfig? = withContext(Dispatchers.IO) {
        synchronized(lock) { read()?.let { decode(it, null) } }
    }

    suspend fun save(config: BrowserTranslationConfig) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val json = JSONObject().put("provider", config.provider.name).put("endpoint", config.endpoint).put("key", config.key)
                .put("appId", config.appId).put("region", config.region).put("model", config.model).put("source", config.source).put("target", config.target)
            val root = read() ?: JSONObject().put("profiles", JSONObject())
            root.put("selected", config.provider.name).getJSONObject("profiles").put(config.provider.name, json)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            val bytes = cipher.iv + cipher.doFinal(root.toString().toByteArray(Charsets.UTF_8))
            val output = file.startWrite()
            try { output.write(bytes); file.finishWrite(output) } catch (error: Exception) { file.failWrite(output); throw error }
        }
    }
    suspend fun clear() = withContext(Dispatchers.IO) { synchronized(lock) { file.delete() } }
    companion object { private val lock = Any() }
}
