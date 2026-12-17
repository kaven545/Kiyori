package com.kiyori.runtime.player

import android.util.Base64
import java.math.BigInteger
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject

/**
 * 网易云 EAPI / WEAPI 公开协议加密与请求封装（参考 kunyin NeteaseCrypto & api-enhanced）。
 * 统一经 MusicHttp（KiyoriNetworkModule.PLAYER）发送，不持有账号 Cookie。
 */
internal object MusicNeteaseCrypto {
    private val EAPI_KEY = "e82ckenh8dichen8".toByteArray(Charsets.UTF_8)
    private val WEAPI_PRESET_KEY = "0CoJUm6Qyw8W8jud".toByteArray(Charsets.UTF_8)
    private val WEAPI_IV = "0102030405060708".toByteArray(Charsets.UTF_8)
    private val RSA_PUB_KEY = BigInteger(
        "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725" +
            "152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312" +
            "ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424" +
            "d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7",
        16,
    )
    private val RSA_PUB_EXP = BigInteger("010001", 16)
    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
    private val random = SecureRandom()

    private val deviceId: String by lazy {
        buildString(52) {
            repeat(52) { append(HEX_CHARS[random.nextInt(HEX_CHARS.size)]) }
        }
    }

    private const val APP_VER = "3.1.17.204416"
    private const val VERSION_CODE = "140"
    private const val OS_VER = "Microsoft-Windows-10-Professional-build-19045-64bit"
    private const val RESOLUTION = "1920x1080"
    private const val CHANNEL = "netease"
    private const val EAPI_UA = "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)"
    private const val WEAPI_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private fun buildHeader(): JSONObject {
        val ts = System.currentTimeMillis() / 1000
        val rand = random.nextInt(10000).toString().padStart(4, '0')
        return JSONObject()
            .put("osver", OS_VER)
            .put("deviceId", deviceId)
            .put("os", "pc")
            .put("appver", APP_VER)
            .put("versioncode", VERSION_CODE)
            .put("mobilename", "")
            .put("buildver", ts.toString())
            .put("resolution", RESOLUTION)
            .put("__csrf", "")
            .put("channel", CHANNEL)
            .put("requestId", "${ts}_$rand")
    }

    private fun cookieFromHeader(header: JSONObject): String =
        header.keys().asSequence().joinToString("; ") { key -> "$key=${header.optString(key)}" }

    suspend fun eapi(path: String, data: JSONObject): JSONObject {
        val header = buildHeader()
        val payload = JSONObject(data.toString()).put("header", header)
        val encrypted = eapiEncrypt(path, payload.toString())
        val endpoint = "https://interface.music.163.com/eapi" + path.removePrefix("/api")
        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", EAPI_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Cookie", cookieFromHeader(header))
            .post(FormBody.Builder().add("params", encrypted).build())
            .build()
        return JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
    }

    suspend fun weapi(path: String, data: JSONObject): JSONObject {
        val (encParams, encSecKey) = weapiEncrypt(data.toString())
        val endpoint = "https://music.163.com/weapi" + path.removePrefix("/api")
        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", WEAPI_UA)
            .header("Referer", "https://music.163.com/")
            .header("Origin", "https://music.163.com")
            .header("Cookie", "os=pc")
            .post(FormBody.Builder().add("params", encParams).add("encSecKey", encSecKey).build())
            .build()
        return JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
    }

    internal fun eapiEncrypt(path: String, text: String): String {
        val signature = md5Hex("nobody${path}use${text}md5forencrypt")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(EAPI_KEY, "AES"))
        }
        val encrypted = cipher.doFinal("$path-36cd479b6b5-$text-36cd479b6b5-$signature".toByteArray(Charsets.UTF_8))
        return encrypted.joinToString("") { "%02X".format(it) }
    }

    internal fun weapiEncrypt(text: String): Pair<String, String> {
        val charset = "abcdefghijklmnopqrstuvwxyz0123456789"
        val secKey = buildString(16) { repeat(16) { append(charset[random.nextInt(charset.length)]) } }
        val step1 = aesCbcBase64(text, WEAPI_PRESET_KEY)
        val step2 = aesCbcBase64(step1, secKey.toByteArray(Charsets.UTF_8))
        val encSecKey = rsaEncryptHex(secKey.reversed())
        return step2 to encSecKey
    }

    private fun aesCbcBase64(text: String, key: ByteArray): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(WEAPI_IV))
        }
        return Base64.encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun rsaEncryptHex(text: String): String {
        val textBytes = text.toByteArray(Charsets.UTF_8)
        val padded = ByteArray(128)
        System.arraycopy(textBytes, 0, padded, 128 - textBytes.size, textBytes.size)
        val cipher = BigInteger(1, padded).modPow(RSA_PUB_EXP, RSA_PUB_KEY)
        return cipher.toString(16).padStart(256, '0')
    }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    internal fun encodeParam(value: String): String = URLEncoder.encode(value, "UTF-8")
}
