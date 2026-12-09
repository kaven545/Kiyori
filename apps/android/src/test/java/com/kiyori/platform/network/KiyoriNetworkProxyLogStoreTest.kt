package com.kiyori.platform.network

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KiyoriNetworkProxyLogStoreTest {
    @Test
    fun `default match group can resolve a different chain from the explicit root selection`() {
        val groups = listOf(
            MihomoRuntimeGroupState("ROOT", "Selector", "node-a", listOf("node-a", "node-b")),
            MihomoRuntimeGroupState("MATCH", "Selector", "automatic", listOf("automatic", "ROOT")),
            MihomoRuntimeGroupState("automatic", "URLTest", "node-b", listOf("node-a", "node-b")),
        )
        assertEquals(listOf("ROOT", "node-a"), mihomoGroupSelectionChain("ROOT", groups))
        assertEquals(listOf("MATCH", "automatic", "node-b"), mihomoGroupSelectionChain("MATCH", groups))
        assertEquals(listOf("missing"), mihomoGroupSelectionChain("missing", groups))
        assertEquals(listOf("unknown"), mihomoGroupSelectionChain("unknown",
            listOf(MihomoRuntimeGroupState("unknown", "Selector", null, emptyList()))))
    }

    @Test
    fun `selection diagnostic terminates on a malformed cycle without changing selections`() {
        val groups = listOf(
            MihomoRuntimeGroupState("one", "Selector", "two", listOf("two")),
            MihomoRuntimeGroupState("two", "Selector", "one", listOf("one")),
        )
        assertEquals(listOf("one", "two"), mihomoGroupSelectionChain("one", groups))
        assertEquals("two", groups.first().currentItem)
    }

    @Test
    fun `caller cancellation remains observable without reporting a network outage`() {
        KiyoriNetworkProxyLogStore.requestFailure(true, java.io.IOException("Canceled"), "请求已取消 url=https://example.com/private?token=secret")
        KiyoriNetworkProxyLogStore.requestFailure(false, java.io.IOException("deadline"), "连接失败 message=context deadline exceeded")
        val entries = KiyoriNetworkProxyLogStore.entries.value
        assertEquals(KiyoriNetworkProxyLogLevel.INFO, entries[0].level)
        assertFalse(entries[0].message.contains("secret"))
        assertEquals(KiyoriNetworkProxyLogLevel.ERROR, entries[1].level)
        assertTrue(entries[1].message.contains("context deadline exceeded"))
    }

    @Test
    fun `call timeout cancellation stays an error including wrapped timeout causes`() {
        val timeout = java.io.InterruptedIOException("timeout")
        assertFalse(isCancelledNetworkRequest(true, timeout))
        assertFalse(isCancelledNetworkRequest(true, java.io.IOException("wrapped", timeout)))
        assertFalse(isCancelledNetworkRequest(false, java.io.IOException("Canceled")))
        KiyoriNetworkProxyLogStore.requestFailure(true, timeout, "连接失败 message=timeout")
        assertEquals(KiyoriNetworkProxyLogLevel.ERROR, KiyoriNetworkProxyLogStore.entries.value.single().level)
    }

    @Before
    fun setUp() {
        KiyoriNetworkProxyLogStore.clear()
        KiyoriNetworkProxyLogStore.setProcessContext("test", 0)
    }

    @After
    fun tearDown() {
        KiyoriNetworkProxyLogStore.clear()
        KiyoriNetworkProxyLogStore.setProcessContext("test", 0)
    }

    @Test
    fun `redactor removes credentials urls and private paths while keeping failure reason`() {
        val secret = "0123456789abcdef0123456789abcdef0123456789abcdef"
        val raw =
            "failed to load geosite from /data/user/0/com.kiyori/files/private/config.yaml " +
                "url=https://user:pass@example.com/private/subscription?token=$secret " +
                "Bearer $secret password=hunter2 uuid=00000000-0000-4000-8000-000000000000 " +
                "vless://$secret@example.com:443"

        val redacted = KiyoriNetworkProxyLogStore.redact(raw)

        assertTrue(redacted.contains("failed to load geosite"))
        assertTrue(redacted.contains("https://example.com/[redacted]"))
        assertTrue(redacted.contains("[private-path]"))
        assertTrue(redacted.contains("Bearer [redacted]"))
        assertTrue(redacted.contains("password=[redacted]"))
        assertTrue(redacted.contains("uuid=[redacted]"))
        assertTrue(redacted.contains("[proxy-uri-redacted]"))
        assertFalse(redacted.contains(secret))
        assertFalse(redacted.contains("hunter2"))
        assertFalse(redacted.contains("user:pass"))
    }

    @Test
    fun `log history is bounded exportable and clearable`() {
        repeat(1_040) { index -> KiyoriNetworkProxyLogStore.info("test", "entry-$index") }

        val entries = KiyoriNetworkProxyLogStore.entries.value
        assertEquals(1_000, entries.size)
        assertEquals("entry-40", entries.first().message)
        assertEquals("entry-1039", entries.last().message)
        assertTrue(KiyoriNetworkProxyLogStore.exportText().contains("Entries: 1000 dropped=40"))
        assertTrue(KiyoriNetworkProxyLogStore.exportText().contains("[INFO] [test] entry-1039"))

        KiyoriNetworkProxyLogStore.clear()
        assertTrue(KiyoriNetworkProxyLogStore.entries.value.isEmpty())
        assertEquals(0L, KiyoriNetworkProxyLogStore.droppedEntryCount.value)
    }

    @Test
    fun `export includes process context without exposing raw process data in entries`() {
        KiyoriNetworkProxyLogStore.setProcessContext("com.kiyori:player", 27934)
        KiyoriNetworkProxyLogStore.info("runtime", "runtimeGeneration=4 mixedPort=33497")

        val exported = KiyoriNetworkProxyLogStore.exportText()

        assertTrue(exported.contains("Process: com.kiyori:player pid=27934"))
        assertTrue(exported.contains("[INFO] [runtime] runtimeGeneration=4 mixedPort=33497"))
    }

    @Test
    fun `request failures remain independent even when redacted messages match`() {
        repeat(3) { KiyoriNetworkProxyLogStore.warning("runtime", "connection closed") }

        val entries = KiyoriNetworkProxyLogStore.entries.value
        assertEquals(3, entries.size)
        assertTrue(entries.all { it.repeatCount == 1 })
        assertEquals(0L, KiyoriNetworkProxyLogStore.droppedEntryCount.value)
    }

    @Test
    fun `console window is fixed and unaffected by wall clock rollback`() {
        var wall = 2_000L
        var monotonic = 0L
        val buffer = KiyoriNetworkProxyLogBuffer(wallTimeMillis = { wall }, monotonicNanos = { monotonic })
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "event", "key")
        monotonic = 999_000_000L
        wall = 1_000L
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "event", "key")
        val merged = buffer.entries.single()
        assertEquals(2, merged.repeatCount)
        assertEquals(2_000L, merged.timestampEpochMillis)
        assertEquals(1_000L, merged.lastTimestampEpochMillis)
        assertTrue(merged.exportLine().contains("repeatCount=2 lastSeen=1970-01-01T00:00:01Z"))

        monotonic = 1_000_000_000L
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "event", "key")
        assertEquals(listOf(2, 1), buffer.entries.map { it.repeatCount })
    }

    @Test
    fun `interleaved console events merge without reordering their first occurrence`() {
        val buffer = KiyoriNetworkProxyLogBuffer(wallTimeMillis = { 0 }, monotonicNanos = { 0 })
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "A", "a")
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "B", "b")
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "A", "a")
        buffer.append(KiyoriNetworkProxyLogLevel.WARNING, "core", "A", "a")
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "other", "A", "a")
        assertEquals(listOf("A", "B", "A", "A"), buffer.entries.map { it.message })
        assertEquals(listOf(2, 1, 1, 1), buffer.entries.map { it.repeatCount })
    }

    @Test
    fun `capacity counts evicted records rather than merged events and clear removes windows`() {
        val buffer = KiyoriNetworkProxyLogBuffer(2, { 0 }, { 0 })
        repeat(4) { buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "A", "a") }
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "B", "b")
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "C", "c")
        assertEquals(1L, buffer.droppedEntryCount)
        assertEquals(listOf("B", "C"), buffer.entries.map { it.message })
        val lastId = buffer.entries.last().id
        buffer.clear()
        assertEquals(0L, buffer.droppedEntryCount)
        assertTrue(buffer.entries.isEmpty())
        buffer.append(KiyoriNetworkProxyLogLevel.INFO, "core", "C", "c")
        assertEquals(1, buffer.entries.single().repeatCount)
        assertTrue(buffer.entries.single().id > lastId)
    }

    @Test
    fun `core fingerprint ignores native timestamp but preserves private request identity`() {
        fun key(text: String) = KiyoriNetworkProxyLogStore.consoleMergeKey(text)
        assertEquals(
            key("time=\"2026-09-24T00:00:00Z\" level=info msg=ready"),
            key("time=\"2026-09-24T00:00:00.300Z\" level=info msg=ready"),
        )
        assertEquals(key("2026/09/24 00:00:00 event"), key("2026/09/24 00:00:01 event"))
        assertFalse(key("clientPort=1234") == key("clientPort=5678"))
        assertFalse(key("https://example.com/one") == key("https://example.com/two"))
    }

    @Test
    fun `structured core severity takes precedence over message keywords`() {
        assertEquals(
            KiyoriNetworkProxyLogLevel.INFO,
            KiyoriNetworkProxyLogStore.levelForCoreLine("time=\"now\" level=info msg=error.example.com"),
        )
        assertEquals(
            KiyoriNetworkProxyLogLevel.WARNING,
            KiyoriNetworkProxyLogStore.levelForCoreLine("time=\"now\" level=warning msg=failed"),
        )
        assertEquals(
            KiyoriNetworkProxyLogLevel.WARNING,
            KiyoriNetworkProxyLogStore.levelForCoreLine("[Kiyori relay] direction=download clientPort=1234 result=connection_reset"),
        )
        assertEquals(
            KiyoriNetworkProxyLogLevel.INFO,
            KiyoriNetworkProxyLogStore.levelForCoreLine("[Kiyori relay] direction=download clientPort=1234 result=copy_complete"),
        )
    }
}
