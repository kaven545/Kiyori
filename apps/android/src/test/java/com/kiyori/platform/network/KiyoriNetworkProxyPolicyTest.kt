package com.kiyori.platform.network

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriNetworkProxyPolicyTest {
    @Test
    fun `schema five migrates without opting in to a system VPN`() {
        val old = KiyoriNetworkProxyConfig(schemaVersion = 5, enabled = true)
        val migrated = migrateKiyoriNetworkProxyConfig(old)
        assertEquals(KiyoriNetworkProxyConfig.CURRENT_SCHEMA_VERSION, migrated.schemaVersion)
        assertEquals(KiyoriNetworkProxyScope.APP_ONLY, migrated.scope)
        assertEquals(KiyoriVpnAppMode.ALL, migrated.vpnAppMode)
        assertEquals(old.enabled, migrated.enabled)
    }

    @Test
    fun `system HTTP proxy detection accepts a valid endpoint or PAC URL`() {
        assertTrue(isConfiguredSystemHttpProxy("127.0.0.1", 7890, null))
        assertTrue(isConfiguredSystemHttpProxy(null, -1, "http://proxy.example/proxy.pac"))
        assertFalse(isConfiguredSystemHttpProxy(null, -1, null))
        assertFalse(isConfiguredSystemHttpProxy("127.0.0.1", 0, null))
        assertFalse(isConfiguredSystemHttpProxy(" ", 7890, null))
    }

    @Test
    fun `system selector delegates the current PAC result each time`() {
        val first = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy-one.example", 8080))
        val second = Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("proxy-two.example", 1080))
        var selected = listOf(first, Proxy.NO_PROXY)
        var calls = 0
        val selector =
            KiyoriSystemProxySelector {
                object : ProxySelector() {
                    override fun select(uri: URI?): List<Proxy> {
                        calls++
                        return selected
                    }

                    override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
                }
            }

        assertEquals(listOf(first, Proxy.NO_PROXY), selector.select(URI("https://example.com")))
        selected = listOf(second)
        assertEquals(listOf(second), selector.select(URI("https://example.com")))
        assertEquals(2, calls)
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(null))
    }

    @Test
    fun `configured system route does not silently fall back to direct`() {
        assertThrows(IllegalStateException::class.java) {
            KiyoriSystemProxySelector { null }.select(URI("https://example.com"))
        }
        assertThrows(IllegalStateException::class.java) {
            KiyoriSystemProxySelector {
                object : ProxySelector() {
                    override fun select(uri: URI?): List<Proxy> = emptyList()
                    override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
                }
            }.select(URI("https://example.com"))
        }
    }

    @Test
    fun `direct PAC candidates are not reported as failed proxies`() {
        val proxyAddress = InetSocketAddress.createUnresolved("proxy.example", 8080)
        val originAddress = InetSocketAddress.createUnresolved("198.18.0.34", 443)
        val proxy = Proxy(Proxy.Type.HTTP, proxyAddress)

        assertTrue(isSelectedProxyCandidate(listOf(proxy, Proxy.NO_PROXY), proxyAddress))
        assertFalse(isSelectedProxyCandidate(listOf(Proxy.NO_PROXY), originAddress))
        assertFalse(isSelectedProxyCandidate(listOf(proxy), null))
    }

    @Test
    fun `startup reconciliation waits for the real browser WebView`() {
        assertFalse(
            shouldStartStartupProxyReconciliation(
                startupScheduled = true,
                browserWebViewRuntimeReady = false,
                startupAlreadyLaunched = false,
            ),
        )
        assertTrue(
            shouldStartStartupProxyReconciliation(
                startupScheduled = true,
                browserWebViewRuntimeReady = true,
                startupAlreadyLaunched = false,
            ),
        )
        assertFalse(
            shouldStartStartupProxyReconciliation(
                startupScheduled = true,
                browserWebViewRuntimeReady = true,
                startupAlreadyLaunched = true,
            ),
        )
    }

    @Test
    fun `schema four payload drops only removed module overrides during migration`() {
        val rawJson =
            """
            {
              "schemaVersion":4,
              "enabled":true,
              "defaultMode":"RULE",
              "moduleModes":{"BROWSER":"PROXY"},
              "scriptModes":{"legacy.script":"DIRECT"},
              "customRules":[],
              "subscriptions":[],
              "activeSubscriptionId":null,
              "proxyPrivateNetworks":false,
              "allowConcurrentSystemVpn":false,
              "testUrl":"https://cp.cloudflare.com/generate_204"
            }
            """.trimIndent()
        val json = Json { encodeDefaults = true; explicitNulls = false }
        val decoded = migrateKiyoriNetworkProxyConfig(decodeKiyoriNetworkProxyConfigJson(rawJson, json))

        assertEquals(KiyoriNetworkProxyConfig.CURRENT_SCHEMA_VERSION, decoded.schemaVersion)
        assertEquals(KiyoriNetworkConnectionMode.RULE, decoded.defaultMode)
        assertEquals(
            KiyoriNetworkOverrideMode.DIRECT,
            decoded.scriptModes["legacy.script"],
        )
        assertFalse(json.encodeToString(decoded).contains("moduleModes"))
    }

    @Test
    fun `strict config decoding still rejects unrelated unknown fields`() {
        val json = Json { encodeDefaults = true; explicitNulls = false }
        val rawJson = json.encodeToString(KiyoriNetworkProxyConfig())
            .removeSuffix("}") + ",\"unexpectedField\":true}"

        assertThrows(Exception::class.java) {
            decodeKiyoriNetworkProxyConfigJson(rawJson, json)
        }
    }

    @Test
    fun `legacy schema two and three retain their documented migrations`() {
        val schemaTwo =
            migrateKiyoriNetworkProxyConfig(
                KiyoriNetworkProxyConfig(
                    schemaVersion = 2,
                    customRules =
                        listOf(
                            KiyoriNetworkProxyRule(
                                id = "legacy",
                                pattern = "*.example.com",
                                mode = KiyoriNetworkRuleMode.PROXY,
                            ),
                        ),
                ),
            )
        val schemaThree =
            migrateKiyoriNetworkProxyConfig(
                KiyoriNetworkProxyConfig(
                    schemaVersion = 3,
                    customRules =
                        listOf(
                            KiyoriNetworkProxyRule(
                                id = "legacy",
                                pattern = "*.example.com",
                                mode = KiyoriNetworkRuleMode.PROXY,
                            ),
                        ),
                ),
            )

        assertEquals(KiyoriNetworkProxyConfig.CURRENT_SCHEMA_VERSION, schemaTwo.schemaVersion)
        assertEquals(emptyList<KiyoriNetworkProxyRule>(), schemaTwo.customRules)
        assertEquals(KiyoriNetworkProxyConfig.CURRENT_SCHEMA_VERSION, schemaThree.schemaVersion)
        assertEquals("example.com", schemaThree.customRules.single().pattern)
        assertEquals(KiyoriNetworkRuleType.DOMAIN_SUFFIX, schemaThree.customRules.single().type)
    }
    @Test
    fun `rule and global modes both use embedded route while direct bypasses`() {
        val subscription = usableSubscription()
        val ruleConfig =
            KiyoriNetworkProxyConfig(
                enabled = true,
                defaultMode = KiyoriNetworkConnectionMode.RULE,
                subscriptions = listOf(subscription),
                activeSubscriptionId = subscription.id,
            )
        assertEquals(
            KiyoriNetworkRoute.EmbeddedProxy,
            KiyoriNetworkProxyPolicy.resolve(ruleConfig, KiyoriNetworkModule.BROWSER, isSystemVpnActive = false),
        )
        val globalConfig = ruleConfig.copy(defaultMode = KiyoriNetworkConnectionMode.GLOBAL)
        assertEquals(
            KiyoriNetworkRoute.EmbeddedProxy,
            KiyoriNetworkProxyPolicy.resolve(globalConfig, KiyoriNetworkModule.BROWSER, isSystemVpnActive = false),
        )
        val directConfig = ruleConfig.copy(defaultMode = KiyoriNetworkConnectionMode.DIRECT)
        assertEquals(
            KiyoriNetworkRoute.Direct,
            KiyoriNetworkProxyPolicy.resolve(directConfig, KiyoriNetworkModule.BROWSER, isSystemVpnActive = false),
        )
    }

    @Test
    fun `every module follows the top level mode`() {
        val subscription = usableSubscription()
        val config =
            KiyoriNetworkProxyConfig(
                enabled = true,
                defaultMode = KiyoriNetworkConnectionMode.RULE,
                subscriptions = listOf(subscription),
                activeSubscriptionId = subscription.id,
            )
        assertEquals(
            KiyoriNetworkConnectionMode.RULE,
            KiyoriNetworkProxyPolicy.effectiveMode(config, KiyoriNetworkModule.BROWSER),
        )
    }
    @Test
    fun `disabled application is always direct`() {
        val config = KiyoriNetworkProxyConfig(enabled = false, defaultMode = KiyoriNetworkConnectionMode.PROXY)
        assertEquals(
            KiyoriNetworkRoute.Direct,
            KiyoriNetworkProxyPolicy.resolve(config, KiyoriNetworkModule.AI_SERVICES, isSystemVpnActive = true),
        )
    }

    @Test
    fun `script override is applied over the top level mode`() {
        val config =
            KiyoriNetworkProxyConfig(
                enabled = true,
                defaultMode = KiyoriNetworkConnectionMode.PROXY,
                scriptModes = mapOf("remote-script" to KiyoriNetworkOverrideMode.PROXY),
                subscriptions = listOf(usableSubscription()),
                activeSubscriptionId = "subscription-1",
            )
        assertEquals(
            KiyoriNetworkRoute.EmbeddedProxy,
            KiyoriNetworkProxyPolicy.resolve(config, KiyoriNetworkModule.SCRIPTS, "local-script", false),
        )
        assertEquals(
            KiyoriNetworkRoute.EmbeddedProxy,
            KiyoriNetworkProxyPolicy.resolve(config, KiyoriNetworkModule.SCRIPTS, "remote-script", false),
        )
    }

    @Test
    fun `proxy route requires subscription and uses system vpn when active`() {
        val missing =
            KiyoriNetworkProxyConfig(
                enabled = true,
                defaultMode = KiyoriNetworkConnectionMode.PROXY,
            )
        assertEquals(
            KiyoriNetworkErrorCode.CONFIG_MISSING,
            assertThrows(KiyoriNetworkException::class.java) {
                KiyoriNetworkProxyPolicy.resolve(missing, KiyoriNetworkModule.BROWSER, isSystemVpnActive = false)
            }.code,
        )
        assertEquals(
            KiyoriNetworkRoute.Direct,
            KiyoriNetworkProxyPolicy.resolve(
                missing.copy(
                    subscriptions = listOf(usableSubscription()),
                    activeSubscriptionId = "subscription-1",
                ),
                KiyoriNetworkModule.BROWSER,
                isSystemVpnActive = true,
            ),
        )
    }

    @Test
    fun `custom rule validation follows explicit matcher type`() {
        val base = KiyoriNetworkProxyConfig()
        KiyoriNetworkProxyPolicy.validateSchema(
            base.copy(
                customRules =
                    listOf(
                        KiyoriNetworkProxyRule("domain", "api.example.com", KiyoriNetworkRuleMode.PROXY, KiyoriNetworkRuleType.DOMAIN),
                        KiyoriNetworkProxyRule("suffix", "example.com", KiyoriNetworkRuleMode.DIRECT, KiyoriNetworkRuleType.DOMAIN_SUFFIX),
                        KiyoriNetworkProxyRule("keyword", "bilibili", KiyoriNetworkRuleMode.PROXY, KiyoriNetworkRuleType.DOMAIN_KEYWORD),
                    ),
            ),
        )
        assertEquals(
            KiyoriNetworkErrorCode.CONFIG_INVALID,
            assertThrows(KiyoriNetworkException::class.java) {
                KiyoriNetworkProxyPolicy.validateSchema(
                    base.copy(
                        customRules =
                            listOf(
                                KiyoriNetworkProxyRule("bad", "https://example.com", KiyoriNetworkRuleMode.PROXY, KiyoriNetworkRuleType.DOMAIN_KEYWORD),
                            ),
                    ),
                )
            }.code,
        )
    }

    @Test
    fun `browser scoped selector honors the highest priority site proxy disable`() {
        val selector =
            ScopedKiyoriProxySelector(
                proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", 8080)),
                proxyPrivateNetworks = true,
                browserSiteProxyDisabled = { host -> host == "example.com" || host.endsWith(".example.com") },
            )
        assertEquals(Proxy.NO_PROXY, selector.select(URI("https://example.com"))[0])
        assertEquals(Proxy.NO_PROXY, selector.select(URI("https://cdn.example.com"))[0])
        assertEquals(Proxy.Type.HTTP, selector.select(URI("https://other.test"))[0].type())
    }

    @Test fun `player shares browser site decisions without changing unrelated module routes`() {
        assertTrue(sharesBrowserSiteProxyRules(KiyoriNetworkModule.BROWSER))
        assertTrue(sharesBrowserSiteProxyRules(KiyoriNetworkModule.PLAYER))
        KiyoriNetworkModule.entries.filter { it !in setOf(KiyoriNetworkModule.BROWSER, KiyoriNetworkModule.PLAYER) }
            .forEach { assertFalse(sharesBrowserSiteProxyRules(it)) }
        val system = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("system.test", 8080))
        val selector = ScopedKiyoriProxySelector(Proxy.NO_PROXY, true, { true }, true,
            object : java.net.ProxySelector() {
                override fun select(uri: URI?) = listOf(system)
                override fun connectFailed(uri: URI?, address: java.net.SocketAddress?, error: java.io.IOException?) = Unit
            })
        assertEquals(listOf(system), selector.select(URI("https://cdn.example.com/segment.ts")))
    }

    private fun usableSubscription(): KiyoriProxySubscription =
        KiyoriProxySubscription(
            id = "subscription-1",
            displayName = "Test subscription",
            sourceType = KiyoriSubscriptionSourceType.LOCAL_FILE,
            sourceLabel = "test.yaml",
            sanitizedYaml = "proxies:\n  - name: node\n    type: ss\n    server: example.com\n    port: 443",
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L,
            summary =
                MihomoSubscriptionSummary(
                    proxyCount = 1,
                    staticProxies = listOf(MihomoProxySummary(name = "node", type = "ss")),
                    rootCandidates = listOf("node"),
                ),
        )
}
