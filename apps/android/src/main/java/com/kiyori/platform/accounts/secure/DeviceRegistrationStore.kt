package com.kiyori.platform.accounts.secure

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class StoredRegistrationRecord(
    val formatVersion: Int = 1,
    val connectionId: String,
    val providerId: String,
    val subject: String,
    val displayLabel: String,
    val maskedIdentity: String? = null,
    val workspaceLabel: String? = null,
    val issuedClientId: String? = null,
    val identityState: String = IdentityState.VERIFIED.name,
    val grantState: String = GrantState.NONE.name,
    val grantedScopes: List<String> = emptyList(),
    val healthState: String = HealthState.READY.name,
    val grantEpoch: Long = 1L,
    val tokenVersion: Long = 1L,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val idTokenNonce: String? = null,
    val expiresAtMillis: Long? = null,
    val rotationPending: Boolean = false,
    val lastVerifiedAtMillis: Long? = null,
    val isActive: Boolean = false,
    val lastReportedUsageSummary: String? = null,
)

interface RegistrationCipher {
    fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray
    fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray
}

/**
 * Hardware-backed Android Keystore AES-256-GCM cipher.
 * Never falls back to plaintext storage when the Keystore key is unavailable or invalidated.
 */
class AndroidKeystoreRegistrationCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : RegistrationCipher {
    private val secureRandom = SecureRandom()

    override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad)
        val iv = cipher.iv
        require(iv.size == GCM_IV_LENGTH) { "Unexpected GCM IV length" }
        val encrypted = cipher.doFinal(plaintext)
        return ByteArray(1 + iv.size + encrypted.size).apply {
            this[0] = FORMAT_BYTE
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(encrypted, 0, this, 1 + iv.size, encrypted.size)
        }
    }

    override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > 1 + GCM_IV_LENGTH + GCM_TAG_BYTES) { "Ciphertext truncated" }
        require(ciphertext[0] == FORMAT_BYTE) { "Unsupported ciphertext format" }
        val key = getExistingKey() ?: throw IllegalStateException("Keystore key missing or invalidated")
        val iv = ciphertext.copyOfRange(1, 1 + GCM_IV_LENGTH)
        val body = ciphertext.copyOfRange(1 + GCM_IV_LENGTH, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(body)
    }

    private fun getExistingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "kiyori_connected_services_v1_aes_gcm"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_BYTE: Byte = 1
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
    }
}

/**
 * Device-local encrypted registration store rooted in `noBackupFilesDir/connected_services/v1/`.
 * Each registration is written atomically (temp -> fsync -> rename -> reopen verify) and bound
 * via GCM AAD to `(formatVersion, packageName, providerId, connectionId)`.
 */
class DeviceRegistrationStore(
    private val storageDir: File,
    private val packageName: String,
    private val cipher: RegistrationCipher,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    constructor(context: Context) : this(
        storageDir = File(context.applicationContext.noBackupFilesDir, "connected_services/v1"),
        packageName = context.applicationContext.packageName,
        cipher = AndroidKeystoreRegistrationCipher(),
    )

    @Synchronized
    fun listByProvider(provider: ConnectionProvider): List<StoredRegistrationRecord> {
        val dir = providerDir(provider)
        if (!dir.isDirectory) return emptyList()
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(RECORD_SUFFIX) }
            .orEmpty()
            .sortedBy { it.name }
        val results = mutableListOf<StoredRegistrationRecord>()
        for (file in files) {
            val connectionId = file.name.removeSuffix(RECORD_SUFFIX)
            val record = readInternal(provider, connectionId, file)
            if (record != null) {
                results += record
            }
        }
        return results
    }

    @Synchronized
    fun read(provider: ConnectionProvider, connectionId: ConnectionId): StoredRegistrationRecord? {
        val file = recordFile(provider, connectionId.value)
        if (!file.isFile) return null
        return readInternal(provider, connectionId.value, file)
    }

    @Synchronized
    fun writeAtomic(provider: ConnectionProvider, record: StoredRegistrationRecord) {
        require(record.providerId == provider.stableId) { "Provider mismatch" }
        validateSafeId(record.connectionId)
        val dir = providerDir(provider).apply { mkdirs() }
        val target = File(dir, "${record.connectionId}$RECORD_SUFFIX")
        val temp = File(dir, "${record.connectionId}.tmp")
        val aad = buildAad(provider.stableId, record.connectionId)
        val plaintext = json.encodeToString(record).toByteArray(Charsets.UTF_8)
        val encrypted = cipher.encrypt(aad, plaintext)

        FileOutputStream(temp).use { fos ->
            fos.write(encrypted)
            fos.fd.sync()
        }
        // Preserve the previous credential if replacement fails (including storage exhaustion).
        java.nio.file.Files.move(temp.toPath(), target.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        // Re-open and verify ciphertext decrypts cleanly before returning.
        val verified = readInternal(provider, record.connectionId, target)
        check(verified != null && verified.connectionId == record.connectionId && verified.tokenVersion == record.tokenVersion) {
            "Post-write verification failed for registration ${record.connectionId}"
        }
    }

    @Synchronized
    fun delete(provider: ConnectionProvider, connectionId: ConnectionId): Boolean {
        val file = recordFile(provider, connectionId.value)
        return !file.exists() || file.delete()
    }

    @Synchronized
    fun getOrCreateInstallHostId(): String {
        storageDir.mkdirs()
        val hostFile = File(storageDir, "install_host_id.enc")
        val aad = buildAad("_install", "ext_agent_host_id")
        if (hostFile.isFile) {
            runCatching {
                String(cipher.decrypt(aad, hostFile.readBytes()), Charsets.UTF_8).trim()
            }.getOrNull()?.takeIf { it.startsWith("urn:uuid:") }?.let { return it }
        }
        val generated = "urn:uuid:${java.util.UUID.randomUUID()}"
        val encrypted = cipher.encrypt(aad, generated.toByteArray(Charsets.UTF_8))
        val tmp = File(storageDir, "install_host_id.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(encrypted)
            fos.fd.sync()
        }
        hostFile.delete()
        check(tmp.renameTo(hostFile)) { "Failed to persist install host ID" }
        return generated
    }

    private fun readInternal(
        provider: ConnectionProvider,
        connectionId: String,
        file: File,
    ): StoredRegistrationRecord? {
        return try {
            val aad = buildAad(provider.stableId, connectionId)
            val decrypted = cipher.decrypt(aad, file.readBytes())
            val parsed = json.decodeFromString<StoredRegistrationRecord>(String(decrypted, Charsets.UTF_8))
            if (parsed.connectionId != connectionId || parsed.providerId != provider.stableId) {
                quarantineCorrupted(file)
                null
            } else {
                parsed
            }
        } catch (_: Throwable) {
            quarantineCorrupted(file)
            null
        }
    }

    private fun quarantineCorrupted(file: File) {
        runCatching {
            val quarantined = File(file.parentFile, "${file.name}.quarantined")
            file.renameTo(quarantined)
        }
    }

    private fun providerDir(provider: ConnectionProvider): File =
        File(storageDir, provider.stableId)

    private fun recordFile(provider: ConnectionProvider, connectionId: String): File {
        validateSafeId(connectionId)
        return File(providerDir(provider), "$connectionId$RECORD_SUFFIX")
    }

    private fun buildAad(providerId: String, recordId: String): ByteArray =
        "kiyori:v1:$packageName:$providerId:$recordId".toByteArray(Charsets.UTF_8)

    private fun validateSafeId(id: String) {
        require(SAFE_ID_REGEX.matches(id)) { "Unsafe registration identifier" }
    }

    companion object {
        private const val RECORD_SUFFIX = ".reg.enc"
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9._-]{1,96}$")
    }
}
