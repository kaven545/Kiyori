package com.kiyori.platform.engines

import com.kiyori.platform.accounts.secure.RegistrationCipher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationChoiceTest {
    @get:Rule val root = TemporaryFolder()
    private val cipher = object : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray) = aad + plaintext
        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray {
            check(ciphertext.take(aad.size) == aad.toList())
            return ciphertext.copyOfRange(aad.size, ciphertext.size)
        }
    }

    @Test fun settingsAreBoundToChatRevisionAndRestoreGeneration() {
        val store = LocalEngineLinkStore(root.root, "test", cipher)
        val native = DefaultEnginePreference(configId = "cfg", modelIndex = 2, modelId = "local")
        val codex = DefaultEnginePreference("codex", "chatgpt_plan", "reg", modelId = "test", grantEpoch = 7)
        val selected = store.select("a/b", 0, native)
        store.select("b", 0, codex)
        assertEquals(selected, store.choice("a/b"))
        assertEquals(codex.copy(revision = 1), store.choice("b"))
        assertNull(store.readDefaultPreference().modelId)
        assertThrows(IllegalStateException::class.java) { store.select("b", 0, native) }
        assertEquals(2L, store.select("b", 1, native).revision)
        store.rotateRestoreGeneration()
        assertNull(store.choice("b"))
        assertNull(store.choice("a/b"))
    }
}
