package com.kiyori.runtime.api.voice.relay

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.platform.lifecycle.MainApplicationInitialization
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * 面向同 UID 隔离进程（`:reader`）的统一 TTS 桥接 Provider。
 *
 * 主进程继续作为 [SpeechServiceProfilesPreferences] 与 [VoiceServiceFactory] 的唯一状态所有者；
 * `:reader` 通过同 UID Binder `call()` 与只读 `openAssetFile()` 直接复用 Kiyori 的全部语音配置，
 * 无需在阅读进程复制 API Key、配置存储或第二套 TTS 引擎。
 */
class KiyoriTtsBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        enforceSameUid()
        val appContext = context?.applicationContext ?: return null
        (appContext as? MainApplicationInitialization)?.initializeMainApplication()
        return when (method) {
            METHOD_LIST_PROFILES -> handleListProfiles(appContext)
            METHOD_SELECT_PROFILE -> handleSelectProfile(appContext, extras)
            METHOD_SYNTHESIZE -> handleSynthesize(appContext, extras)
            else -> null
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        enforceSameUid()
        if (mode != "r") {
            throw SecurityException("TTS bridge only supports read-only access.")
        }
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "audio") {
            throw FileNotFoundException("Invalid TTS bridge URI")
        }
        val token = segments[1]
        if (!SAFE_TOKEN_REGEX.matches(token)) {
            throw SecurityException("Invalid TTS audio token")
        }
        val appContext = context?.applicationContext ?: throw FileNotFoundException("Context unavailable")
        val dir = bridgeAudioDir(appContext)
        val file = File(dir, token)
        if (!file.exists() || !file.isFile || file.canonicalFile.parentFile != dir.canonicalFile) {
            throw FileNotFoundException("Audio file not found")
        }
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    private fun handleListProfiles(appContext: android.content.Context): Bundle = runBlocking {
        val snapshot = SpeechServiceProfilesPreferences(appContext).ttsProfilesSnapshotFlow.first()
        val array = JSONArray()
        snapshot.profiles.forEach { profile ->
            array.put(
                JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("serviceType", profile.serviceType.name)
                    put("engineTitle", OfficialTtsPresets.title(profile.serviceType))
                    put("voiceId", profile.httpConfig.voiceId)
                    put("speechRate", profile.speechRate.toDouble())
                    put("pitch", profile.pitch.toDouble())
                    put("isCurrent", profile.id == snapshot.current.id)
                    put("isSystemTts", profile.serviceType == VoiceServiceFactory.VoiceServiceType.SIMPLE_TTS)
                },
            )
        }
        Bundle().apply {
            putBoolean(KEY_OK, true)
            putString(KEY_CURRENT_PROFILE_ID, snapshot.current.id)
            putString(KEY_CURRENT_PROFILE_NAME, snapshot.current.name)
            putString(KEY_PROFILES_JSON, array.toString())
        }
    }

    private fun handleSelectProfile(appContext: android.content.Context, extras: Bundle?): Bundle = runBlocking {
        val profileId = extras?.getString(KEY_PROFILE_ID)?.trim().orEmpty()
        if (profileId.isEmpty()) {
            return@runBlocking Bundle().apply {
                putBoolean(KEY_OK, false)
                putString(KEY_ERROR, "缺少语音配置 ID")
            }
        }
        runCatching {
            SpeechServiceProfilesPreferences(appContext).selectTtsProfile(profileId)
            VoiceServiceFactory.resetInstance()
            Bundle().apply {
                putBoolean(KEY_OK, true)
                putString(KEY_CURRENT_PROFILE_ID, profileId)
            }
        }.getOrElse { error ->
            Bundle().apply {
                putBoolean(KEY_OK, false)
                putString(KEY_ERROR, KiyoriTtsRelayEngine.sanitizeError(error))
            }
        }
    }

    private fun handleSynthesize(appContext: android.content.Context, extras: Bundle?): Bundle = runBlocking {
        val text = extras?.getString(KEY_TEXT).orEmpty()
        if (text.isBlank()) {
            return@runBlocking Bundle().apply {
                putBoolean(KEY_OK, false)
                putString(KEY_ERROR, "朗读文本为空")
            }
        }
        val profileId = extras?.getString(KEY_PROFILE_ID)?.takeIf { it.isNotBlank() }
        val rate = extras?.takeIf { it.containsKey(KEY_RATE) }?.getFloat(KEY_RATE)
        val pitch = extras?.takeIf { it.containsKey(KEY_PITCH) }?.getFloat(KEY_PITCH)
        val dir = bridgeAudioDir(appContext)
        pruneOldFiles(dir)
        val token = "tts_${UUID.randomUUID().toString().replace("-", "")}.audio"
        val outFile = File(dir, token)
        runCatching {
            val result = KiyoriTtsRelayEngine.synthesizeToAudioFile(
                context = appContext,
                rawText = text,
                source = TtsRelaySource.READER,
                profileHint = profileId,
                rateOverride = rate,
                pitchOverride = pitch,
                outputFile = outFile,
                preferMp3 = false,
                rejectSimpleTtsRecursion = false,
            )
            val contentUri = "content://${appContext.packageName}$AUTHORITY_SUFFIX/audio/$token"
            Bundle().apply {
                putBoolean(KEY_OK, true)
                putString(KEY_AUDIO_URI, contentUri)
                putString(KEY_MIME_TYPE, result.mimeType)
                putString(KEY_PROFILE_ID, result.profile.id)
                putString(KEY_PROFILE_NAME, result.profile.name)
            }
        }.getOrElse { error ->
            outFile.delete()
            Bundle().apply {
                putBoolean(KEY_OK, false)
                putString(KEY_ERROR, KiyoriTtsRelayEngine.sanitizeError(error))
            }
        }
    }

    private fun bridgeAudioDir(appContext: android.content.Context): File =
        File(appContext.cacheDir, "tts_bridge").apply { mkdirs() }

    private fun pruneOldFiles(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHED_FILES)
            .forEach { runCatching { it.delete() } }
    }

    private fun enforceSameUid() {
        if (Binder.getCallingUid() != Process.myUid()) {
            throw SecurityException("TTS bridge is restricted to same-UID processes.")
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = "audio/*"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val AUTHORITY_SUFFIX = ".tts.bridge"
        const val METHOD_LIST_PROFILES = "list_profiles"
        const val METHOD_SELECT_PROFILE = "select_profile"
        const val METHOD_SYNTHESIZE = "synthesize"

        const val KEY_OK = "ok"
        const val KEY_ERROR = "error"
        const val KEY_TEXT = "text"
        const val KEY_PROFILE_ID = "profileId"
        const val KEY_PROFILE_NAME = "profileName"
        const val KEY_RATE = "rate"
        const val KEY_PITCH = "pitch"
        const val KEY_AUDIO_URI = "audioUri"
        const val KEY_MIME_TYPE = "mimeType"
        const val KEY_CURRENT_PROFILE_ID = "currentProfileId"
        const val KEY_CURRENT_PROFILE_NAME = "currentProfileName"
        const val KEY_PROFILES_JSON = "profilesJson"

        private const val MAX_CACHED_FILES = 64
        private val SAFE_TOKEN_REGEX = Regex("^[A-Za-z0-9_.-]{4,80}$")
    }
}
