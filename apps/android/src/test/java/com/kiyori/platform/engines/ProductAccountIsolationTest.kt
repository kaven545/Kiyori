package com.kiyori.platform.engines

import com.kiyori.capability.accounts.AccountProduct
import com.kiyori.capability.accounts.ProductRegistry
import com.kiyori.integration.ai.accounts.CodexManagedConnectionOwner
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.accounts.web.WebDirectory
import com.kiyori.platform.accounts.web.WebSlot
import com.kiyori.runtime.engines.codex.CodexRuntimeModelMetadata
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProductAccountIsolationTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = ManagedCodexConnectionRecord("a", 7L, "masked", "work")
    private val b = ManagedCodexConnectionRecord("b", 8L, "masked", "personal")
    private val cipher = object : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray) = aad + plaintext
        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray {
            check(ciphertext.take(aad.size) == aad.toList())
            return ciphertext.copyOfRange(aad.size, ciphertext.size)
        }
    }

    private fun owner(store: LocalEngineLinkStore, logout: suspend (String) -> Boolean = { true }) =
        CodexManagedConnectionOwner(
            linkStore = store,
            runDeviceLogin = { _, _ -> error("UNEXPECTED_LOGIN") },
            runDeviceLogout = logout,
            fetchCatalog = { id ->
                listOf(CodexRuntimeModelMetadata("row-$id", "slug-$id", "Model", false, emptyList(), null, setOf("text"))) to true
            },
            fetchRateLimits = { null },
        )

    @Test fun migrateSingleRecordWithoutChangingAnExistingEpoch() {
        val store = LocalEngineLinkStore(folder.root, "test", cipher)
        val original = """{"partitionId":"a","grantEpoch":7,"displayLabel":"masked","workspaceName":"work"}"""
        File(folder.root, "managed_codex.enc").writeBytes(cipher.encrypt(
            "kiyori:engine_links:v1:test:managed_codex:primary".encodeToByteArray(), original.encodeToByteArray(),
        ))
        val old = store.readManagedDirectory()
        assertEquals(a, old.find(old.defaultId))
        store.saveManagedDirectory(old.replace(b))
        assertEquals("a", store.readManagedDirectory().defaultId)
        assertEquals(2, store.readManagedDirectory().records.size)
    }

    @Test fun changingDefaultPreservesPinnedCatalogAndExactAuthorization() = runBlocking {
        val store = LocalEngineLinkStore(folder.root, "test", cipher)
        store.saveManagedDirectory(ManagedCodexDirectory(listOf(a, b), "a"))
        val owner = owner(store)
        assertTrue(owner.checkConnection("a"))
        owner.setDefault("b")
        assertNull(owner.overview.value.catalog)
        assertTrue(owner.checkConnection("b"))
        assertTrue(owner.isPartitionAuthorized("a", 7))
        assertFalse(owner.isPartitionAuthorized("a", 8))
        assertEquals(setOf("slug-a"), owner.toConnectionSnapshot("a")?.modelIds)
        assertEquals(setOf("slug-b"), owner.toConnectionSnapshot("b")?.modelIds)
        assertEquals("b", store.readManagedDirectory().defaultId)
    }

    @Test fun interruptedLogoutStaysDisabledAndCannotDeleteAnotherPartition() = runBlocking {
        val store = LocalEngineLinkStore(folder.root, "test", cipher)
        store.saveManagedDirectory(ManagedCodexDirectory(listOf(a, b), "a"))
        val failed = owner(store) { false }
        assertFalse(failed.disconnect("a", true))
        val retry = owner(store)
        assertNull(retry.overview.value.active)
        assertFalse(retry.isPartitionAuthorized("a", 7))
        assertTrue(retry.isPartitionAuthorized("b", 8))
        assertTrue(retry.overview.value.directory.find("a")!!.logoutPendingRemoteConfirm)
        retry.setDefault("b")
        assertTrue(retry.disconnect("a", false))
        assertFalse(store.readManagedDirectory().find("a")!!.authorized)
        assertTrue(retry.disconnect("a", true))
        assertEquals(ManagedCodexDirectory(listOf(b), "b"), store.readManagedDirectory())
    }

    @Test fun defaultSwitchNeverInheritsBillingFlagsOrWorkspaceAccess() {
        val preset = DefaultEnginePreference(
            engineId = "codex", fundingKind = "codex_managed", managedLoginId = "a",
            grantEpoch = 7, modelId = "work-model", effortId = "high", permissionPreset = "full_access",
            hostGrantId = "work", firstChatGptPlanConfirmed = true, serviceTier = "fast",
        )
        val next = preset.forManagedAccount(b)
        assertNull(next.modelId)
        assertNull(next.effortId)
        assertNull(next.hostGrantId)
        assertFalse(next.firstChatGptPlanConfirmed)
        assertEquals("standard", next.serviceTier)
        assertEquals("ask", next.permissionPreset)
    }

    @Test fun webProfileRemovalCannotChangeAnotherProductOrSelectASibling() {
        fun slot(product: AccountProduct) =
            WebSlot(product.name, UUID.randomUUID().toString(), "same", UUID.randomUUID().toString())
        val one = slot(AccountProduct.GEMINI)
        val two = slot(AccountProduct.GEMINI)
        val other = slot(AccountProduct.CHATGPT)
        val original = WebDirectory(listOf(one, two, other),
            defaults = mapOf(one.product to one.id, other.product to other.id),
            current = mapOf(two.product to two.id))
        val cleared = original.clear(one, remove = false)
        assertNotEquals(one.profileName, two.profileName)
        assertNull(cleared.slots.first().profileName)
        assertEquals(mapOf(other.product to other.id), cleared.defaults)
        assertEquals(original.current, cleared.current)
        assertThrows(IllegalArgumentException::class.java) { original.copy(defaults = mapOf(one.product to other.id)) }
        assertNull(ProductRegistry.web("CODEX"))
        assertNull(ProductRegistry.web("HARNESS"))
        assertNull(ProductRegistry.web("ANTIGRAVITY"))
    }

    @Test fun perPartitionRateLimitsStayIsolatedAcrossDefaultSwitchAndRevocation() = runBlocking {
        val store = LocalEngineLinkStore(folder.root, "test", cipher)
        store.saveManagedDirectory(ManagedCodexDirectory(listOf(a, b), "a"))
        val snapA = com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot(
            limitId = "primary",
            primary = com.kiyori.runtime.engines.codex.CodexRateLimitWindow(20.0, 300L, 5000L),
            secondary = null,
            creditsBalance = null,
            observedAtMillis = 1000L,
            ordinaryUsageAllowed = true,
        )
        val snapB = com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot(
            limitId = "primary",
            primary = com.kiyori.runtime.engines.codex.CodexRateLimitWindow(85.0, 300L, 5000L),
            secondary = null,
            creditsBalance = null,
            observedAtMillis = 2000L,
            ordinaryUsageAllowed = true,
        )
        val owner = CodexManagedConnectionOwner(
            linkStore = store,
            runDeviceLogin = { _, _ -> error("UNEXPECTED_LOGIN") },
            runDeviceLogout = { true },
            fetchCatalog = { id ->
                listOf(CodexRuntimeModelMetadata("row-$id", "slug-$id", "Model", false, emptyList(), null, setOf("text"))) to true
            },
            fetchRateLimits = { id -> if (id == "a") snapA else snapB },
        )
        assertTrue(owner.checkConnection("a"))
        assertTrue(owner.checkConnection("b"))
        assertEquals(20.0, owner.overview.value.rateLimitsFor("a")?.primary?.usedPercent)
        assertEquals(85.0, owner.overview.value.rateLimitsFor("b")?.primary?.usedPercent)
        assertEquals(20.0, owner.overview.value.rateLimits?.primary?.usedPercent)

        // Switching default updates default `rateLimits` view without erasing either partition's own cache
        owner.setDefault("b")
        assertEquals(85.0, owner.overview.value.rateLimits?.primary?.usedPercent)
        assertEquals(20.0, owner.overview.value.rateLimitsFor("a")?.primary?.usedPercent)

        // Stale epoch push is ignored and cannot overwrite B
        owner.recordObservedRateLimitsForPartition("b", 999L, snapA)
        assertEquals(85.0, owner.overview.value.rateLimitsFor("b")?.primary?.usedPercent)

        // Disconnecting A immediately clears A's cached rate limits while preserving B
        assertTrue(owner.disconnect("a", remove = false))
        assertNull(owner.overview.value.rateLimitsFor("a"))
        assertEquals(85.0, owner.overview.value.rateLimitsFor("b")?.primary?.usedPercent)
    }
}
