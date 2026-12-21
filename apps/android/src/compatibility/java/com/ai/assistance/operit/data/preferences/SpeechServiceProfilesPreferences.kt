package com.ai.assistance.operit.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.PreferencesSchemaMigration
import com.kiyori.data.preferences.preferenceSchemaMigration
import com.kiyori.data.preferences.versionedPreferencesDataStore
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.speechServiceProfilesDataStore: DataStore<Preferences> by
    versionedPreferencesDataStore(
        name = "speech_service_profiles",
        currentVersion = 1,
    ) { appContext ->
        SpeechServiceProfilesPreferences.schemaMigration(appContext)
    }

/** Independent TTS/STT profiles with a one-time projection from legacy preferences. */
class SpeechServiceProfilesPreferences internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val legacyPreferences: SpeechServicesPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.speechServiceProfilesDataStore,
        SpeechServicesPreferences(context.applicationContext),
    )
    @Serializable
    data class TtsProfile(
        val id: String,
        val name: String,
        val serviceType: VoiceServiceFactory.VoiceServiceType,
        val httpConfig: SpeechServicesPreferences.TtsHttpConfig,
        val vitsConfig: SpeechServicesPreferences.VitsTtsPackageConfig,
        val cleanerRegexs: List<String>,
        val speechRate: Float,
        val pitch: Float,
        val createdAt: Long,
        val updatedAt: Long,
    )

    @Serializable
    data class SttProfile(
        val id: String,
        val name: String,
        val serviceType: SpeechServiceFactory.SpeechServiceType,
        val httpConfig: SpeechServicesPreferences.SttHttpConfig,
        val createdAt: Long,
        val updatedAt: Long,
    )

    data class SttProfilesSnapshot(val profiles: List<SttProfile>, val current: SttProfile)
    data class TtsProfilesSnapshot(val profiles: List<TtsProfile>, val current: TtsProfile)

    // Settings, workbench and the reader host can construct different wrappers for the same stores.
    // Keep each committed selection and its legacy projection in order across all those wrappers.
    private suspend fun <T> writeProfile(lock: Mutex, block: suspend () -> T): T =
        lock.withLock { withContext(NonCancellable) { block() } }

    companion object {
        private val ttsWrites = Mutex()
        private val sttWrites = Mutex()
        private const val LEGACY_TTS_PROFILE_ID = "legacy-tts-profile"
        private const val LEGACY_STT_PROFILE_ID = "legacy-stt-profile"
        private val TTS_PROFILES = stringPreferencesKey("tts_profiles")
        private val STT_PROFILES = stringPreferencesKey("stt_profiles")
        private val CURRENT_TTS_PROFILE_ID = stringPreferencesKey("current_tts_profile_id")
        private val CURRENT_STT_PROFILE_ID = stringPreferencesKey("current_stt_profile_id")
        internal val json = Json { ignoreUnknownKeys = true }

        internal fun schemaMigration(context: Context): PreferencesSchemaMigration =
            preferenceSchemaMigration { version, preferences ->
                require(version == 0) { "Missing speech profile migration from version $version" }
                migrateVersionZero(context.applicationContext, preferences)
            }

        private suspend fun migrateVersionZero(context: Context, preferences: MutablePreferences) {
            val legacy = SpeechServicesPreferences(context)
            val now = System.currentTimeMillis()
            val hasLegacyTtsSettings = legacy.hasStoredTtsSettings()
            val legacyTts = TtsProfile(
                id = LEGACY_TTS_PROFILE_ID,
                name = context.getString(R.string.speech_services_profile_migrated_tts),
                serviceType = legacy.ttsServiceTypeFlow.first(),
                httpConfig = legacy.ttsHttpConfigFlow.first(),
                vitsConfig = legacy.ttsVitsPackageConfigFlow.first(),
                cleanerRegexs = legacy.ttsCleanerRegexsFlow.first(),
                speechRate = legacy.ttsSpeechRateFlow.first(),
                pitch = legacy.ttsPitchFlow.first(),
                createdAt = now,
                updatedAt = now,
            )
            val defaultTts = TtsProfile(
                id = "default-tts-profile",
                name = context.getString(R.string.default_profile),
                serviceType = VoiceServiceFactory.VoiceServiceType.SIMPLE_TTS,
                httpConfig = SpeechServicesPreferences.DEFAULT_HTTP_TTS_PRESET,
                vitsConfig = SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
                cleanerRegexs = SpeechServicesPreferences.DEFAULT_TTS_CLEANER_REGEXS,
                speechRate = SpeechServicesPreferences.DEFAULT_TTS_SPEECH_RATE,
                pitch = SpeechServicesPreferences.DEFAULT_TTS_PITCH,
                createdAt = now,
                updatedAt = now,
            )
            val tts = chooseInitialTtsProfile(hasLegacyTtsSettings, legacyTts, defaultTts)
            val stt = initialSttProfile(legacy, context.getString(R.string.default_profile),
                context.getString(R.string.speech_services_profile_migrated_stt), now)
            val existingTtsProfiles = decodeTtsProfiles(preferences[TTS_PROFILES])
            val ttsProfiles = existingTtsProfiles.ifEmpty { listOf(tts) }
            val sttProfiles = decodeSttProfiles(preferences[STT_PROFILES]).ifEmpty { listOf(stt) }
            preferences[TTS_PROFILES] = json.encodeToString(ttsProfiles)
            preferences[STT_PROFILES] = json.encodeToString(sttProfiles)
            preferences[CURRENT_TTS_PROFILE_ID] = preferences[CURRENT_TTS_PROFILE_ID]
                ?.takeIf { id -> ttsProfiles.any { it.id == id } } ?: ttsProfiles.first().id
            preferences[CURRENT_STT_PROFILE_ID] = preferences[CURRENT_STT_PROFILE_ID]
                ?.takeIf { id -> sttProfiles.any { it.id == id } } ?: sttProfiles.first().id

            if (existingTtsProfiles.isEmpty() && !hasLegacyTtsSettings) {
                legacy.saveTtsSettings(
                    serviceType = tts.serviceType,
                    httpConfig = tts.httpConfig,
                    vitsConfig = tts.vitsConfig,
                    cleanerRegexs = tts.cleanerRegexs,
                    speechRate = tts.speechRate,
                    pitch = tts.pitch,
                )
            }
        }

        internal suspend fun initialSttProfile(
            legacy: SpeechServicesPreferences,
            defaultName: String,
            migratedName: String,
            now: Long,
        ): SttProfile = SttProfile(
            id = LEGACY_STT_PROFILE_ID,
            name = if (legacy.hasStoredSttSettings()) migratedName else defaultName,
            serviceType = legacy.sttServiceTypeFlow.first(),
            httpConfig = legacy.sttHttpConfigFlow.first(),
            createdAt = now, updatedAt = now,
        )

        internal fun decodeTtsProfiles(raw: String?): List<TtsProfile> =
            if (raw.isNullOrBlank()) emptyList() else json.decodeFromString(ListSerializer(TtsProfile.serializer()), raw)

        internal fun decodeSttProfiles(raw: String?): List<SttProfile> =
            if (raw.isNullOrBlank()) emptyList() else json.decodeFromString(ListSerializer(SttProfile.serializer()), raw)

        internal fun chooseInitialTtsProfile(
            hasLegacyTtsSettings: Boolean,
            legacyProfile: TtsProfile,
            defaultProfile: TtsProfile,
        ): TtsProfile = if (hasLegacyTtsSettings) legacyProfile else defaultProfile
    }

    val ttsProfilesFlow: Flow<List<TtsProfile>> = dataStore.data.map { decodeTtsProfiles(it[TTS_PROFILES]) }
    val ttsProfilesSnapshotFlow: Flow<TtsProfilesSnapshot> = dataStore.data.map { preferences ->
        val profiles = decodeTtsProfiles(preferences[TTS_PROFILES])
        TtsProfilesSnapshot(profiles, profiles.firstOrNull { it.id == preferences[CURRENT_TTS_PROFILE_ID] }
            ?: error("Current TTS profile is missing"))
    }
    val sttProfilesFlow: Flow<List<SttProfile>> = dataStore.data.map { decodeSttProfiles(it[STT_PROFILES]) }
    val sttProfilesSnapshotFlow: Flow<SttProfilesSnapshot> = dataStore.data.map { preferences ->
        val profiles = decodeSttProfiles(preferences[STT_PROFILES])
        val current = profiles.firstOrNull { it.id == preferences[CURRENT_STT_PROFILE_ID] }
            ?: error("Current STT profile is missing")
        SttProfilesSnapshot(profiles, current)
    }
    val currentTtsProfileIdFlow: Flow<String> = dataStore.data.map { it[CURRENT_TTS_PROFILE_ID].orEmpty() }
    val currentSttProfileIdFlow: Flow<String> = dataStore.data.map { it[CURRENT_STT_PROFILE_ID].orEmpty() }
    val currentTtsProfileOrNullFlow: Flow<TtsProfile?> =
        dataStore.data.map { preferences ->
            val currentId = preferences[CURRENT_TTS_PROFILE_ID].orEmpty()
            decodeTtsProfiles(preferences[TTS_PROFILES]).find { it.id == currentId }
        }
    val currentSttProfileOrNullFlow: Flow<SttProfile?> =
        dataStore.data.map { preferences ->
            val currentId = preferences[CURRENT_STT_PROFILE_ID].orEmpty()
            decodeSttProfiles(preferences[STT_PROFILES]).find { it.id == currentId }
        }

    suspend fun getCurrentTtsProfile(): TtsProfile = currentTtsProfileOrNullFlow.first()
        ?: error("Current TTS profile is missing")
    suspend fun getCurrentSttProfile(): SttProfile = currentSttProfileOrNullFlow.first()
        ?: error("Current STT profile is missing")

    suspend fun createTtsProfile(name: String, template: TtsProfile? = null): TtsProfile =
        createTtsProfileIfCurrent(name, template, expected = null)

    internal suspend fun createTtsProfileIfCurrent(
        name: String,
        template: TtsProfile?,
        expected: TtsProfile?,
    ): TtsProfile = writeProfile(ttsWrites) {
        val base = template ?: getCurrentTtsProfile()
        val now = System.currentTimeMillis()
        val profile = base.copy(
            id = UUID.randomUUID().toString(),
            name = requireName(name),
            speechRate = requirePositive(base.speechRate, "TTS speech rate"),
            pitch = requirePositive(base.pitch, "TTS pitch"),
            cleanerRegexs = base.cleanerRegexs.filter(String::isNotBlank),
            createdAt = now,
            updatedAt = now,
        )
        dataStore.edit { preferences ->
            val profiles = decodeTtsProfiles(preferences[TTS_PROFILES])
            if (expected != null) {
                check(profiles.single { it.id == preferences[CURRENT_TTS_PROFILE_ID] } == expected)
            }
            preferences[TTS_PROFILES] = json.encodeToString(profiles + profile)
            preferences[CURRENT_TTS_PROFILE_ID] = profile.id
        }
        projectTtsProfile(profile)
        profile
    }

    suspend fun updateTtsProfile(profile: TtsProfile, expectedProfile: TtsProfile? = null): TtsProfile =
        writeProfile(ttsWrites) { updateTtsProfileLocked(profile, expectedProfile) }

    private suspend fun updateTtsProfileLocked(profile: TtsProfile, expectedProfile: TtsProfile?): TtsProfile {
        val normalized = profile.copy(
            name = requireName(profile.name),
            cleanerRegexs = profile.cleanerRegexs.filter(String::isNotBlank),
            speechRate = requirePositive(profile.speechRate, "TTS speech rate"),
            pitch = requirePositive(profile.pitch, "TTS pitch"),
            updatedAt = System.currentTimeMillis(),
        )
        val committed = dataStore.edit { preferences ->
            val profiles = decodeTtsProfiles(preferences[TTS_PROFILES])
            val existing = profiles.single { it.id == normalized.id }
            if (expectedProfile != null) {
                check(existing == expectedProfile && preferences[CURRENT_TTS_PROFILE_ID] == existing.id)
            }
            val saved = normalized.copy(createdAt = existing.createdAt)
            preferences[TTS_PROFILES] = json.encodeToString(profiles.map { if (it.id == saved.id) saved else it })
        }
        val updated = decodeTtsProfiles(committed[TTS_PROFILES]).single { it.id == normalized.id }
        if (committed[CURRENT_TTS_PROFILE_ID] == updated.id) projectTtsProfile(updated)
        return updated
    }

    suspend fun createSttProfile(name: String, template: SttProfile? = null): SttProfile =
        createSttProfileIfCurrent(name, template, expected = null)

    internal suspend fun createSttProfileIfCurrent(
        name: String,
        template: SttProfile?,
        expected: SttProfile?,
    ): SttProfile = writeProfile(sttWrites) {
        val base = template ?: getCurrentSttProfile()
        val now = System.currentTimeMillis()
        val profile = base.copy(id = UUID.randomUUID().toString(), name = requireName(name), createdAt = now, updatedAt = now)
        dataStore.edit { preferences ->
            val profiles = decodeSttProfiles(preferences[STT_PROFILES])
            if (expected != null) {
                check(profiles.single { it.id == preferences[CURRENT_STT_PROFILE_ID] } == expected)
            }
            preferences[STT_PROFILES] = json.encodeToString(profiles + profile)
            preferences[CURRENT_STT_PROFILE_ID] = profile.id
        }
        projectSttProfile(profile)
        profile
    }

    suspend fun updateSttProfile(profile: SttProfile, expectedProfile: SttProfile? = null): SttProfile =
        writeProfile(sttWrites) { updateSttProfileLocked(profile, expectedProfile) }

    private suspend fun updateSttProfileLocked(profile: SttProfile, expectedProfile: SttProfile?): SttProfile {
        val normalized = profile.copy(name = requireName(profile.name), updatedAt = System.currentTimeMillis())
        val committed = dataStore.edit { preferences ->
            val profiles = decodeSttProfiles(preferences[STT_PROFILES])
            val existing = profiles.single { it.id == normalized.id }
            if (expectedProfile != null) {
                check(existing == expectedProfile && preferences[CURRENT_STT_PROFILE_ID] == existing.id)
            }
            val saved = normalized.copy(createdAt = existing.createdAt)
            preferences[STT_PROFILES] = json.encodeToString(profiles.map { if (it.id == saved.id) saved else it })
        }
        val updated = decodeSttProfiles(committed[STT_PROFILES]).single { it.id == normalized.id }
        if (committed[CURRENT_STT_PROFILE_ID] == updated.id) projectSttProfile(updated)
        return updated
    }

    suspend fun selectTtsProfile(id: String) = writeProfile(ttsWrites) {
        val committed = dataStore.edit { preferences ->
            check(decodeTtsProfiles(preferences[TTS_PROFILES]).any { it.id == id })
            preferences[CURRENT_TTS_PROFILE_ID] = id
        }
        projectTtsProfile(decodeTtsProfiles(committed[TTS_PROFILES]).single { it.id == id })
    }

    suspend fun selectSttProfile(id: String) = writeProfile(sttWrites) {
        val committed = dataStore.edit { preferences ->
            check(decodeSttProfiles(preferences[STT_PROFILES]).any { it.id == id })
            preferences[CURRENT_STT_PROFILE_ID] = id
        }
        projectSttProfile(decodeSttProfiles(committed[STT_PROFILES]).single { it.id == id })
    }

    suspend fun renameTtsProfile(id: String, name: String): TtsProfile =
        writeProfile(ttsWrites) { updateTtsProfileLocked(getTtsProfile(id).copy(name = name), null) }

    suspend fun renameSttProfile(id: String, name: String): SttProfile =
        writeProfile(sttWrites) { updateSttProfileLocked(getSttProfile(id).copy(name = name), null) }

    /** Synchronizes the legacy settings editor into the active profiles. */
    suspend fun syncFromLegacyPreferences() {
        syncTtsFromLegacyPreferences()
        writeProfile(sttWrites) {
            val stt = getCurrentSttProfile()
            updateSttProfileLocked(
                stt.copy(
                    serviceType = legacyPreferences.sttServiceTypeFlow.first(),
                    httpConfig = legacyPreferences.sttHttpConfigFlow.first(),
                ),
                expectedProfile = stt,
            )
        }
    }

    /** TTS 编辑器只同步自己的配置，不能覆盖工作台刚保存的 STT。 */
    suspend fun syncTtsFromLegacyPreferences() {
        writeProfile(ttsWrites) {
            val tts = getCurrentTtsProfile()
            updateTtsProfileLocked(
                tts.copy(
                    serviceType = legacyPreferences.ttsServiceTypeFlow.first(),
                    httpConfig = legacyPreferences.ttsHttpConfigFlow.first(),
                    vitsConfig = legacyPreferences.ttsVitsPackageConfigFlow.first(),
                    cleanerRegexs = legacyPreferences.ttsCleanerRegexsFlow.first(),
                    speechRate = legacyPreferences.ttsSpeechRateFlow.first(),
                    pitch = legacyPreferences.ttsPitchFlow.first(),
                ),
                expectedProfile = tts,
            )
        }
    }

    suspend fun deleteTtsProfile(id: String): Unit = writeProfile(ttsWrites) {
        dataStore.edit { preferences ->
            check(preferences[CURRENT_TTS_PROFILE_ID] != id) { "The active TTS profile cannot be deleted" }
            val profiles = decodeTtsProfiles(preferences[TTS_PROFILES])
            check(profiles.any { it.id == id }) { "TTS profile does not exist: $id" }
            preferences[TTS_PROFILES] = json.encodeToString(profiles.filterNot { it.id == id })
        }
    }

    suspend fun deleteSttProfile(id: String): Unit = writeProfile(sttWrites) {
        dataStore.edit { preferences ->
            check(preferences[CURRENT_STT_PROFILE_ID] != id) { "The active STT profile cannot be deleted" }
            val profiles = decodeSttProfiles(preferences[STT_PROFILES])
            check(profiles.any { it.id == id }) { "STT profile does not exist: $id" }
            preferences[STT_PROFILES] = json.encodeToString(profiles.filterNot { it.id == id })
        }
    }

    private suspend fun getTtsProfile(id: String): TtsProfile =
        ttsProfilesFlow.first().first { it.id == id }

    private suspend fun getSttProfile(id: String): SttProfile =
        sttProfilesFlow.first().first { it.id == id }

    private suspend fun projectTtsProfile(profile: TtsProfile) {
        legacyPreferences.saveTtsSettings(profile.serviceType, profile.httpConfig, profile.vitsConfig, profile.cleanerRegexs, profile.speechRate, profile.pitch)
    }

    private suspend fun projectSttProfile(profile: SttProfile) {
        legacyPreferences.saveSttSettings(profile.serviceType, profile.httpConfig)
    }

    private fun requireName(name: String): String = name.trim().also { check(it.isNotEmpty()) { "Speech profile name is empty" } }
    private fun requirePositive(value: Float, label: String): Float = value.also { check(it.isFinite() && it > 0f) { "$label must be positive" } }
}
