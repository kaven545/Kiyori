package com.kiyori.data.backup

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Shared by immediate rollback and startup replay while the maintenance barrier is held. */
internal object RestoreCommitProtocol {
    private data class Replacement(val entry: RestoreJournalEntry, val backup: File, val wasPresent: Boolean)

    private fun Replacement.verifyTarget() {
        if (wasPresent) verifyPlacement(entry) else requireAbsent(File(entry.targetPath))
    }

    private data class RollbackPlan(
        val replacements: List<Replacement>,
        val preserved: List<RestoreJournalEntry>,
        val additions: List<RestoreJournalEntry>,
        val absentTargets: List<File>
    )

    /** Capture identity from the controlled source, never from a file found later at the target. */
    private fun placementEvidence(entry: RestoreJournalEntry, source: File): RestoreJournalEntry {
        check(entry.placedSha256 == null && entry.placedSizeBytes == null)
        if (entry.existedBefore && !entry.backupVerified) throw IOException("Unconfirmed original backup")
        if (!regularFileOrAbsent(source)) throw IOException("Missing staged source: ${source.name}")
        val size = source.length()
        val digest = RestoreTransactionRecovery.sha256Hex(source)
        return entry.copy(placedSha256 = digest, placedSizeBytes = size)
    }

    fun placeDatabasePart(
        entry: RestoreJournalEntry,
        source: File,
        move: (File, File) -> Unit
    ): RestoreJournalEntry {
        val placed = placementEvidence(entry, source)
        val target = File(entry.targetPath)
        requireAbsent(target)
        move(source, target)
        verifyPlacement(placed)
        return placed
    }

    fun placeSnapshotFile(entry: RestoreJournalEntry, source: File): RestoreJournalEntry {
        val placed = placementEvidence(entry, source)
        val target = File(entry.targetPath)
        val scratch = File.createTempFile(".restore_", ".tmp", target.parentFile)
        try {
            RestoreTransactionRecovery.copyWithSync(source, scratch)
            verifyPlacement(placed, scratch)
            // RawSnapshot can span volumes. Avoid truncating a live file on a failed copy.
            if (entry.existedBefore) {
                requireOriginal(entry)
                atomicallyReplaceDatabaseFile(scratch, target)
            } else {
                requireAbsent(target)
                Files.move(scratch.toPath(), target.toPath())
            }
            verifyPlacement(placed)
            return placed
        } finally {
            scratch.delete()
        }
    }

    fun requireOriginal(entry: RestoreJournalEntry, target: File = File(entry.targetPath)) {
        if (!matchesOriginal(target, entry)) throw IOException("Original changed: ${target.name}")
    }

    fun requireAbsent(target: File) {
        if (regularFileOrAbsent(target)) {
            throw IOException("Unexpected file at restore destination: ${target.name}")
        }
    }

    private fun verifyPlacement(entry: RestoreJournalEntry, target: File = File(entry.targetPath)) {
        if (entry.placedSha256 == null || entry.placedSizeBytes == null ||
            !regularFileOrAbsent(target) || target.length() != entry.placedSizeBytes ||
            RestoreTransactionRecovery.sha256Hex(target) != entry.placedSha256
        ) {
            throw IOException("Unconfirmed or changed restore placement: ${target.name}")
        }
    }

    /**
     * Resolve the entire previous generation before touching even the first newly created file.
     * A crash during PREPARING can leave a valid backup with backupVerified still false. Conversely,
     * an earlier successful copy says nothing about the bytes readable at recovery time.
     */
    private fun prepareRollback(entries: List<RestoreJournalEntry>, rollbackDir: File): RollbackPlan {
        val previous = rollbackDir.canonicalFile
        if (!rollbackDir.isAbsolute || Files.isSymbolicLink(rollbackDir.toPath())) {
            throw IOException("Invalid rollback directory")
        }
        val targets = mutableSetOf<File>()
        val replacements = mutableListOf<Replacement>()
        val preserved = mutableListOf<RestoreJournalEntry>()
        val additions = mutableListOf<RestoreJournalEntry>()
        val absentTargets = mutableListOf<File>()
        for (entry in entries.asReversed()) {
            val target = File(entry.targetPath)
            val canonical = target.canonicalFile
            if (!target.isAbsolute || !targets.add(canonical) || canonical.toPath().startsWith(previous.toPath())) {
                throw IOException("Invalid or duplicate rollback target: ${target.name}")
            }
            if ((entry.placedSha256 == null) != (entry.placedSizeBytes == null)) {
                throw IOException("Incomplete placement evidence: ${target.name}")
            }
            val present = regularFileOrAbsent(target)
            if (!entry.existedBefore) {
                if (entry.backupPath != null || entry.originalSha256 != null ||
                    entry.originalSizeBytes != null || entry.backupVerified
                ) {
                    throw IOException("Conflicting rollback evidence for new target: ${target.name}")
                }
                if (present) {
                    // Absence at planning time does not establish ownership of a later WAL or SHM.
                    verifyPlacement(entry)
                    additions.add(entry)
                } else {
                    absentTargets.add(target)
                }
                continue
            }
            // Legacy records without an independent digest cannot authenticate either source.
            if (entry.originalSha256.isNullOrBlank()) {
                throw IOException("Missing original digest: ${target.name}")
            }
            if (present && matchesOriginal(target, entry)) {
                preserved.add(entry)
                continue
            }
            // An old WAL/SHM may have been moved away before another writer recreated it.
            // A valid backup alone never proves ownership of the current destination.
            if (present) verifyPlacement(entry)

            val backup = entry.backupPath?.let(::File)
            if (backup == null || !backup.isAbsolute || backup.canonicalFile.parentFile != previous ||
                !matchesOriginal(backup, entry)
            ) {
                throw IOException("No verified rollback source: ${target.name}")
            }
            replacements.add(Replacement(entry, backup, present))
        }
        return RollbackPlan(replacements, preserved, additions, absentTargets)
    }

    fun rollback(
        entries: List<RestoreJournalEntry>,
        rollbackDir: File,
        copyToStage: (File, File) -> Unit = RestoreTransactionRecovery::copyWithSync,
        replaceFile: (File, File) -> Unit = ::atomicallyReplaceDatabaseFile
    ) {
        val plan = prepareRollback(entries, rollbackDir)
        val staged = mutableMapOf<Replacement, File>()
        try {
            for (replacement in plan.replacements) {
                val (entry, backup) = replacement
                val parent = File(entry.targetPath).parentFile
                    ?: throw IOException("Missing rollback target parent")
                // Room keeps scratch files beside its backups. RawSnapshot can span volumes.
                val directory = if (parent == rollbackDir.parentFile) rollbackDir else parent
                val scratch = File.createTempFile(".restore_", ".tmp", directory)
                staged[replacement] = scratch
                copyToStage(backup, scratch)
            }
            // Finish all copies and read them back before the first replacement or deletion.
            for ((replacement, scratch) in staged) {
                if (!matchesOriginal(scratch, replacement.entry)) {
                    throw IOException("Invalid staged rollback copy: ${scratch.name}")
                }
            }
            // Staging is allowed to take time. Recheck identity before the first live mutation.
            for (original in plan.preserved) requireOriginal(original)
            for (replacement in plan.replacements) replacement.verifyTarget()
            for (addition in plan.additions) verifyPlacement(addition)
            for (absent in plan.absentTargets) requireAbsent(absent)
            for ((replacement, scratch) in staged) {
                replacement.verifyTarget()
                replaceFile(scratch, File(replacement.entry.targetPath))
            }
            for (addition in plan.additions) {
                verifyPlacement(addition)
                Files.delete(File(addition.targetPath).toPath())
            }
            for (entry in entries) {
                val target = File(entry.targetPath)
                val restored = if (entry.existedBefore) {
                    matchesOriginal(target, entry)
                } else {
                    Files.notExists(target.toPath(), NOFOLLOW_LINKS)
                }
                if (!restored) throw IOException("Rollback verification failed: ${target.name}")
            }
        } finally {
            // Never consume a backup. A later startup must be able to retry a partial swap.
            for (scratch in staged.values) scratch.delete()
        }
    }

    private fun regularFileOrAbsent(file: File): Boolean = when {
        Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) -> true
        Files.notExists(file.toPath(), NOFOLLOW_LINKS) -> false
        else -> throw IOException("Invalid or inaccessible rollback file: ${file.name}")
    }

    private fun matchesOriginal(file: File, entry: RestoreJournalEntry): Boolean =
        regularFileOrAbsent(file) &&
            (entry.originalSizeBytes == null || entry.originalSizeBytes == file.length()) &&
            RestoreTransactionRecovery.sha256Hex(file) == entry.originalSha256
}
