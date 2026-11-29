package io.legado.app.embedded

import android.content.Context
import android.net.Uri
import android.os.Bundle
import io.legado.app.domain.model.readaloud.ReadAloudEngineSelection
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.utils.GSON
import java.io.File
import org.json.JSONArray

data class KiyoriTtsProfileInfo(
    val id: String,
    val name: String,
    val serviceType: String,
    val engineTitle: String,
    val voiceId: String,
    val speechRate: Float,
    val pitch: Float,
    val isCurrent: Boolean,
    val isSystemTts: Boolean,
)

data class KiyoriTtsCatalog(
    val currentProfileId: String,
    val currentProfileName: String,
    val profiles: List<KiyoriTtsProfileInfo>,
)

/**
 * `:reader` 隔离进程访问主进程 Kiyori 统一 TTS 的同 UID 轻量桥接。
 *
 * 与 [ReaderProxyBridge] 采用相同的同 UID 非导出 `ContentProvider` 机制：
 * - 不在 `:reader` 复制凭据、DataStore 或第二套语音引擎；
 * - 朗读合成、试听与缓存管理均直接复用主进程 `SpeechServiceProfilesPreferences` + `VoiceServiceFactory`。
 */
object ReaderTtsBridge {
    private const val AUTHORITY_SUFFIX = ".tts.bridge"
    private const val METHOD_LIST_PROFILES = "list_profiles"
    private const val METHOD_SELECT_PROFILE = "select_profile"
    private const val METHOD_SYNTHESIZE = "synthesize"

    private const val KEY_OK = "ok"
    private const val KEY_ERROR = "error"
    private const val KEY_TEXT = "text"
    private const val KEY_PROFILE_ID = "profileId"
    private const val KEY_RATE = "rate"
    private const val KEY_PITCH = "pitch"
    private const val KEY_AUDIO_URI = "audioUri"
    private const val KEY_CURRENT_PROFILE_ID = "currentProfileId"
    private const val KEY_CURRENT_PROFILE_NAME = "currentProfileName"
    private const val KEY_PROFILES_JSON = "profilesJson"

    fun listProfiles(context: Context): KiyoriTtsCatalog? {
        val ctx = context.applicationContext ?: context
        val uri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        val bundle = runCatching {
            ctx.contentResolver.call(uri, METHOD_LIST_PROFILES, null, null)
        }.getOrNull() ?: return null
        if (!bundle.getBoolean(KEY_OK, false)) return null
        val currentId = bundle.getString(KEY_CURRENT_PROFILE_ID).orEmpty()
        val currentName = bundle.getString(KEY_CURRENT_PROFILE_NAME).orEmpty()
        val rawJson = bundle.getString(KEY_PROFILES_JSON).orEmpty()
        val profiles = buildList {
            if (rawJson.isNotBlank()) {
                runCatching {
                    val array = JSONArray(rawJson)
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        add(
                            KiyoriTtsProfileInfo(
                                id = obj.optString("id"),
                                name = obj.optString("name"),
                                serviceType = obj.optString("serviceType"),
                                engineTitle = obj.optString("engineTitle"),
                                voiceId = obj.optString("voiceId"),
                                speechRate = obj.optDouble("speechRate", 1.0).toFloat(),
                                pitch = obj.optDouble("pitch", 1.0).toFloat(),
                                isCurrent = obj.optBoolean("isCurrent", false),
                                isSystemTts = obj.optBoolean("isSystemTts", false),
                            ),
                        )
                    }
                }
            }
        }
        return KiyoriTtsCatalog(
            currentProfileId = currentId,
            currentProfileName = currentName,
            profiles = profiles,
        )
    }

    fun selectProfile(context: Context, profileId: String): Boolean {
        val ctx = context.applicationContext ?: context
        val uri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        val extras = Bundle().apply { putString(KEY_PROFILE_ID, profileId) }
        return runCatching {
            ctx.contentResolver.call(uri, METHOD_SELECT_PROFILE, null, extras)
                ?.getBoolean(KEY_OK, false) == true
        }.getOrDefault(false)
    }

    /**
     * 通过主进程统一语音引擎合成单句到 [outputFile]。
     * 返回 `Result.success(true)` 表示已写入有效音频，失败返回脱敏错误原因。
     */
    fun synthesizeToFile(
        context: Context,
        text: String,
        outputFile: File,
        profileId: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
    ): Result<Boolean> {
        val ctx = context.applicationContext ?: context
        val uri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        val extras = Bundle().apply {
            putString(KEY_TEXT, text)
            profileId?.takeIf { it.isNotBlank() }?.let { putString(KEY_PROFILE_ID, it) }
            rate?.let { putFloat(KEY_RATE, it) }
            pitch?.let { putFloat(KEY_PITCH, it) }
        }
        val response = runCatching {
            ctx.contentResolver.call(uri, METHOD_SYNTHESIZE, null, extras)
        }.getOrElse { return Result.failure(it) }
            ?: return Result.failure(IllegalStateException("无法连接 Kiyori 主进程语音服务"))

        if (!response.getBoolean(KEY_OK, false)) {
            val message = response.getString(KEY_ERROR)?.takeIf { it.isNotBlank() } ?: "Kiyori 语音合成失败"
            return Result.failure(IllegalStateException(message))
        }
        val audioUriString = response.getString(KEY_AUDIO_URI).orEmpty()
        if (audioUriString.isBlank()) {
            return Result.failure(IllegalStateException("Kiyori 语音未返回有效音频地址"))
        }
        return runCatching {
            outputFile.parentFile?.mkdirs()
            val audioUri = Uri.parse(audioUriString)
            ctx.contentResolver.openAssetFileDescriptor(audioUri, "r")?.use { afd ->
                afd.createInputStream().use { input ->
                    outputFile.outputStream().buffered().use { output ->
                        input.copyTo(output)
                    }
                }
            } ?: error("无法读取 Kiyori 语音音频流")
            outputFile.exists() && outputFile.length() > 0L
        }
    }

    fun engineSelectionJson(profileId: String = "", displayName: String = "Kiyori 统一语音"): String =
        GSON.toJson(
            ReadAloudEngineSelection(
                engineType = ReadAloudVoice.ENGINE_KIYORI,
                engineId = profileId,
                speakerId = "",
                displayName = displayName,
            ),
        )
}
