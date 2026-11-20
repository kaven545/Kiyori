package com.kiyori.data.preferences

import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ArchivePasswordVaultTest {
    @get:Rule val temporary = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    @Test fun `ciphertext CRUD survives reopening without storing plaintext`() {
        val file = temporary.root.resolve("vault")
        val vault = ArchivePasswordVault(file) { key }
        val record = ArchivePasswordRecord(label = "test", password = "secret-123", match = "example")
        vault.save(record)
        assertFalse(file.readText(Charsets.ISO_8859_1).contains("secret-123"))
        assertEquals(listOf(record), ArchivePasswordVault(file) { key }.read())
        vault.save(record.copy(password = "changed"))
        assertEquals("changed", vault.read().single().password)
        vault.delete(record.id); assertTrue(vault.read().isEmpty())
    }
    @Test fun `tampered vault and wrong key fail without overwriting records`() {
        val file = temporary.root.resolve("vault")
        val vault = ArchivePasswordVault(file) { key }
        vault.save(ArchivePasswordRecord(label = "test", password = "secret"))
        val original = file.readBytes()
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertThrows(Exception::class.java) { ArchivePasswordVault(file) { other }.save(ArchivePasswordRecord(label = "new", password = "new")) }
        assertArrayEquals(original, file.readBytes())
        val tampered = original.clone().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        Files.write(file.toPath(), tampered)
        assertThrows(Exception::class.java) { vault.read() }
        assertArrayEquals(tampered, file.readBytes())
    }
    @Test fun `automatic remember is idempotent and matching respects filename scope`() {
        val vault = ArchivePasswordVault(temporary.root.resolve("vault")) { key }
        vault.remember("Example.zip", "scoped"); vault.remember("Example.zip", "scoped")
        assertEquals(1, vault.read().size)
        vault.save(ArchivePasswordRecord(label = "global", password = "global"))
        assertEquals(listOf("scoped", "global"), archivePasswordCandidates(vault.read(), "EXAMPLE.ZIP"))
        assertEquals(listOf("global"), archivePasswordCandidates(vault.read(), "other.zip"))
        assertFalse(vault.read().toString().contains("scoped"))
    }
    @Test fun `password tickets are opaque and single use`() {
        val ticket = ArchivePasswordTickets.put("one-shot")
        assertFalse(ticket.contains("one-shot"))
        assertEquals("one-shot", ArchivePasswordTickets.take(ticket))
        assertNull(ArchivePasswordTickets.take(ticket))
    }
    @Test fun `atomic backup is recovered instead of treating the vault as empty`() {
        val file = temporary.root.resolve("vault")
        val vault = ArchivePasswordVault(file) { key }
        val record = ArchivePasswordRecord(label = "kept", password = "saved")
        vault.save(record)
        assertTrue(file.renameTo(java.io.File(file.path + ".bak")))
        assertEquals(listOf(record), vault.read())
    }
}
