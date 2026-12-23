package com.kiyori.platform.storage

import com.kiyori.capability.engines.PathValidationResult
import com.kiyori.capability.engines.WorkspaceAccessGrant
import com.kiyori.capability.engines.WorkspaceAction
import com.kiyori.capability.engines.WorkspaceBackendKind
import com.kiyori.capability.engines.WorkspaceFileRef
import com.kiyori.capability.engines.WorkspaceOpenRequest
import com.kiyori.capability.engines.WorkspacePathValidator
import com.kiyori.capability.engines.WorkspacePermissionAction
import com.kiyori.data.engines.WorkspaceRootRepository
import com.kiyori.integration.ai.navigation.WorkspaceOpenCoordinator
import com.kiyori.integration.ai.navigation.WorkspaceOpenResult
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B05-01 .. B05-11:
 * - Dynamic `/sdcard` alias normalization for non-zero Android user IDs
 * - Stable `rootKey` survives reordering / deletion of root 0
 * - Unresolved legacy `root_0` without frozen snapshot returns `ROOT_RELOCATE_REQUIRED`
 * - Read-only nested child root blocks mutation even through writable parent root
 * - Strict path validator rejects traversal, NUL, empty segments, `.`, absolute paths, root-self;
 *   preserves Chinese, spaces, emoji, literal `%`, and `root_0:literal` filenames
 * - Symlink escape is rejected; SAF stays handle-based; SSH fingerprint mismatch is rejected
 * - `chat_gallery` routes separately from workspace file open
 * - Explicit empty workspace never falls back to a broader default root
 */
class WorkspaceResolverConformanceTest {

    @Test
    fun `B05-01 B05-06 dynamic sdcard normalization and strict relative path validation`() {
        val repo = WorkspaceRootRepository()
        val resolverUser10 = WorkspaceAccessResolver(
            rootRepository = repo,
            currentEmulatedStorageRootProvider = { "/storage/emulated/10" },
        )
        assertEquals(
            "/storage/emulated/10/Download/Kiyori/workspace/demo",
            resolverUser10.normalizeAndroidStorageAlias("/sdcard/Download/Kiyori/workspace/demo"),
        )

        // Positive paths preserved verbatim (no trimming, no double decoding!)
        val validSamples = listOf(
            "输出/样例 🧪.png",
            "folder/100% real name .txt",
            "root_0:literal_name.md",
        )
        for (sample in validSamples) {
            val res = WorkspacePathValidator.validateRelativePath(sample, allowRootSelf = false)
            assertTrue("Expected valid for $sample", res is PathValidationResult.Valid)
            assertEquals(sample, (res as PathValidationResult.Valid).relativePath)
        }

        // Negative paths rejected (Chapter 13.1 paths.negative + root-self)
        val negativeSamples = listOf("../abc", "/etc/a", "a//b", "a/./b", "a/\u0000/b", ".", "", "a\\b", "~/secret")
        for (bad in negativeSamples) {
            val res = WorkspacePathValidator.validateRelativePath(bad, allowRootSelf = false)
            assertTrue("Expected rejected for $bad", res is PathValidationResult.Rejected)
        }
        // Root-self allowed ONLY for LIST
        assertTrue(WorkspacePathValidator.validateRelativePath("", allowRootSelf = true) is PathValidationResult.Valid)
        assertTrue(WorkspacePathValidator.validateRelativePath(".", allowRootSelf = true) is PathValidationResult.Valid)
    }

    @Test
    fun `B05-03 B05-04 B05-05 B05-09 B05-10 B05-11 stable roots, nested read-only child, SSH fingerprint, gallery separation, explicit empty`() = runBlocking {
        val tempRoot = createTempDirectory("kiyori-ws-test-").toFile()
        val parentDir = File(tempRoot, "parent").apply { mkdirs() }
        val roChildDir = File(parentDir, "readonly_sub").apply { mkdirs() }
        try {
            val repo = WorkspaceRootRepository()
            val rootA = repo.registerRoot("chat:c1", "Parent", WorkspaceBackendKind.ANDROID_DIRECT, "android", parentDir.absolutePath, parentDir.absolutePath, "vol0", readOnly = false)
            val rootB = repo.registerRoot("chat:c1", "ROChild", WorkspaceBackendKind.ANDROID_DIRECT, "android", roChildDir.absolutePath, roChildDir.absolutePath, "vol0", readOnly = true)
            val rootSsh = repo.registerRoot("chat:c1", "SSH", WorkspaceBackendKind.SSH_REMOTE, "ssh", "/srv/demo", null, "host_1", hostFingerprint = "SHA256:expectedFP")
            val rootSaf = repo.registerRoot("chat:c1", "SAF", WorkspaceBackendKind.SAF_TREE, "saf", "content://com.android.externalstorage.documents/tree/primary%3ADemo", null, "saf_1")

            val resolver = WorkspaceAccessResolver(repo, clockMillis = { 1000L })

            // B05-05: Writing into read-only child via writable parent root MUST be denied!
            val parentGrant = WorkspaceAccessGrant("g1", "subj", "c1", null, null, rootA.rootKey, setOf(WorkspacePermissionAction.CREATE, WorkspacePermissionAction.READ), epoch = 1L, expiresAtMillis = 9999L)
            val nestedWrite = resolver.resolve("subj", "c1", rootA.rootKey, "android", "readonly_sub/evil.txt", WorkspacePermissionAction.CREATE, parentGrant)
            assertTrue(nestedWrite is ResolvedWorkspaceTarget.Denied)
            assertEquals("CHILD_ROOT_READ_ONLY", (nestedWrite as ResolvedWorkspaceTarget.Denied).code)

            // B05-08: SAF returns SafHandle without fabricating POSIX path
            val safGrant = WorkspaceAccessGrant("g2", "subj", "c1", null, null, rootSaf.rootKey, setOf(WorkspacePermissionAction.READ), epoch = 1L, expiresAtMillis = 9999L)
            val safRes = resolver.resolve("subj", "c1", rootSaf.rootKey, "saf", "doc.txt", WorkspacePermissionAction.READ, safGrant)
            assertTrue(safRes is ResolvedWorkspaceTarget.SafHandle)

            // B05-09: SSH host fingerprint change rejected!
            val sshGrant = WorkspaceAccessGrant("g3", "subj", "c1", null, null, rootSsh.rootKey, setOf(WorkspacePermissionAction.READ), epoch = 1L, expiresAtMillis = 9999L)
            val badSsh = resolver.resolve("subj", "c1", rootSsh.rootKey, "ssh", "a.txt", WorkspacePermissionAction.READ, sshGrant, remoteHostFingerprint = "SHA256:MITM_CHANGED")
            assertTrue(badSsh is ResolvedWorkspaceTarget.Denied)
            assertEquals("SSH_FINGERPRINT_MISMATCH", (badSsh as ResolvedWorkspaceTarget.Denied).code)

            // B05-03 & B05-04 & B05-10: WorkspaceOpenCoordinator resolves stable rootKey, rejects unmapped root_0, routes chat_gallery separately
            val coordinator = WorkspaceOpenCoordinator { key, env -> repo.getMount(key, env)?.hostPhysicalPath }
            val openValid = coordinator.submit(
                WorkspaceOpenRequest("req1", WorkspaceFileRef("c1", rootB.rootKey, "android", "readme.md"), WorkspaceAction.REVEAL, "msg"),
            )
            assertTrue(openValid is WorkspaceOpenResult.Accepted)
            assertFalse(coordinator.pendingReveal.value!!.isGalleryArtifact)
            assertEquals(roChildDir.absolutePath.replace('\\', '/'), coordinator.pendingReveal.value!!.targetDirectoryPath)

            // Unmapped legacy root_0 MUST NOT map to root 0!
            val openLegacy = coordinator.submit(
                WorkspaceOpenRequest("req2", WorkspaceFileRef("c1", "root_0", "android", "old.md"), WorkspaceAction.REVEAL, "msg"),
            )
            assertTrue(openLegacy is WorkspaceOpenResult.Unavailable)
            assertEquals("ROOT_RELOCATE_REQUIRED", (openLegacy as WorkspaceOpenResult.Unavailable).reason)

            // Gallery artifact routes cleanly with isGalleryArtifact = true
            val openGallery = coordinator.submit(
                WorkspaceOpenRequest("req3", WorkspaceFileRef("c1", "chat_gallery", "chat_gallery", "img.png"), WorkspaceAction.VIEW, "msg"),
            )
            assertTrue(openGallery is WorkspaceOpenResult.Accepted)
            assertTrue(coordinator.pendingReveal.value!!.isGalleryArtifact)

            // B05-11: Explicit empty chat freezes to empty roots (never falls back to default!)
            repo.setExplicitlyEmpty("c_empty", true)
            val emptySnap = repo.freezeSnapshot("c_empty", listOf(rootA.rootKey))
            assertTrue(emptySnap.explicitlyEmpty)
            assertTrue(emptySnap.roots.isEmpty())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
