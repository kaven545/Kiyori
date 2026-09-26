package com.ai.assistance.operit.core.player

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 加密的私有恢复现场，不参加 Android 备份；直链可能包含临时凭据。 */
internal class MusicSnapshotStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "music-session.enc"))

    @Synchronized fun write(state: MusicPlaybackState) {
        if (state.queue.isEmpty()) { file.delete(); return }
        val json = JSONObject().put("version", 1).put("index", state.index)
            .put("position", state.positionSeconds).put("volume", state.volume)
            .put("repeat", state.repeat.name).put("ended", state.ended).put("queue", JSONArray().apply {
                state.queue.forEach { item -> put(JSONObject().put("uri", item.uri)
                    .put("title", item.title).put("artist", item.artist)
                    .put("source", item.originalSource).put("type", item.originalSourceType)) }
            })
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }

    @Synchronized fun read(): MusicPlaybackState? {
        if (!file.baseFile.exists()) return null
        require(file.baseFile.length() <= 8 * 1024 * 1024) { "Music snapshot is too large" }
        val bytes = file.readFully()
        require(bytes.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        val json = JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        require(json.getInt("version") == 1)
        val array = json.getJSONArray("queue")
        require(array.length() in 1..2000)
        val queue = List(array.length()) { index ->
            val item = array.getJSONObject(index)
            PlayerMediaRequest(java.util.UUID.randomUUID().toString(), item.getString("uri"), item.getString("title"),
                source = PlayerMediaSource.MUSIC, persistPlaybackHistory = false,
                artist = item.optString("artist").takeIf { it.isNotBlank() && it != "null" },
                originalSource = item.getString("source"), originalSourceType = item.getString("type"))
        }
        val index = json.getInt("index")
        val position = json.getDouble("position")
        val volume = json.getDouble("volume")
        require(index in queue.indices && position.isFinite() && position >= 0 && volume in 0.0..1.0)
        return MusicPlaybackState(queue, index, position, MusicRepeatMode.valueOf(json.getString("repeat")), volume,
            suspended = true, ended = json.optBoolean("ended", false))
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private companion object { const val KEY_ALIAS = "kiyori.music.snapshot.v1" }
}
