package com.kiyori.data.audit

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationAuditPayloadLifecycleContractTest {
    @Test
    fun `payload lifecycle lock covers every write and collection entry point`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/data/audit/ConversationAuditRepository.kt",
        ).readText()

        assertTrue(source.contains("private val payloadLifecycleLock = SuspendReadWriteLock()"))
        assertTrue(
            source
                .substringAfter("suspend fun appendEvent(")
                .substringBefore("    /**")
                .contains("payloadLifecycleLock.withReadLock"),
        )
        assertTrue(
            source
                .substringAfter("suspend fun <T> mutateAndAppendEvent(")
                .substringBefore("    /**")
                .contains("payloadLifecycleLock.withReadLock"),
        )
        assertTrue(
            source
                .substringAfter("suspend fun reviseMessage(")
                .substringBefore("    suspend fun appendThrowable(")
                .contains("payloadLifecycleLock.withReadLock"),
        )
        assertTrue(
            source
                .substringAfter("suspend fun importPortableAudit(")
                .substringBefore("    private fun validatePortableAudit(")
                .contains("payloadLifecycleLock.withReadLock"),
        )
        assertTrue(
            source
                .substringAfter("suspend fun reconstructLegacyAuditIfNeeded(")
                .substringBefore("    suspend fun getTotalStoredPayloadBytes")
                .contains("payloadLifecycleLock.withReadLock"),
        )
        val cleanup = source.substringAfter("suspend fun cleanupUnreferencedPayloads()")
        assertTrue(cleanup.substringBefore("suspend fun cleanupUnreferencedPayloads(payloadHashes")
            .contains("payloadLifecycleLock.withWriteLock"))
        assertTrue(cleanup.substringAfter("suspend fun cleanupUnreferencedPayloads(payloadHashes")
            .substringBefore("private suspend fun deleteUnreferencedPayloads")
            .contains("payloadLifecycleLock.withWriteLock"))
        assertTrue(source.contains("check(dao.deletePayloadMetadata(payload.payloadSha256) == 1)"))
    }

    private fun repositoryFile(relativePath: String): File {
        var current = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        while (true) {
            val candidate = File(current, relativePath)
            if (candidate.isFile) {
                return candidate
            }
            current = current.parentFile ?: error("Unable to locate repository file: $relativePath")
        }
    }
}
