package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSettingsSectionIconPalette
import com.kiyori.design.theme.resolveKiyoriSettingsSectionIconColors
import com.kiyori.design.theme.resolveKiyoriSettingsSectionIconRole
import com.kiyori.feature.toolbox.screens.logcat.IMAGE_GENERATION_PROMPT_MASK
import com.kiyori.feature.toolbox.screens.logcat.LOG_CENTER_PAGE_TITLE
import com.kiyori.feature.toolbox.screens.logcat.LogConsoleSource
import com.kiyori.feature.toolbox.screens.logcat.LogcatExportHelper
import com.kiyori.feature.toolbox.screens.logcat.clearArchivedImageGenerationLogs
import com.kiyori.feature.toolbox.screens.logcat.parseImageGenerationLogSession
import com.kiyori.feature.toolbox.screens.logcat.readImageGenerationLogEntries
import com.kiyori.feature.toolbox.screens.logcat.readImageGenerationLogSessions
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriVoiceAndLogCenterTest {

    private val resolveString: (Int) -> String = { resId ->
        when (resId) {
            R.string.settings_title -> "设置"
            R.string.toolbox -> "工具箱"
            R.string.agent_settings_title -> "智能体"
            R.string.ks_speech -> "语音"
            R.string.kiyori_ai_settings_stt -> "语音识别"
            R.string.kiyori_ai_settings_stt_desc -> "配置语音转文字引擎与模型"
            R.string.kiyori_ai_settings_tts -> "语音合成"
            R.string.kiyori_ai_settings_tts_desc -> "配置语音合成引擎与音色"
            R.string.kiyori_account_settings_title -> "账号"
            R.string.kiyori_appearance_settings_title -> "界面"
            R.string.kiyori_data_settings_title -> "数据管理"
            R.string.appearance_group_theme -> "主题"
            R.string.appearance_group_text_lang -> "字体与语言"
            R.string.appearance_group_display_motion -> "显示与动效"
            R.string.appearance_group_related -> "相关外观"
            else -> "res-$resId"
        }
    }

    @Test
    fun `single-source-of-truth settings IA exposes exact 5 untitled sections, 19 renamed items, unique semantic palettes, and zero borrowed colors`() {
        assertEquals(
            listOf("", "", "", "", ""),
            kiyoriSettingsHomeSections.map(KiyoriSettingsHomeSectionSpec::title),
        )
        assertEquals(
            listOf("账号", "智能体", "工具箱"),
            kiyoriSettingsHomeSections[0].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("浏览器", "下载器", "文件管理", "广告拦截"),
            kiyoriSettingsHomeSections[1].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("阅读", "音乐", "视频", "语音"),
            kiyoriSettingsHomeSections[2].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("界面", "权限", "存储路径", "数据管理"),
            kiyoriSettingsHomeSections[3].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("日志", "网络代理", "使用引导", "关于Kiyori"),
            kiyoriSettingsHomeSections[4].entries.map(KiyoriSettingsHomeEntry::title),
        )

        val allEntries = kiyoriSettingsHomeSections.flatMap(KiyoriSettingsHomeSectionSpec::entries)
        val palettes = allEntries.mapNotNull(KiyoriSettingsHomeEntry::semanticPalette)
        assertEquals("Every settings home entry must declare an explicit semantic palette", allEntries.size, palettes.size)
        assertEquals("Every settings home entry must own a unique semantic palette", palettes.size, palettes.toSet().size)

        val roles = palettes.map(::resolveKiyoriSettingsSectionIconRole)
        assertEquals("Every settings home entry must resolve to a distinct KiyoriIconRole", roles.size, roles.toSet().size)

        val readingEntry = allEntries.single { it.action == KiyoriSettingsHomeAction.OPEN_READING_SETTINGS }
        assertEquals(KiyoriSettingsSectionIconPalette.READING, readingEntry.semanticPalette)
        assertEquals(KiyoriIconRole.READING, resolveKiyoriSettingsSectionIconRole(readingEntry.semanticPalette!!))
        assertNotEquals(KiyoriSettingsSectionIconPalette.AD_BLOCKER, readingEntry.semanticPalette)

        val logEntry = allEntries.single { it.action == KiyoriSettingsHomeAction.OPEN_LOG_CONSOLE }
        assertEquals(KiyoriSettingsSectionIconPalette.LOG_CENTER, logEntry.semanticPalette)
        assertNotEquals(KiyoriSettingsSectionIconPalette.VIDEO_PLAYER, logEntry.semanticPalette)
        assertNotEquals(KiyoriIconRole.DANGER, resolveKiyoriSettingsSectionIconRole(logEntry.semanticPalette!!))

        val voiceEntry = allEntries.single { it.action == KiyoriSettingsHomeAction.OPEN_VOICE_CENTER }
        assertEquals(KiyoriSettingsSectionIconPalette.VOICE, voiceEntry.semanticPalette)
        assertNotEquals(
            resolveKiyoriSettingsSectionIconColors(KiyoriSettingsSectionIconPalette.VOICE, isDark = false),
            resolveKiyoriSettingsSectionIconColors(KiyoriSettingsSectionIconPalette.VOICE, isDark = true),
        )
    }

    @Test
    fun `search catalog routes system_about to ABOUT and resolves voice, log, adblock, and legacy aliases`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolveString)
        val ids = catalog.map(KiyoriSettingsSearchEntry::id)
        assertEquals("Search catalog must have unique IDs", ids.size, ids.toSet().size)

        val aboutEntry = catalog.single { it.id == "system.about" }
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.ABOUT), aboutEntry.target)
        assertNotEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.MORE_FEATURES), aboutEntry.target)

        val browserAdBlock = kiyoriBrowserSettingsGroups
            .flatMap(KiyoriBrowserSettingsGroupSpec::entries)
            .single { it.action == KiyoriBrowserSettingsAction.OPEN_AD_BLOCK }
        assertEquals("广告拦截", browserAdBlock.title)
        assertEquals("已开启", browserSettingValue(browserAdBlock, com.kiyori.runtime.browser.browser.WebSessionBrowserSettings(), adBlockEnabled = true))
        assertEquals("已关闭", browserSettingValue(browserAdBlock, com.kiyori.runtime.browser.browser.WebSessionBrowserSettings(), adBlockEnabled = false))

        val queryExpectations: List<Pair<String, (KiyoriSettingsSearchEntry) -> Boolean>> = listOf(
            "STT" to { it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS) || it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.VOICE_CENTER) },
            "ASR" to { it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS) || it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.VOICE_CENTER) },
            "TTS" to { it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS) || it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.VOICE_CENTER) },
            "语音唤醒" to { it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS) || it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.VOICE_CENTER) },
            "朗读与听书" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.VOICE_CENTER) },
            "听写" to { it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS) || it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.VOICE_CENTER) },
            "日志" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
            "日志控制台" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
            "图片生成日志" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
            "阅读崩溃" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
            "播放诊断" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
            "网页调试" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
            "广告拦截" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW) },
            "广告拦截器" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW) },
            "关于 Kiyori" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.ABOUT) },
            "存储与清理" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.STORAGE_PATHS) },
            "音乐播放器" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.MUSIC) },
            "网页浏览器" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.BROWSER) },
            "文件管理器" to { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.FILE_MANAGER) },
        )
        queryExpectations.forEach { (query, predicate) ->
            val hits = searchKiyoriSettings(catalog, query)
            assertTrue("Query '$query' should match expected destination, actual=${hits.map { it.id to it.target }}", hits.any(predicate))
        }
    }

    @Test
    fun `voice center defines three semantic sections and formats live summaries cleanly`() {
        assertEquals(
            listOf("识别与合成", "对话与阅读", "语音工具"),
            kiyoriVoiceCenterSections.map(KiyoriVoiceCenterGroupSpec::title),
        )
        assertEquals(
            listOf("语音识别", "语音合成", "语音唤醒", "朗读与听书", "语音转文字", "文字转语音"),
            kiyoriVoiceCenterSections.flatMap(KiyoriVoiceCenterGroupSpec::entries).map(KiyoriVoiceCenterEntrySpec::title),
        )
        assertEquals(
            "我的配置 · Sherpa 本地识别",
            formatVoiceCenterSttSummary("我的配置", "Sherpa 本地识别"),
        )
        assertEquals(
            "默认配置 · zh-CN-Xiaoxiao",
            formatVoiceCenterTtsSummary("默认配置", "系统 TTS", "zh-CN-Xiaoxiao"),
        )
        assertEquals(
            "已关闭",
            formatVoiceCenterWakeupSummary(false, "小清", WakeWordPreferences.WakeRecognitionMode.STT),
        )
        assertEquals(
            "已开启 · 小清",
            formatVoiceCenterWakeupSummary(true, "小清", WakeWordPreferences.WakeRecognitionMode.STT),
        )
        assertEquals(
            "已开启 · 个人声纹",
            formatVoiceCenterWakeupSummary(true, "小清", WakeWordPreferences.WakeRecognitionMode.PERSONAL_TEMPLATE),
        )
    }

    @Test
    fun `log redactor strips tokens, API keys, auth headers, cookies, private prompts, and paths while preserving normal diagnostics`() {
        val raw = buildString {
            appendLine("2026-12-25 10:00:00.001 I/Network: Request started for https://example.org/?q=android&token=secret123")
            appendLine("Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig")
            appendLine("Cookie: session_id=super-secret-cookie")
            appendLine("CLI --api-key=sk-proj-abcdefghijklmno123456 --password=my-secret-pass")
            appendLine("""{"prompt":"my secret personal diary prompt","api_key":"sk-1234567890abcdef"}""")
            appendLine("Reading file /data/user/0/com.ai.assistance.operit/files/private/notes.txt")
            appendLine("Player: failed at frame 42")
        }

        val redacted = LogcatExportHelper.redactSensitiveLogText(raw)
        listOf(
            "secret123",
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9",
            "super-secret-cookie",
            "sk-proj-abcdefghijklmno123456",
            "my-secret-pass",
            "my secret personal diary prompt",
            "sk-1234567890abcdef",
            "/data/user/0/com.ai.assistance.operit/files/private/notes.txt",
        ).forEach { leak ->
            assertFalse("Redacted output must not contain '$leak': $redacted", redacted.contains(leak))
        }

        assertTrue(redacted.contains("?q=android"))
        assertTrue(redacted.contains("Player: failed at frame 42"))
        assertEquals("Redaction must be idempotent", redacted, LogcatExportHelper.redactSensitiveLogText(redacted))
    }

    @Test
    fun `unified log center parses Nightmare generation sessions read-only and protects active running tasks on clear`() {
        assertEquals("日志", LOG_CENTER_PAGE_TITLE)
        assertEquals("阅读崩溃", LogConsoleSource.READER_CRASH.label)
        assertEquals("图片生成", LogConsoleSource.IMAGE_GENERATION.label)

        val tempDir = Files.createTempDirectory("kiyori-gen-logs-test").toFile()
        try {
            val runningFile = File(tempDir, "11111111-1111-1111-1111-111111111111.jsonl").apply {
                writeText(
                    listOf(
                        """{"sequence":1,"time":"2026-12-25 11:00:00.000 +0800","source":"任务","node":"","message":"开始 · 风景画生成","error":false}""",
                        """{"sequence":2,"time":"2026-12-25 11:00:01.000 +0800","source":"参数","node":"","message":"{\"prompt\":\"private prompt text\"}","error":false}""",
                        """{"sequence":3,"time":"2026-12-25 11:00:02.000 +0800","source":"进度","node":"KSampler","message":"采样 5/20","error":false}""",
                    ).joinToString("\n") + "\n",
                    Charsets.UTF_8,
                )
            }
            val finishedFile = File(tempDir, "22222222-2222-2222-2222-222222222222.jsonl").apply {
                writeText(
                    listOf(
                        """{"sequence":1,"time":"2026-12-25 10:00:00.000 +0800","source":"任务","node":"","message":"开始 · 肖像生成 Bearer secret-token-123","error":false}""",
                        """{"sequence":2,"time":"2026-12-25 10:00:05.000 +0800","source":"节点","node":"VAEDecode","message":"解码完成","error":false}""",
                        """{"sequence":3,"time":"2026-12-25 10:00:06.000 +0800","source":"终态","node":"","message":"完成 · 1 张","error":false}""",
                    ).joinToString("\n") + "\n",
                    Charsets.UTF_8,
                )
            }

            val sessions = readImageGenerationLogSessions(tempDir)
            assertEquals(2, sessions.size)

            val runningSession = sessions.single { it.taskId == "11111111-1111-1111-1111-111111111111" }
            assertTrue(runningSession.isRunning)
            assertEquals("运行中", runningSession.status)
            assertEquals(1, runningSession.nodeCount)
            assertEquals(3, runningSession.entryCount)
            assertFalse(runningSession.redactedSummary.contains("private prompt text"))

            val finishedSession = sessions.single { it.taskId == "22222222-2222-2222-2222-222222222222" }
            assertFalse(finishedSession.isRunning)
            assertEquals("完成", finishedSession.status)
            assertFalse(finishedSession.title.contains("secret-token-123"))

            // Timeline read hides raw workflow/prompt parameters by default
            val timeline = readImageGenerationLogEntries(runningFile, includeParameters = false)
            assertEquals(3, timeline.size)
            assertEquals(IMAGE_GENERATION_PROMPT_MASK, timeline[1].message)
            assertFalse(timeline.any { it.message.contains("private prompt text") })

            // Scoped clear must delete finished archived task and PROTECT active running task!
            val clearResult = clearArchivedImageGenerationLogs(tempDir)
            assertEquals(1, clearResult.deletedCount)
            assertEquals(1, clearResult.skippedActiveCount)
            assertEquals(0, clearResult.failedCount)
            assertTrue("Running generation log file must remain untouched", runningFile.exists())
            assertFalse("Archived finished generation log file should be deleted", finishedFile.exists())

            // Re-parsing running file proves strictly read-only inspection never altered it
            assertNotNull(parseImageGenerationLogSession(runningFile))

            // Export scope preview describes explicit source and redaction boundary
            val scopePreview = LogcatExportHelper.describeExportScope(
                source = LogConsoleSource.IMAGE_GENERATION,
                selectedImageSession = runningSession,
            )
            assertTrue(scopePreview.includedSource.contains(runningSession.title))
            assertTrue(scopePreview.excludedSensitiveItems.isNotEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
