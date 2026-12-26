package com.kiyori.data.preferences

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kiyori.platform.util.AppLogger
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.externalHttpApiDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "external_http_api_preferences"
)

data class ExternalHttpApiConfig(
    val enabled: Boolean,
    val port: Int,
    val bearerToken: String,
    val allowLanAccess: Boolean = false,
    val intentIntegrationEnabled: Boolean = false,
    val tokenGeneration: Long = 0L
)

class ExternalHttpApiPreferences private constructor(private val context: Context) {

    private val tokenLock = Any()
    private val tokenFile = AtomicFile(File(context.noBackupFilesDir, TOKEN_FILE_NAME))
    private val cachedTokenFlow = MutableStateFlow("")
    private val cachedTokenGeneration = AtomicLong(0L)
    @Volatile
    private var tokenLoaded = false

    val enabledFlow: Flow<Boolean> =
        context.externalHttpApiDataStore.data.map { preferences ->
            preferences[KEY_ENABLED] ?: false
        }

    val portFlow: Flow<Int> =
        context.externalHttpApiDataStore.data.map { preferences ->
            preferences[KEY_PORT] ?: DEFAULT_PORT
        }

    val allowLanAccessFlow: Flow<Boolean> =
        context.externalHttpApiDataStore.data.map { preferences ->
            preferences[KEY_ALLOW_LAN_ACCESS] ?: false
        }

    val intentIntegrationEnabledFlow: Flow<Boolean> =
        context.externalHttpApiDataStore.data.map { preferences ->
            preferences[KEY_INTENT_INTEGRATION_ENABLED] ?: false
        }

    val tokenGenerationFlow: Flow<Long> =
        context.externalHttpApiDataStore.data.map { preferences ->
            val gen = preferences[KEY_TOKEN_GENERATION] ?: 0L
            cachedTokenGeneration.set(gen)
            gen
        }

    val bearerTokenFlow: Flow<String>
        get() {
            ensureTokenLoadedSync()
            return cachedTokenFlow.asStateFlow()
        }

    suspend fun setEnabled(enabled: Boolean) {
        context.externalHttpApiDataStore.edit { preferences ->
            preferences[KEY_ENABLED] = enabled
        }
    }

    suspend fun setPort(port: Int) {
        require(isValidPort(port)) { "Invalid port: $port" }
        context.externalHttpApiDataStore.edit { preferences ->
            preferences[KEY_PORT] = port
        }
    }

    suspend fun setAllowLanAccess(allow: Boolean) {
        context.externalHttpApiDataStore.edit { preferences ->
            preferences[KEY_ALLOW_LAN_ACCESS] = allow
        }
    }

    suspend fun setIntentIntegrationEnabled(enabled: Boolean) {
        context.externalHttpApiDataStore.edit { preferences ->
            preferences[KEY_INTENT_INTEGRATION_ENABLED] = enabled
        }
    }

    suspend fun ensureBearerToken(): String {
        val existing = readTokenInternal()
        if (existing.isNotBlank()) {
            return existing
        }
        val generated = generateBearerToken()
        persistTokenAndBumpGeneration(generated)
        return generated
    }

    suspend fun resetBearerToken(): String {
        val generated = generateBearerToken()
        persistTokenAndBumpGeneration(generated)
        return generated
    }

    suspend fun setBearerToken(token: String) {
        persistTokenAndBumpGeneration(token)
    }

    suspend fun getConfig(): ExternalHttpApiConfig {
        val preferences = context.externalHttpApiDataStore.data.first()
        val token = readTokenInternal(preferences)
        val generation = preferences[KEY_TOKEN_GENERATION] ?: 0L
        cachedTokenGeneration.set(generation)
        return ExternalHttpApiConfig(
            enabled = preferences[KEY_ENABLED] ?: false,
            port = preferences[KEY_PORT] ?: DEFAULT_PORT,
            bearerToken = token,
            allowLanAccess = preferences[KEY_ALLOW_LAN_ACCESS] ?: false,
            intentIntegrationEnabled = preferences[KEY_INTENT_INTEGRATION_ENABLED] ?: false,
            tokenGeneration = generation
        )
    }

    fun getConfigSync(): ExternalHttpApiConfig = runBlocking {
        getConfig()
    }

    fun getEnabled(): Boolean = runBlocking {
        enabledFlow.first()
    }

    fun getPort(): Int = runBlocking {
        portFlow.first()
    }

    fun getAllowLanAccess(): Boolean = runBlocking {
        allowLanAccessFlow.first()
    }

    fun getIntentIntegrationEnabled(): Boolean = runBlocking {
        intentIntegrationEnabledFlow.first()
    }

    fun getTokenGeneration(): Long {
        if (!tokenLoaded) {
            return getConfigSync().tokenGeneration
        }
        return cachedTokenGeneration.get()
    }

    fun getBearerToken(): String {
        ensureTokenLoadedSync()
        return cachedTokenFlow.value
    }

    private fun ensureTokenLoadedSync() {
        if (!tokenLoaded) {
            runBlocking { readTokenInternal() }
        }
    }

    private suspend fun readTokenInternal(preloadedPrefs: Preferences? = null): String {
        if (tokenLoaded) {
            return cachedTokenFlow.value
        }
        val prefs = preloadedPrefs ?: context.externalHttpApiDataStore.data.first()
        cachedTokenGeneration.set(prefs[KEY_TOKEN_GENERATION] ?: 0L)
        val migratedLegacy: String? = synchronized(tokenLock) {
            if (tokenLoaded) {
                return cachedTokenFlow.value
            }
            val encrypted = readEncryptedTokenFile()
            if (encrypted != null) {
                cachedTokenFlow.value = encrypted
                tokenLoaded = true
                null
            } else {
                val legacy = prefs[KEY_BEARER_TOKEN].orEmpty()
                if (legacy.isNotEmpty()) {
                    writeEncryptedTokenFile(legacy)
                    cachedTokenFlow.value = legacy
                    tokenLoaded = true
                    legacy
                } else {
                    cachedTokenFlow.value = ""
                    tokenLoaded = true
                    null
                }
            }
        }
        // 清理旧版明文 DataStore 中的 Bearer Token，避免其进入普通备份或快照。
        if (migratedLegacy != null || prefs.contains(KEY_BEARER_TOKEN)) {
            context.externalHttpApiDataStore.edit { mutable ->
                mutable.remove(KEY_BEARER_TOKEN)
            }
        }
        return cachedTokenFlow.value
    }

    private suspend fun persistTokenAndBumpGeneration(token: String) {
        synchronized(tokenLock) {
            writeEncryptedTokenFile(token)
            cachedTokenFlow.value = token
            tokenLoaded = true
        }
        var nextGeneration = 1L
        context.externalHttpApiDataStore.edit { preferences ->
            preferences.remove(KEY_BEARER_TOKEN)
            val current = preferences[KEY_TOKEN_GENERATION] ?: 0L
            nextGeneration = current + 1L
            preferences[KEY_TOKEN_GENERATION] = nextGeneration
        }
        cachedTokenGeneration.set(nextGeneration)
    }

    private fun getOrCreateKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "External HTTP bearer keystore key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    private fun readEncryptedTokenFile(): String? {
        if (!tokenFile.baseFile.exists() && !File(tokenFile.baseFile.path + ".bak").exists()) {
            return null
        }
        return try {
            val raw = tokenFile.openRead().use { it.readBytes() }
            if (raw.size < 1 + GCM_IV_LENGTH + 16 || raw[0] != STORAGE_VERSION) {
                AppLogger.w(TAG, "Encrypted bearer token record has unexpected format")
                return null
            }
            val iv = raw.copyOfRange(1, 1 + GCM_IV_LENGTH)
            val ciphertext = raw.copyOfRange(1 + GCM_IV_LENGTH, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(create = false), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(KEY_ALIAS.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            AppLogger.e(TAG, "operation ExternalHttpApiPreferences failed type=${e.javaClass.simpleName}")
            null
        }
    }

    private fun writeEncryptedTokenFile(token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(create = true))
        cipher.updateAAD(KEY_ALIAS.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val output = tokenFile.startWrite()
        try {
            output.write(byteArrayOf(STORAGE_VERSION))
            output.write(iv)
            output.write(ciphertext)
            output.flush()
            tokenFile.finishWrite(output)
        } catch (e: Exception) {
            tokenFile.failWrite(output)
            throw e
        }
    }

    companion object {
        private const val TAG = "ExternalHttpApiPrefs"
        const val DEFAULT_PORT = 18094
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "kiyori_external_http_bearer_v1"
        private const val TOKEN_FILE_NAME = "external_http_bearer.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val STORAGE_VERSION: Byte = 1
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128

        private val secureRandom = SecureRandom()

        private val KEY_ENABLED = booleanPreferencesKey("external_http_api_enabled")
        private val KEY_PORT = intPreferencesKey("external_http_api_port")
        private val KEY_BEARER_TOKEN = stringPreferencesKey("external_http_api_bearer_token")
        private val KEY_ALLOW_LAN_ACCESS = booleanPreferencesKey("external_http_api_allow_lan")
        private val KEY_INTENT_INTEGRATION_ENABLED = booleanPreferencesKey("external_intent_integration_enabled")
        private val KEY_TOKEN_GENERATION = longPreferencesKey("external_http_api_token_generation")

        @Volatile
        private var INSTANCE: ExternalHttpApiPreferences? = null

        fun getInstance(context: Context): ExternalHttpApiPreferences {
            return INSTANCE ?: synchronized(this) {
                val instance = ExternalHttpApiPreferences(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }

        fun isValidPort(port: Int): Boolean {
            return port in 1..65535
        }

        private fun generateBearerToken(): String {
            val bytes = ByteArray(24)
            secureRandom.nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
