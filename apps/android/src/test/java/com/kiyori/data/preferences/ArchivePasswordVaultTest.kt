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

    @Test fun `multi-keyword matching, pinning, batch import, batch delete, and password generator work cleanly`() {
        val file = temporary.root.resolve("vault_enhanced")
        val vault = ArchivePasswordVault(file) { key }

        val parsed = parseBatchArchivePasswordLines(
            """
            # 注释行应被跳过
            123456
            工作备份 | Work#2026 | 备份, 归档 | 年度资料
            工作备份重复 | Work#2026 | 备份, 归档
            """.trimIndent(),
            nowMillis = 1000L,
        )
        assertEquals(3, parsed.size)

        val imported = vault.saveBatch(parsed, skipDuplicates = true)
        assertEquals(2, imported.addedCount)
        assertEquals(1, imported.skippedDuplicateCount)
        assertEquals(2, imported.records.size)

        val globalRecord = imported.records.first { it.match.isBlank() }
        val scopedRecord = imported.records.first { it.match.isNotBlank() }
        assertEquals("年度资料", scopedRecord.note)

        val pinnedAfterToggle = vault.togglePin(globalRecord.id, nowMillis = 2000L)
        assertTrue(pinnedAfterToggle.first { it.id == globalRecord.id }.pinned)

        // 指定文件名命中优先于全局通用，即使全局项已置顶。
        val matched = matchArchivePasswordRecords(pinnedAfterToggle, "项目归档_v2.7z")
        assertEquals(listOf(scopedRecord.id, globalRecord.id), matched.map { it.id })
        assertEquals(listOf("Work#2026", "123456"), archivePasswordCandidates(pinnedAfterToggle, "项目归档_v2.7z"))

        val remaining = vault.deleteMany(setOf(scopedRecord.id))
        assertEquals(listOf(globalRecord.id), remaining.map { it.id })

        val generated = generateStrongArchivePassword(16, includeSymbols = true)
        assertEquals(16, generated.length)
        assertEquals(ArchivePasswordStrength.STRONG, evaluateArchivePasswordStrength(generated))
        assertEquals(ArchivePasswordStrength.WEAK, evaluateArchivePasswordStrength("123"))
    }
}
