package com.kiyori.platform.accounts.kiyori

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal fun accountEncode(value: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
internal fun accountDecode(value: String): ByteArray = Base64.getUrlDecoder().decode(value)
internal fun accountDigest(value: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(value)
internal fun accountDigest(value: String): String = accountEncode(accountDigest(value.toByteArray(Charsets.UTF_8)))

private fun androidKeys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

internal class AccountDeviceKey(userId: String) {
    private val alias = "kiyori.account.device.${accountDigest(userId)}"

    fun publicKey(create: Boolean): PublicKey {
        androidKeys().getCertificate(alias)?.publicKey?.let { return it }
        if (!create) throw AccountRequestException("device_key_missing")
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
        }.generateKeyPair().public
    }

    fun proof(challenge: JSONObject, purpose: String, bodyDigest: String): JSONObject {
        check(challenge.getString("purpose") == purpose)
        val nonce = challenge.getString("nonce")
        val family = challenge.getString("family_id")
        require(nonce.matches(Regex("[A-Za-z0-9_-]{43}")) && family.matches(Regex("[0-9a-f-]{36}")))
        val key = (androidKeys().getEntry(alias, null) as? KeyStore.PrivateKeyEntry)?.privateKey
            ?: throw AccountRequestException("device_key_missing")
        val signature = Signature.getInstance("SHA256withECDSA").apply {
            initSign(key)
            update("kiyori-device-proof-v1\n$purpose\n$family\n$nonce\n$bodyDigest".toByteArray(Charsets.UTF_8))
        }.sign()
        return JSONObject().put("nonce", nonce).put("signature", accountEncode(signature))
    }
}

// AtomicFile 兼容旧版 .bak 与新版 .new。无法访问文件时，不能根据 exists() == false 断言已删除。
internal fun accountFilesAbsent(base: File): Boolean =
    listOf(base, File(base.path + ".bak"), File(base.path + ".new")).all {
        Files.notExists(it.toPath(), LinkOption.NOFOLLOW_LINKS)
    }

internal class EncryptedKiyoriAccount(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts/kiyori.v1"))
    private val alias = "kiyori.account.cache.v1"
    private val aad = "Kiyori.Account.Cache.v1".toByteArray(Charsets.UTF_8)

    fun read(): JSONObject? {
        val raw = try {
            file.openRead().use {
                require(it.channel.size() in 29..48_000)
                it.readBytes()
            }
        } catch (_: java.io.FileNotFoundException) {
            return null
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, raw, 0, 12))
        cipher.updateAAD(aad)
        return JSONObject(cipher.doFinal(raw, 12, raw.size - 12).toString(Charsets.UTF_8))
    }

    fun write(value: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        check(cipher.iv.size == 12)
        cipher.updateAAD(aad)
        val bytes = cipher.iv + cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8))
        check(bytes.size <= 48_000)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    fun clear(): Boolean {
        file.delete()
        return accountFilesAbsent(file.baseFile)
    }

    private fun key(create: Boolean): SecretKey {
        (androidKeys().getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }
}

internal data class VerifiedEntitlement(
    val license: String,
    val revision: Long,
    val validUntil: Long,
    val modules: Set<String>,
    val deviceThumbprint: String,
)

internal class KiyoriTicketVerifier(trusted: String) {
    private val keys = trusted.split(',').filter(String::isNotBlank).associate { entry ->
        val parts = entry.split('=', limit = 2)
        require(parts.size == 2 && parts[0].matches(Regex("[A-Za-z0-9._-]{1,32}")))
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(accountDecode(parts[1]))) as ECPublicKey
        require(key.params.curve.field.fieldSize == 256)
        parts[0] to key
    }

    fun verify(
        compact: String, user: String, device: String, thumbprint: String, trustedEpochSeconds: Long,
        priorLicense: String? = null, priorRevision: Long = 0,
    ): VerifiedEntitlement {
        require(compact.length in 1..8192)
        val parts = compact.split('.')
        require(parts.size == 3)
        val header = JSONObject(accountDecode(parts[0]).toString(Charsets.UTF_8))
        require(header.length() == 3 && header.getString("alg") == "ES256" && header.getString("typ") == "kiyori-entitlement+jwt")
        val key = requireNotNull(keys[header.getString("kid")])
        val valid = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(key)
            update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        }.verify(standardEcdsaSignature(accountDecode(parts[2])))
        require(valid)
        val claims = JSONObject(accountDecode(parts[1]).toString(Charsets.UTF_8))
        val audience = claims.get("aud")
        require(audience == "kiyori-android-entitlements" ||
            (audience is org.json.JSONArray && audience.length() == 1 && audience.getString(0) == "kiyori-android-entitlements"))
        require(claims.getString("iss") == "kiyori-account" && claims.getInt("schema") == 1)
        require(claims.getString("sub") == user && claims.getString("device_id") == device)
        require(claims.getString("device_key_thumbprint") == thumbprint)
        val issued = claims.getLong("iat")
        val notBefore = claims.getLong("nbf")
        val expiry = claims.getLong("exp")
        require(issued in 1..trustedEpochSeconds && notBefore == issued && expiry - issued in 1..604800)
        if (expiry <= trustedEpochSeconds) throw AccountRequestException("license_expired")
        val license = claims.getString("license_id")
        val revision = claims.getLong("entitlement_revision")
        require(revision >= 1 && (license != priorLicense || revision >= priorRevision))
        val modules = claims.getJSONArray("entitlements")
        require(modules.length() in 1..32)
        return VerifiedEntitlement(
            license, revision, expiry, (0 until modules.length()).mapTo(hashSetOf()) { modules.getString(it) }, thumbprint,
        )
    }

    private fun standardEcdsaSignature(value: ByteArray): ByteArray {
        require(value.size == 64)
        fun integer(bytes: ByteArray): ByteArray {
            val signed = BigInteger(1, bytes).toByteArray()
            return byteArrayOf(0x02, signed.size.toByte()) + signed
        }
        val components = integer(value.copyOfRange(0, 32)) + integer(value.copyOfRange(32, 64))
        return byteArrayOf(0x30, components.size.toByte()) + components
    }
}
