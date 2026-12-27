package com.kiyori.data.backup

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Checks declarations in the source tree. System transfer and RawSnapshot require separate fixtures. */
class BackupEntryPolicyTest {
    private data class Rule(val domain: String, val path: String)

    private val main = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) {
        it.parentFile
    }.map { File(it, "apps/android/src/main") }.first { File(it, "AndroidManifest.xml").isFile }

    private fun parse(path: String): Element = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(File(main, path)).documentElement

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.exclusions(): Set<Rule> {
        val rules = children().map { node ->
            // An include would switch this channel to an allowlist and silently drop ordinary data.
            assertEquals(tagName, "exclude", node.tagName)
            val rule = Rule(node.getAttribute("domain"), node.getAttribute("path"))
            assertTrue(tagName, rule.domain.isNotBlank() && rule.path.isNotBlank())
            assertFalse(tagName, '*' in rule.path || '?' in rule.path)
            rule
        }
        assertEquals("Duplicate rule in $tagName", rules.size, rules.toSet().size)
        return rules.toSet()
    }

    private fun channels(): Map<String, Set<Rule>> {
        val legacy = parse("res/xml/backup_rules.xml")
        val modern = parse("res/xml/data_extraction_rules.xml")
        assertEquals("full-backup-content", legacy.tagName)
        assertEquals("data-extraction-rules", modern.tagName)
        val sections = modern.children()
        return mapOf(
            "legacy" to legacy.exclusions(),
            "cloud" to sections.single { it.tagName == "cloud-backup" }.exclusions(),
            "transfer" to sections.single { it.tagName == "device-transfer" }.exclusions()
        )
    }

    @Test
    fun manifestUsesBothResourcesAndEveryChannelHasTheSameExclusions() {
        val app = parse("AndroidManifest.xml").children().single { it.tagName == "application" }
        val android = "http://schemas.android.com/apk/res/android"
        assertEquals("true", app.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/backup_rules", app.getAttributeNS(android, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(android, "dataExtractionRules"))
        val rules = channels()
        assertEquals(rules.getValue("legacy"), rules.getValue("cloud"))
        assertEquals(rules.getValue("legacy"), rules.getValue("transfer"))
    }

    @Test
    fun deviceCredentialsCompanionsAndRecoveryRecordsStayLocal() {
        val required = buildSet {
            add(Rule("sharedpref", "env_preferences.xml"))
            add(Rule("sharedpref", "env_preferences.xml.bak"))
            for (suffix in listOf("", ".new", ".bak")) {
                add(Rule("file", "anime/sync-secrets.bin$suffix"))
                add(Rule("file", "browser_download_tasks.json$suffix"))
            }
            val stores = listOf(
                "datastore/github_auth_preferences.preferences_pb",
                "datastore/external_http_api_preferences.preferences_pb",
                "datastore/model_configs.preferences_pb",
                "datastore/api_settings.preferences_pb",
            )
            for (domain in listOf("file", "root")) {
                for (store in stores) {
                    for (suffix in listOf("", ".tmp", ".bak")) {
                        add(Rule(domain, store + suffix))
                    }
                }
            }
            add(Rule("database", RestoreTransactionRecovery.ROOM_JOURNAL_FILE_NAME))
            add(Rule("file", RestoreTransactionRecovery.RAW_SNAPSHOT_RECOVERY_DIR_NAME + "/"))
        }
        for ((channel, rules) in channels()) {
            assertEquals("Missing exclusions in $channel", emptySet<Rule>(), required - rules)
        }
    }

    @Test
    fun ordinarySettingsLibraryAndDatabaseRemainEligible() {
        val ordinary = listOf(
            Rule("sharedpref", "ordinary.xml"),
            Rule("file", "anime/library.json"),
            Rule("file", "datastore/database_backup_settings.preferences_pb"),
            Rule("root", "datastore/user_preferences.preferences_pb"),
            Rule("database", RoomDatabaseRestoreManager.DB_NAME)
        )
        for ((channel, rules) in channels()) {
            for (sample in ordinary) {
                assertFalse("$channel excludes $sample", rules.any { rule ->
                    val path = rule.path.trimEnd('/')
                    rule.domain == sample.domain &&
                        (path == "." || path == sample.path || sample.path.startsWith("$path/"))
                })
            }
        }
    }
}
