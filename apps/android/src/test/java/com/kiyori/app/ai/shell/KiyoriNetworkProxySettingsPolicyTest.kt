package com.kiyori.app.ai.shell

import com.kiyori.platform.network.KiyoriNetworkProxyLogEntry
import com.kiyori.platform.network.KiyoriNetworkProxyLogLevel
import com.kiyori.platform.network.MihomoNodeTestResult
import com.kiyori.platform.network.MihomoNodeTestStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class KiyoriNetworkProxySettingsPolicyTest {
    @Test
    fun `log projection shows newest insertion first across clock rollback without changing export order`() {
        val entries = listOf(
            KiyoriNetworkProxyLogEntry(1, 2_000, KiyoriNetworkProxyLogLevel.INFO, "core", "ready"),
            KiyoriNetworkProxyLogEntry(2, 1_000, KiyoriNetworkProxyLogLevel.ERROR, "request", "SSLHandshakeException"),
        )
        assertEquals(listOf(2L, 1L), projectNetworkProxyLogs(entries, "", NetworkProxyLogFilter.ALL).map { it.id })
        assertEquals(listOf(1L, 2L), entries.map { it.id })
        assertEquals(listOf(2L), projectNetworkProxyLogs(entries, "sslhandshake", NetworkProxyLogFilter.ERROR).map { it.id })
        assertEquals(emptyList<Long>(), projectNetworkProxyLogs(entries, "ready", NetworkProxyLogFilter.WARNING_AND_ERROR).map { it.id })
    }

    @Test
    fun `log search accepts source level and exported UTC timestamp`() {
        val entry = KiyoriNetworkProxyLogEntry(1, 1_000, KiyoriNetworkProxyLogLevel.WARNING, "WebView", "closed")
        for (query in listOf("webview", "warning", "警告", "1970-01-01T00:00:01Z")) {
            assertEquals(listOf(entry), projectNetworkProxyLogs(listOf(entry), query, NetworkProxyLogFilter.ALL))
        }
    }

    @Test
    fun `node page uses final title and two header action slots`() {
        assertEquals("节点选择", NETWORK_PROXY_NODE_SELECTION_TITLE)
        // 共用顶栏动作槽已统一为 40dp；两个动作仍须保留完整的 80dp 空间。
        assertEquals(80, NETWORK_PROXY_HEADER_ACTION_WIDTH_DP)
    }

    @Test
    fun `default order keeps subscription order`() {
        val nodes = listOf(node("Beta"), node("Alpha"), node("Gamma"))

        assertEquals(nodes, sortNetworkProxyNodes(nodes, NetworkProxyNodeSort.DEFAULT))
    }

    @Test
    fun `name order is case insensitive and stable for equal names`() {
        val nodes = listOf(node("zeta"), node("Alpha"), node("alpha"), node("Beta"))

        assertEquals(
            listOf("Alpha", "alpha", "Beta", "zeta"),
            sortNetworkProxyNodes(nodes, NetworkProxyNodeSort.NAME).map(MihomoNodeTestResult::name),
        )
    }

    @Test
    fun `delay order puts measured nodes first and failures last`() {
        val nodes =
            listOf(
                node("Timeout", status = MihomoNodeTestStatus.TIMEOUT),
                node("Slow", delay = 420),
                node("Untested"),
                node("Fast", delay = 80),
            )

        assertEquals(
            listOf("Fast", "Slow", "Timeout", "Untested"),
            sortNetworkProxyNodes(nodes, NetworkProxyNodeSort.DELAY).map(MihomoNodeTestResult::name),
        )
    }

    private fun node(
        name: String,
        delay: Int? = null,
        status: MihomoNodeTestStatus = MihomoNodeTestStatus.UNTESTED,
    ): MihomoNodeTestResult =
        MihomoNodeTestResult(name = name, type = "节点", delayMillis = delay, status = status)
            .let { result ->
                if (delay == null && status == MihomoNodeTestStatus.UNTESTED) result
                else result.copy(status = status.takeIf { it != MihomoNodeTestStatus.UNTESTED } ?: MihomoNodeTestStatus.SUCCESS)
            }
}
