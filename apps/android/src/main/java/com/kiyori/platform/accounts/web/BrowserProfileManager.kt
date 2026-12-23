package com.kiyori.platform.accounts.web

import android.content.Context
import android.util.AtomicFile
import com.kiyori.capability.accounts.AccountProduct
import com.kiyori.capability.accounts.ProductRegistry
import com.kiyori.platform.accounts.secure.AndroidKeystoreRegistrationCipher
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A slot is a browser profile, never evidence of login or an inference grant. */
@Serializable
internal data class WebSlot(
    val product: String,
    val id: String,
    val note: String,
    val profile: String? = null,
) {
    val profileName: String? get() = profile?.let { "kiyori_${product.lowercase()}_$it" }
}

@Serializable
internal data class WebDirectory(
    val slots: List<WebSlot> = emptyList(),
    val defaults: Map<String, String> = emptyMap(),
    val current: Map<String, String> = emptyMap(),
) {
    init {
        require(slots.all { slot ->
            ProductRegistry.web(slot.product) != null && UUID.fromString(slot.id).toString() == slot.id &&
                (slot.profile == null || UUID.fromString(slot.profile).toString() == slot.profile)
        })
        require(slots.distinctBy { it.id }.size == slots.size)
        val profiles = slots.mapNotNull { it.profileName }
        require(profiles.distinct().size == profiles.size)
        require(listOf(defaults, current).all { pointers ->
            pointers.all { (product, id) -> slots.any { it.product == product && it.id == id && it.profile != null } }
        })
    }

    fun replace(slot: WebSlot) = copy(slots = slots.map { if (it.id == slot.id) slot else it })

    fun clear(slot: WebSlot, remove: Boolean): WebDirectory {
        require(slot in slots)
        return copy(
            slots = if (remove) slots - slot else slots.map { if (it == slot) it.copy(profile = null) else it },
            defaults = defaults.filterValues { it != slot.id },
            current = current.filterValues { it != slot.id },
        )
    }
}

/** WebView alone owns cookies and storage. Only opaque references and local labels enter this file. */
internal class BrowserProfileManager private constructor(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts/web_spaces.v1"))
    private val cipher = AndroidKeystoreRegistrationCipher("kiyori.web.spaces.v1")
    private val aad = "kiyori:web-spaces:1:${context.packageName}".encodeToByteArray()
    private val mutex = Mutex()
    private val state = MutableStateFlow<WebDirectory?>(null)
    val directory = state.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (state.value == null) {
                state.value = if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
                    Json.decodeFromString<WebDirectory>(cipher.decrypt(aad, file.readFully()).decodeToString())
                } else WebDirectory()
            }
        }
    }

    private suspend fun change(block: suspend (WebDirectory) -> WebDirectory) =
        withContext(Dispatchers.IO + NonCancellable) {
            mutex.withLock {
                val next = block(checkNotNull(state.value))
                val bytes = cipher.encrypt(aad, Json.encodeToString(next).encodeToByteArray())
                file.baseFile.parentFile?.mkdirs()
                val out = file.startWrite()
                try {
                    out.write(bytes)
                    file.finishWrite(out)
                } catch (error: Exception) {
                    file.failWrite(out)
                    throw error
                }
                state.value = next
            }
        }

    suspend fun add(product: AccountProduct, note: String): String {
        require(product.webHost != null && note.isNotBlank())
        val id = UUID.randomUUID().toString()
        val slot = WebSlot(product.name, id, note.trim().take(40), UUID.randomUUID().toString())
        change { old ->
            val first = old.slots.none { it.product == product.name && it.profile != null }
            old.copy(
                slots = old.slots + slot,
                defaults = if (first) old.defaults + (product.name to id) else old.defaults,
                current = old.current + (product.name to id),
            )
        }
        return id
    }

    suspend fun open(slot: WebSlot) = change { old ->
        require(slot in old.slots)
        val fresh = if (slot.profile != null) slot else slot.copy(profile = UUID.randomUUID().toString())
        old.replace(fresh).copy(current = old.current + (slot.product to slot.id))
    }

    suspend fun setDefault(slot: WebSlot) = change {
        require(slot in it.slots && slot.profile != null)
        it.copy(defaults = it.defaults + (slot.product to slot.id))
    }

    suspend fun rename(slot: WebSlot, note: String) = change {
        require(slot in it.slots && note.isNotBlank())
        it.replace(slot.copy(note = note.trim().take(40)))
    }

    suspend fun clear(slot: WebSlot, remove: Boolean, deleteProfile: (String) -> Unit) = change {
        val next = it.clear(slot, remove)
        // WebKit refuses deletion while a WebView still owns the profile. Keep the entry for retry.
        slot.profileName?.let { name -> withContext(Dispatchers.Main.immediate) { deleteProfile(name) } }
        next
    }

    companion object {
        @Volatile private var instance: BrowserProfileManager? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: BrowserProfileManager(context.applicationContext).also { instance = it }
        }
    }
}
