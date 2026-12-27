from __future__ import annotations

import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
JAVA_ROOT = REPO_ROOT / "apps/android" / "src" / "main" / "java"
OPERIT_ROOT = JAVA_ROOT / "com" / "ai" / "assistance" / "operit"
KIYORI_ROOT = JAVA_ROOT / "com" / "kiyori"


class ApplicationNetworkProxyContractTest(unittest.TestCase):
    def test_android_vpn_descriptor_does_not_require_privileged_package_database(self) -> None:
        source = self.read_operit("tools/mihomo_runtime/server_android.go")
        rules = source.split("func (l *Listener) buildAndroidRules", 1)[1].split("func findPackageName", 1)[0]
        descriptor, privileged = rules.split("packageManager, err := getPackageManager()", 1)
        self.assertIn("FileDescriptor > 0 && !tunOptions.AutoRoute", descriptor)
        for option in ("IncludeAndroidUser", "IncludePackage", "ExcludePackage"):
            self.assertIn(f"len(tunOptions.{option}) == 0", descriptor)
        self.assertIn("return nil", descriptor)
        self.assertIn("tunOptions.BuildAndroidRules(packageManager, l.handler)", privileged)
        build = self.read_operit("buildSrc/src/main/kotlin/com/kiyori/buildlogic/tasks/PrepareMihomoRuntimeTask.kt")
        self.assertIn('pin("mihomo.tun.android.sha256")', build)
        self.assertIn('input.resolve("server_android.go")', build)

    def test_request_reuse_cannot_stop_all_streams_on_a_control_probe_timeout(self) -> None:
        runtime = self.read_kiyori("platform/network/KiyoriMihomoRuntime.kt")
        reuse = runtime.split("activeRuntime?.let { active ->", 1)[1].split("return active", 1)[0]
        self.assertIn("active.process.isAlive", reuse)
        self.assertNotIn("inspectRuntimeHealth(", reuse)
        self.assertNotIn("stopLocked(", reuse)
        monitor = runtime.split("private fun monitorRuntimeHealth", 1)[1]
        self.assertIn("consecutiveFailures >= HEALTH_FAILURE_THRESHOLD", monitor)
        self.assertIn("KiyoriMihomoRuntimeFailureKind.HEALTH_CHECK_FAILED", monitor)

    def read_operit(self, relative_path: str) -> str:
        return (REPO_ROOT / relative_path).read_text(encoding="utf-8")

    def read_kiyori(self, relative_path: str) -> str:
        return (KIYORI_ROOT / relative_path).read_text(encoding="utf-8")

    def proxy_page_sources(self) -> str:
        screen = self.read_kiyori("app/ai/shell/KiyoriNetworkProxySettingsPage.kt")
        components = self.read_kiyori("app/ai/shell/KiyoriNetworkProxyComponents.kt")
        for name in ("NetworkProxyNodeCard", "NetworkProxySubscriptionRow", "NetworkProxySegmentedMode"):
            self.assertIn(f"{name}(", screen)
            self.assertIn(f"internal fun {name}(", components)
        return screen + "\n" + components

    def test_single_application_owner_and_all_modules_are_declared(self) -> None:
        models = self.read_kiyori("platform/network/KiyoriNetworkProxyModels.kt")
        manager = self.read_kiyori("platform/network/KiyoriNetworkProxyManager.kt")

        for module in (
            "AI_SERVICES",
            "AI_TOOLS",
            "BROWSER",
            "DOWNLOADS",
            "PLAYER",
            "SCRIPTS",
            "APP_SERVICES",
        ):
            self.assertIn(module, models)
        self.assertIn("class KiyoriNetworkProxyManager", manager)
        self.assertIn("KiyoriNetworkProxyConfigStore", manager)
        self.assertIn("KiyoriMihomoRuntime", manager)
        self.assertNotIn("ScriptNetworkConfigStore", manager)
        old_network_dir = OPERIT_ROOT / "core/tools/javascript/network"
        self.assertEqual([], list(old_network_dir.glob("*.kt")), "the removed script-only owner must not return")

    def test_subscription_negotiates_clash_meta_yaml_and_preserves_safe_boundaries(self) -> None:
        client = self.read_kiyori("platform/network/MihomoSubscriptionClient.kt")
        subscription_input = self.read_kiyori("platform/network/MihomoSubscriptionInput.kt")
        sanitizer = self.read_kiyori("platform/network/MihomoConfigSanitizer.kt")
        models = self.read_kiyori("platform/network/KiyoriNetworkProxyModels.kt")
        store = self.read_kiyori("platform/network/KiyoriNetworkProxyConfigStore.kt")
        runtime = self.read_kiyori("platform/network/KiyoriMihomoRuntime.kt")
        manager = self.read_kiyori("platform/network/KiyoriNetworkProxyManager.kt")
        log_store = self.read_kiyori("platform/network/KiyoriNetworkProxyLogStore.kt")

        self.assertIn('CLASH_META_USER_AGENT = "Clash.Meta"', client)
        self.assertIn('Accept", "application/yaml,text/yaml,text/plain,*/*"', client)
        self.assertIn("SUBSCRIPTION_FORMAT", subscription_input)
        self.assertIn("MAX_YAML_BYTES", client)
        self.assertIn("MihomoSubscriptionInput.sanitize", client)
        self.assertIn('format = "BASE64_URI"', subscription_input)
        for protocol in ('"vless"', '"hysteria2"', '"trojan"', '"ss"'):
            self.assertIn(protocol, subscription_input)
        self.assertIn("rejectedProxyCount", subscription_input)
        self.assertIn("unsupportedProxyCount", subscription_input)
        self.assertIn("isolatedProxyCount", sanitizer)
        self.assertIn("ROUTE_GROUP_NAME", sanitizer)
        self.assertIn("127.0.0.1", sanitizer)
        self.assertIn("allow-lan", sanitizer)
        self.assertIn("CURRENT_SCHEMA_VERSION = 6", models)
        self.assertIn("val scope: KiyoriNetworkProxyScope = KiyoriNetworkProxyScope.APP_ONLY", models)
        self.assertNotIn("val moduleModes:", models)
        for rule_type in ("DOMAIN", "DOMAIN_SUFFIX", "DOMAIN_KEYWORD"):
            self.assertIn(rule_type, models)
        self.assertIn("subscriptions: List<KiyoriProxySubscription>", models)
        self.assertIn("activeSubscriptionId", models)
        self.assertIn("SETTINGS_WRITE_FAILED", models)
        self.assertIn("cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())", store)
        self.assertNotIn("GCMParameterSpec(GCM_TAG_BITS, iv)\n        cipher.init(Cipher.ENCRYPT_MODE", store)
        for operation in (
            "addSubscriptionUrl",
            "addLocalYaml",
            "updateUrlSubscription",
            "editUrlSubscription",
            "renameSubscription",
            "replaceLocalSubscription",
            "duplicateSubscription",
            "switchActiveSubscription",
            "removeSubscription",
            "refreshSubscriptionNodes",
            "testSubscriptionNode",
            "testSubscriptionGroup",
        ):
            self.assertIn("fun " + operation, manager)
        self.assertIn("probeSnapshot", runtime)
        self.assertIn('listOf("group", groupName, "delay")', runtime)
        self.assertIn('"delay"', runtime)
        self.assertIn("collectProcessOutput", runtime)
        self.assertNotIn("drainProcessOutput", runtime)
        self.assertIn("MAX_ENTRIES = 1_000", log_store)
        self.assertIn("fun exportText", log_store)
        self.assertIn("fun clear", log_store)
        self.assertIn("LONG_CREDENTIAL", log_store)
        self.assertIn("val logEntries", manager)

    def test_network_stacks_use_explicit_module_identity(self) -> None:
        expected = {
            "apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/AIServiceFactory.kt": "AI_SERVICES",
            "apps/android/src/main/java/com/kiyori/runtime/tools/builtin/standard/StandardHttpTools.kt": "AI_TOOLS",
            "apps/android/src/main/java/com/kiyori/runtime/tools/builtin/standard/StandardWebVisitTool.kt": None,
            "apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserDownloadTransport.kt": "DOWNLOADS",
            "apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/MpvPlayerEngine.kt": None,
            "apps/android/src/compatibility/java/com/ai/assistance/operit/data/api/GitHubApiService.kt": "APP_SERVICES",
        }
        for relative_path, module in expected.items():
            source = self.read_operit(relative_path)
            if module is None:
                if relative_path == "apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/MpvPlayerEngine.kt":
                    self.assertNotIn("KiyoriNetworkProxyManager", source, relative_path)
                    self.assertNotIn("KiyoriMihomoRuntime", source, relative_path)
            else:
                self.assertIn("KiyoriNetworkModule." + module, source, relative_path)
            if relative_path != "apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/MpvPlayerEngine.kt":
                self.assertIn("KiyoriNetworkProxy", source, relative_path)

    def test_script_identity_is_host_owned_and_toolpkg_is_excluded(self) -> None:
        manager = self.read_operit("apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsToolManager.kt")
        engine = self.read_operit("apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsEngine.kt")
        delegates = self.read_operit("apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsNativeInterfaceDelegates.kt")
        package_screen = self.read_operit("apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageManagerScreen.kt")

        self.assertIn("if (toolPkgRuntime == null)", manager)
        self.assertIn("RUNTIME_ELIGIBLE_PARAMETER", manager)
        self.assertIn("KiyoriScriptNetworkCallIdentity.trustedParameters", engine)
        self.assertIn("KiyoriScriptNetworkCallIdentity.mergeTrustedParameters", delegates)
        self.assertIn("LocalOpenKiyoriNetworkProxy", package_screen)
        self.assertNotIn("ScriptSettingsChooserDialog", package_screen)
        self.assertNotIn("ScriptNetworkSettingsDialog", package_screen)

    def test_settings_route_and_environment_drawer_are_the_public_entry(self) -> None:
        route = self.read_kiyori("capability/settings/navigation/KiyoriSettingsRoute.kt")
        more = self.read_operit("apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriMoreFeaturesSettingsPage.kt")
        page = self.proxy_page_sources()
        drawer = self.read_operit("apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageEnvironmentVariablesSheet.kt")

        self.assertIn("NETWORK_PROXY", route)
        self.assertIn("OPEN_NETWORK_PROXY", more)
        self.assertIn("KiyoriNetworkProxyManager", page)
        self.assertIn("KiyoriNetworkRuleType", page)
        self.assertIn("完整域名", page)
        self.assertIn("域名后缀", page)
        self.assertIn("域名关键字", page)
        self.assertIn("导入订阅文件", page)
        self.assertIn("onOpenNetworkProxy", drawer)
        self.assertIn("stringResource(R.string.pkg_env_network_proxy)", drawer)
        resources = (REPO_ROOT / 'apps/android/src/main/res/values/strings.xml').read_text(encoding="utf-8")
        self.assertIn('<string name="pkg_env_network_proxy">网络代理</string>', resources)
        self.assertIn('SCRIPTS("脚本规则")', page)
        self.assertIn('contentDescription = "刷新脚本"', page)
        self.assertIn("buildScriptPackageCatalog", page)
        self.assertIn("groupBy(ScriptPackageCatalogEntry::categoryKey)", page)
        self.assertNotIn("模块连接模式", page)
        self.assertNotIn("逐脚本连接模式", page)
        self.assertNotIn("添加脚本规则", page)
        self.assertIn("filteredSubscriptionRules", page)
        self.assertIn("SubscriptionRuleRow", page)
        self.assertIn("保存时重新校验规则类型、匹配内容、目标和依赖", page)

    def test_old_external_mixed_port_form_is_not_in_the_new_page(self) -> None:
        page = self.proxy_page_sources()
        self.assertNotIn("External HTTP / Clash mixed-port", page)
        self.assertNotIn("用户名（可选）", page)
        self.assertNotIn("密码（可选）", page)

    def test_network_proxy_page_uses_compact_child_page_contract(self) -> None:
        page = self.proxy_page_sources()
        for label in (
            "代理模式",
            "节点选择",
            "订阅管理",
            "规则管理",
            "脚本规则",
            "代理日志",
            "代理局域网地址",
            "系统 VPN 或 Android HTTP/PAC 代理接管时暂停内嵌代理；外部路由关闭后自动恢复。",
            "重置网络代理",
            "添加订阅地址",
            "导入订阅文件",
        ):
            self.assertIn(label, page)
        # Keep the label and callback in the same shared menu item. Icon layout is incidental.
        menu = page.split("internal fun NetworkProxySubscriptionRow(", 1)[1].split("\n}", 1)[0]
        self.assertIn("KiyoriPopupMenu(", menu)
        items = menu.split("KiyoriMenuItem(")[1:]
        self.assertEqual(len(items), 4)
        for item, (label, handler) in zip(items, (
            ("更新订阅", "onUpdate"), ("编辑", "onEdit"), ("创建副本", "onCopy"), ("删除", "onDelete")
        )):
            with self.subTest(label=label):
                self.assertRegex(item, rf'text\s*=\s*\{{\s*Text\("{label}"')
                self.assertRegex(item, rf'onClick\s*=\s*{handler}\s*,')
        for redundant in ("当前项目", "刷新节点与分组", "节点布局", "单列", "双列", "多列", "测试地址"):
            self.assertNotIn(redundant, page)
        self.assertIn("NetworkProxyPageSection.CURRENT_NODE", page)
        self.assertIn("NetworkProxyPageSection.SUBSCRIPTIONS", page)
        self.assertIn("NetworkProxyPageSection.LOGS", page)
        self.assertIn("ActivityResultContracts.CreateDocument", page)
        self.assertIn("copyPlainTextToClipboard", page)
        self.assertIn("清空代理日志？", page)
        self.assertIn("stringResource(R.string.kiyori_network_proxy_enable)", page)
        self.assertIn("KiyoriSegmentedPill(", page)
        self.assertRegex(page, r"itemsIndexed\(\s*items = displayedNodes,\s*key = \{[^\n]+")
        self.assertIn("KiyoriCollapsingSettingsPage(", page)
        self.assertIn("colors.accent.copy(alpha = 0.14f)", page)
        self.assertIn("this.selected = selected", page)
        self.assertIn("显示 ${visibleLogs.size}/${activeLogs.size} 条（最新在前）。顶部复制和导出始终包含全部 ${proxyLogs.size} 条保留记录（按发生正序，不受筛选影响）；凭据、订阅地址和私有路径已自动脱敏。", page)

    def test_extension_script_long_press_uses_the_shared_proxy_rule_owner(self) -> None:
        screen = self.read_operit("apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageManagerScreen.kt")
        list_content = self.read_operit("apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageTabContent.kt")

        self.assertIn("onPackageLongClick", list_content)
        self.assertIn("combinedClickable", list_content)
        self.assertIn("pendingScriptProxyPackageName", screen)
        self.assertIn("KiyoriNetworkProxyManager", screen)
        self.assertIn("scriptModes", screen)
        self.assertIn("scriptDisplayName", screen)
        self.assertNotIn("ScriptNetworkConfigStore", screen)

    def test_selection_sheet_provides_settings_theme_for_extension_long_press(self) -> None:
        settings_ui = self.read_operit(
            "apps/android/src/main/java/com/kiyori/ui/components/settings/hub/KiyoriSettingsUi.kt"
        )
        self.assertIn("KiyoriSettingsTheme {", settings_ui)
        self.assertIn("KiyoriSettingsSelectionSheetContent(", settings_ui)

    def test_browser_startup_navigation_waits_for_recoverable_proxy_readiness(self) -> None:
        manager = self.read_kiyori("platform/network/KiyoriNetworkProxyManager.kt")
        browser = self.read_operit("apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserWebViewSupport.kt")
        policy = self.read_operit(
            "apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserStartupNavigationPolicy.kt"
        )

        self.assertIn("KiyoriNetworkProxyReadiness", manager)
        self.assertIn("completeReadinessFailure", manager)
        self.assertIn("completeReadinessSuccess", manager)
        self.assertIn("startStartupReconciliationIfReady", manager)
        self.assertIn("notifyBrowserWebViewRuntimeReady", browser)
        self.assertIn("startupProxyReadiness", browser)
        self.assertIn("navigateSessionHistoryOnMain", browser)
        self.assertIn("reloadSessionOnMain", browser)
        self.assertIn("shouldAwaitStartupProxyBeforeBrowserNavigation", policy)
        self.assertIn('scheme == "http" || scheme == "https"', policy)

    def test_runtime_keeps_loopback_listeners_and_accepts_only_the_owned_tun(self) -> None:
        runtime = self.read_kiyori("platform/network/KiyoriMihomoRuntime.kt")
        sanitizer = self.read_kiyori("platform/network/MihomoConfigSanitizer.kt")
        self.assertIn('"127.0.0.1"', sanitizer)
        self.assertIn('"geo-auto-update" to false', sanitizer)
        self.assertIn('"geodata-mode" to true', sanitizer)
        self.assertIn('prepareGeodata(validationDirectory)', runtime)
        self.assertIn('prepareGeodata(workDirectory)', runtime)
        self.assertIn('dns["respect-rules"] = false', sanitizer)
        self.assertNotIn('dns.remove("proxy-server-nameserver")', sanitizer)
        self.assertNotIn('matcher.startsWith("geosite:")', sanitizer)
        self.assertIn('matcher.startsWith("rule-set:")', sanitizer)
        self.assertIn("EXTERNAL_DATA_RULE_TYPES", sanitizer)
        self.assertIn("isMihomoRuleExternalDataDependent", sanitizer)
        self.assertIn("return emptyMap()", sanitizer)
        self.assertIn("PROBE_DIRECTORY_PREFIX", runtime)
        self.assertNotIn("VpnService", runtime)
        self.assertIn("active.tunSession === tunSession", runtime)
        self.assertIn("controllerTunIsReady(active)", runtime)
        self.assertIn('systemVpn: Boolean = false', sanitizer)
        self.assertIn('if (systemVpn) {', sanitizer)
        self.assertIn('"allow-lan" to false', sanitizer)
        service = self.read_kiyori("platform/network/KiyoriSystemVpnService.kt")
        self.assertIn("builder.addDisallowedApplication(packageName)", service)
        self.assertIn("channel.peerCredentials.uid", service)
        self.assertIn("setFileDescriptorsForSend", service)
        self.assertIn('entryId = "toolbox.network_proxy"', self.read_kiyori("app/ai/screens/ScreenRouteRegistry.kt"))
        self.assertIn("KiyoriNetworkProxySettingsPage(onBack = onGoBack)", self.read_kiyori("app/ai/screens/AiScreens.kt"))

    def test_subscription_rules_and_site_proxy_disable_share_existing_owners(self) -> None:
        sanitizer = self.read_kiyori("platform/network/MihomoConfigSanitizer.kt")
        models = self.read_kiyori("platform/network/KiyoriNetworkProxyModels.kt")
        manager = self.read_kiyori("platform/network/KiyoriNetworkProxyManager.kt")
        site_policy = self.read_operit(
            "apps/android/src/main/java/com/kiyori/runtime/browser/browser/WebSessionSiteSettingsPolicy.kt"
        )
        browser = self.read_operit(
            "apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserWebViewSupport.kt"
        )
        self.assertIn("replaceSubscriptionRule", sanitizer)
        self.assertIn("DOMAIN_WILDCARD", models)
        self.assertIn("IP_CIDR6", models)
        self.assertIn("splitRuleParts", sanitizer)
        self.assertIn("NESTED_EXTERNAL_DATA_RULE_PATTERN", sanitizer)
        self.assertIn("refreshBrowserProxyOverride", manager)
        self.assertIn("DISABLE_NETWORK_PROXY", site_policy)
        self.assertIn("setBrowserSiteProxyPolicy", browser)

    def test_https_player_media_uses_the_loopback_stream_bridge(self) -> None:
        resolver = self.read_operit("apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/PlayerMediaResolver.kt")
        transport = self.read_operit("apps/android/src/main/java/com/kiyori/runtime/player/PlayerMediaTransportResolver.kt")
        service = self.read_operit("apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/PlayerRuntimeService.kt")
        engine = self.read_operit("apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/MpvPlayerEngine.kt")
        self.assertIn("PlayerMediaStreamBridge", transport)
        self.assertIn("InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))", resolver)
        self.assertIn('PLAYER_MEDIA_BRIDGE_HOST = "127.0.0.1"', resolver)
        self.assertIn("requestHeaders = headers", transport)
        self.assertIn("MAIN_PROCESS_PROXY_BRIDGE", service)
        self.assertNotIn("KiyoriNetworkProxyManager", service)
        self.assertNotIn("KiyoriNetworkProxyManager", engine)


if __name__ == "__main__":
    unittest.main()
