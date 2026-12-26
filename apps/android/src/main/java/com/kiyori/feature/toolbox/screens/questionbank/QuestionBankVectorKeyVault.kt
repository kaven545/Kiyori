package com.kiyori.feature.toolbox.screens.questionbank

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Device-bound Keystore AES-GCM vault for the Question Bank semantic embedding API key.
 * Stored exclusively in `noBackupFilesDir` so embedding credentials never enter SQLite study data
 * or system cloud/device backups.
 */
internal class QuestionBankVectorKeyVault(context: Context) {
    private val lock = Any()
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, FILE_NAME))

    fun readKey(): String = synchronized(lock) {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
            return@synchronized ""
        }
        try {
            val raw = file.openRead().use { it.readBytes() }
            if (raw.size < 1 + GCM_IV_LENGTH + 16 || raw[0] != STORAGE_VERSION) {
                return@synchronized ""
            }
            val iv = raw.copyOfRange(1, 1 + GCM_IV_LENGTH)
            val ciphertext = raw.copyOfRange(1 + GCM_IV_LENGTH, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(create = false), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(KEY_ALIAS.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "operation QuestionBankVectorKeyVault failed type=${e.javaClass.simpleName}")
            ""
        }
    }

    fun writeKey(apiKey: String) = synchronized(lock) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            file.delete()
            return@synchronized
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(create = true))
        cipher.updateAAD(KEY_ALIAS.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val output = file.startWrite()
        try {
            output.write(byteArrayOf(STORAGE_VERSION))
            output.write(iv)
            output.write(ciphertext)
            output.flush()
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    private fun getOrCreateKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "QuestionBank vector keystore key is unavailable" }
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

    companion object {
        private const val TAG = "QbVectorKeyVault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "kiyori_qb_vector_key_v1"
        private const val FILE_NAME = "question_bank_vector_key.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val STORAGE_VERSION: Byte = 1
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
    }
}
