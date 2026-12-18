package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjection
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.tools.AppListData
import com.ai.assistance.operit.core.tools.AutomationExecutionResult
import com.ai.assistance.operit.core.tools.SimplifiedUINode
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.UIPageResultData
import com.ai.assistance.operit.core.tools.system.ScreenCaptureActivity
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.services.FloatingChatService
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.runtime.tools.agent.ActionHandler
import com.kiyori.runtime.tools.agent.AgentConfig
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.agent.PhoneAgent
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStatus
import com.kiyori.runtime.tools.agent.parsePhoneAgentMaxSteps
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.ToolImplementations
import com.kiyori.runtime.tools.agent.session.AutomationSource
import com.kiyori.runtime.tools.agent.session.AutomationSummary
import com.kiyori.runtime.tools.agent.session.OutcomeState
import com.kiyori.runtime.tools.agent.session.OwnerIdentity
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.SafeAutomationEvent
import com.kiyori.runtime.tools.agent.session.UiCapabilities
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.runtime.tools.system.MediaProjectionCaptureManager
import com.kiyori.runtime.tools.system.MediaProjectionHolder
import com.kiyori.ui.common.displays.UIAutomationProgressOverlay
import com.kiyori.ui.common.displays.UIOperationOverlay
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Base class for UI automation tools - standard version does not support UI operations */
open class StandardUITools(protected val context: Context) : ToolImplementations {

    companion object {
        private const val TAG = "UITools"
        private const val COMMAND_TIMEOUT_SECONDS = 10L
        private const val OPERATION_NOT_SUPPORTED =
                "This operation is not supported in the standard version. Please use the accessibility or debugger version."

        internal val APP_PACKAGES: MutableMap<String, String> =
                mutableMapOf(
                        // Social & Messaging
                        "微信" to "com.tencent.mm",
                        "QQ" to "com.tencent.mobileqq",
                        "微博" to "com.sina.weibo",
                        // E-commerce
                        "淘宝" to "com.taobao.taobao",
                        "京东" to "com.jingdong.app.mall",
                        "拼多多" to "com.xunmeng.pinduoduo",
                        "淘宝闪购" to "com.taobao.taobao",
                        "京东秒送" to "com.jingdong.app.mall",
                        // Lifestyle & Social
                        "小红书" to "com.xingin.xhs",
                        "豆瓣" to "com.douban.frodo",
                        "知乎" to "com.zhihu.android",
                        // Maps & Navigation
                        "高德地图" to "com.autonavi.minimap",
                        "百度地图" to "com.baidu.BaiduMap",
                        // Food & Services
                        "美团" to "com.sankuai.meituan",
                        "大众点评" to "com.dianping.v1",
                        "饿了么" to "me.ele",
                        "肯德基" to "com.yek.android.kfc.activitys",
                        // Travel
                        "携程" to "ctrip.android.view",
                        "铁路12306" to "com.MobileTicket",
                        "12306" to "com.MobileTicket",
                        "去哪儿" to "com.Qunar",
                        "去哪儿旅行" to "com.Qunar",
                        "滴滴出行" to "com.sdu.did.psnger",
                        // Video & Entertainment
                        "bilibili" to "tv.danmaku.bili",
                        "哔哩哔哩" to "tv.danmaku.bili",
                        "B站" to "tv.danmaku.bili",
                        "b站" to "tv.danmaku.bili",
                        "抖音" to "com.ss.android.ugc.aweme",
                        "快手" to "com.smile.gifmaker",
                        "腾讯视频" to "com.tencent.qqlive",
                        "爱奇艺" to "com.qiyi.video",
                        "优酷视频" to "com.youku.phone",
                        "芒果TV" to "com.hunantv.imgo.activity",
                        "红果短剧" to "com.phoenix.read",
                        // Music & Audio
                        "网易云音乐" to "com.netease.cloudmusic",
                        "QQ音乐" to "com.tencent.qqmusic",
                        "汽水音乐" to "com.luna.music",
                        "喜马拉雅" to "com.ximalaya.ting.android",
                        // Reading
                        "番茄小说" to "com.dragon.read",
                        "番茄免费小说" to "com.dragon.read",
                        "七猫免费小说" to "com.kmxs.reader",
                        // Productivity
                        "飞书" to "com.ss.android.lark",
                        "QQ邮箱" to "com.tencent.androidqqmail",
                        // AI & Tools
                        "豆包" to "com.larus.nova",
                        // Health & Fitness
                        "keep" to "com.gotokeep.keep",
                        "美柚" to "com.lingan.seeyou",
                        // News & Information
                        "腾讯新闻" to "com.tencent.news",
                        "今日头条" to "com.ss.android.article.news",
                        // Real Estate
                        "贝壳找房" to "com.lianjia.beike",
                        "安居客" to "com.anjuke.android.app",
                        // Finance
                        "同花顺" to "com.hexin.plat.android",
                        // Games
                        "星穹铁道" to "com.miHoYo.hkrpg",
                        "崩坏：星穹铁道" to "com.miHoYo.hkrpg",
                        "恋与深空" to "com.papegames.lysk.cn",
                        // System & Utilities (English mappings)
                        "AndroidSystemSettings" to "com.android.settings",
                        "Android System Settings" to "com.android.settings",
                        "Android  System Settings" to "com.android.settings",
                        "Android-System-Settings" to "com.android.settings",
                        "Settings" to "com.android.settings",
                        "AudioRecorder" to "com.android.soundrecorder",
                        "audiorecorder" to "com.android.soundrecorder",
                        "Bluecoins" to "com.rammigsoftware.bluecoins",
                        "bluecoins" to "com.rammigsoftware.bluecoins",
                        "Broccoli" to "com.flauschcode.broccoli",
                        "broccoli" to "com.flauschcode.broccoli",
                        "Booking.com" to "com.booking",
                        "Booking" to "com.booking",
                        "booking.com" to "com.booking",
                        "booking" to "com.booking",
                        "BOOKING.COM" to "com.booking",
                        "Chrome" to "com.android.chrome",
                        "chrome" to "com.android.chrome",
                        "Google Chrome" to "com.android.chrome",
                        "Clock" to "com.android.deskclock",
                        "clock" to "com.android.deskclock",
                        "Contacts" to "com.android.contacts",
                        "contacts" to "com.android.contacts",
                        "Duolingo" to "com.duolingo",
                        "duolingo" to "com.duolingo",
                        "Expedia" to "com.expedia.bookings",
                        "expedia" to "com.expedia.bookings",
                        "Files" to "com.android.fileexplorer",
                        "files" to "com.android.fileexplorer",
                        "File Manager" to "com.android.fileexplorer",
                        "file manager" to "com.android.fileexplorer",
                        "gmail" to "com.google.android.gm",
                        "Gmail" to "com.google.android.gm",
                        "GoogleMail" to "com.google.android.gm",
                        "Google Mail" to "com.google.android.gm",
                        "GoogleFiles" to "com.google.android.apps.nbu.files",
                        "googlefiles" to "com.google.android.apps.nbu.files",
                        "FilesbyGoogle" to "com.google.android.apps.nbu.files",
                        "GoogleCalendar" to "com.google.android.calendar",
                        "Google-Calendar" to "com.google.android.calendar",
                        "Google Calendar" to "com.google.android.calendar",
                        "google-calendar" to "com.google.android.calendar",
                        "google calendar" to "com.google.android.calendar",
                        "GoogleChat" to "com.google.android.apps.dynamite",
                        "Google Chat" to "com.google.android.apps.dynamite",
                        "Google-Chat" to "com.google.android.apps.dynamite",
                        "GoogleClock" to "com.google.android.deskclock",
                        "Google Clock" to "com.google.android.deskclock",
                        "Google-Clock" to "com.google.android.deskclock",
                        "GoogleContacts" to "com.google.android.contacts",
                        "Google-Contacts" to "com.google.android.contacts",
                        "Google Contacts" to "com.google.android.contacts",
                        "google-contacts" to "com.google.android.contacts",
                        "google contacts" to "com.google.android.contacts",
                        "GoogleDocs" to "com.google.android.apps.docs.editors.docs",
                        "Google Docs" to "com.google.android.apps.docs.editors.docs",
                        "googledocs" to "com.google.android.apps.docs.editors.docs",
                        "google docs" to "com.google.android.apps.docs.editors.docs",
                        "Google Drive" to "com.google.android.apps.docs",
                        "Google-Drive" to "com.google.android.apps.docs",
                        "google drive" to "com.google.android.apps.docs",
                        "google-drive" to "com.google.android.apps.docs",
                        "GoogleDrive" to "com.google.android.apps.docs",
                        "Googledrive" to "com.google.android.apps.docs",
                        "googledrive" to "com.google.android.apps.docs",
                        "GoogleFit" to "com.google.android.apps.fitness",
                        "googlefit" to "com.google.android.apps.fitness",
                        "GoogleKeep" to "com.google.android.keep",
                        "googlekeep" to "com.google.android.keep",
                        "GoogleMaps" to "com.google.android.apps.maps",
                        "Google Maps" to "com.google.android.apps.maps",
                        "googlemaps" to "com.google.android.apps.maps",
                        "google maps" to "com.google.android.apps.maps",
                        "Google Play Books" to "com.google.android.apps.books",
                        "Google-Play-Books" to "com.google.android.apps.books",
                        "google play books" to "com.google.android.apps.books",
                        "google-play-books" to "com.google.android.apps.books",
                        "GooglePlayBooks" to "com.google.android.apps.books",
                        "googleplaybooks" to "com.google.android.apps.books",
                        "GooglePlayStore" to "com.android.vending",
                        "Google Play Store" to "com.android.vending",
                        "Google-Play-Store" to "com.android.vending",
                        "GoogleSlides" to "com.google.android.apps.docs.editors.slides",
                        "Google Slides" to "com.google.android.apps.docs.editors.slides",
                        "Google-Slides" to "com.google.android.apps.docs.editors.slides",
                        "GoogleTasks" to "com.google.android.apps.tasks",
                        "Google Tasks" to "com.google.android.apps.tasks",
                        "Google-Tasks" to "com.google.android.apps.tasks",
                        "Joplin" to "net.cozic.joplin",
                        "joplin" to "net.cozic.joplin",
                        "McDonald" to "com.mcdonalds.app",
                        "mcdonald" to "com.mcdonalds.app",
                        "Osmand" to "net.osmand",
                        "osmand" to "net.osmand",
                        "PiMusicPlayer" to "com.Project100Pi.themusicplayer",
                        "pimusicplayer" to "com.Project100Pi.themusicplayer",
                        "Quora" to "com.quora.android",
                        "quora" to "com.quora.android",
                        "Reddit" to "com.reddit.frontpage",
                        "reddit" to "com.reddit.frontpage",
                        "RetroMusic" to "code.name.monkey.retromusic",
                        "retromusic" to "code.name.monkey.retromusic",
                        "SimpleCalendarPro" to "com.scientificcalculatorplus.simplecalculator.basiccalculator.mathcalc",
                        "SimpleSMSMessenger" to "com.simplemobiletools.smsmessenger",
                        "Telegram" to "org.telegram.messenger",
                        "temu" to "com.einnovation.temu",
                        "Temu" to "com.einnovation.temu",
                        "Tiktok" to "com.zhiliaoapp.musically",
                        "tiktok" to "com.zhiliaoapp.musically",
                        "Twitter" to "com.twitter.android",
                        "twitter" to "com.twitter.android",
                        "X" to "com.twitter.android",
                        "VLC" to "org.videolan.vlc",
                        "WeChat" to "com.tencent.mm",
                        "wechat" to "com.tencent.mm",
                        "Whatsapp" to "com.whatsapp",
                        "WhatsApp" to "com.whatsapp"
                )

        fun addAppPackages(packages: Map<String, String>) {
            APP_PACKAGES.putAll(packages)
        }

        private var appsScanned = false

        internal val SYSTEM_APP_SYNONYM_GROUPS: List<Pair<Set<String>, List<String>>> = listOf(
            setOf("计算器", "calculator", "calc") to listOf("calculator", "calc"),
            setOf("时钟", "闹钟", "clock", "alarm", "deskclock") to listOf("deskclock", "clock", "alarm"),
            setOf("备忘录", "笔记", "便签", "记事本", "荣耀笔记", "notes", "notepad", "memo") to listOf("notepad", "notes", "memo", "note"),
            setOf("设置", "系统设置", "settings") to listOf("com.android.settings", ".settings"),
            setOf("图库", "相册", "照片", "gallery", "photos") to listOf("gallery", "photos", "album"),
            setOf("相机", "照相机", "camera") to listOf("camera"),
            setOf("日历", "calendar") to listOf("calendar"),
            setOf("文件管理", "文件", "我的文件", "files", "filemanager") to listOf("filemanager", "fileexplorer", "documentsui", "files"),
            setOf("电话", "拨号", "phone", "dialer") to listOf("dialer", "contacts", "telecom"),
            setOf("短信", "信息", "messages", "sms") to listOf("mms", "messaging"),
            setOf("录音机", "录音", "recorder") to listOf("soundrecorder", "recorder"),
        )

        /**
         * 纯函数系统应用名称匹配器：优先精确/忽略大小写匹配，其次按常见中文别名与包名关键词匹配桌面可见系统应用。
         */
        internal fun resolveAppFromCatalog(
            query: String,
            entries: Map<String, String>,
        ): String? {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return null
            val lowered = trimmed.lowercase(Locale.getDefault())
            entries[trimmed]?.let { return it }
            entries[lowered]?.let { return it }

            // 模糊标签匹配（例如 "笔记" 命中 "荣耀笔记"）
            entries.entries.firstOrNull { (label, _) ->
                val l = label.trim().lowercase(Locale.getDefault())
                l == lowered || (lowered.length >= 2 && (l.contains(lowered) || lowered.contains(l)))
            }?.let { return it.value }

            // 同义词 + 包名特征匹配（例如 "备忘录" -> com.hihonor.notepad / "计算器" -> com.hihonor.calculator）
            val matchedGroup = SYSTEM_APP_SYNONYM_GROUPS.firstOrNull { (aliases, _) ->
                lowered in aliases || aliases.any { it.length >= 2 && lowered.contains(it) }
            }
            if (matchedGroup != null) {
                val (aliases, pkgKeywords) = matchedGroup
                entries.entries.firstOrNull { (label, _) ->
                    val l = label.trim().lowercase(Locale.getDefault())
                    aliases.any { alias -> l == alias || (alias.length >= 2 && l.contains(alias)) }
                }?.let { return it.value }

                val distinctPkgs = entries.values.distinct()
                for (kw in pkgKeywords) {
                    distinctPkgs.firstOrNull { pkg ->
                        pkg.lowercase(Locale.US).contains(kw)
                    }?.let { return it }
                }
            }
            return null
        }

        fun scanAndAddInstalledApps(context: Context) {
            if (appsScanned) return
            synchronized(this) {
                if (appsScanned) return
                AppLogger.d(TAG, "Scanning launcher & installed applications (including system apps) to supplement APP_PACKAGES...")
                val pm = context.packageManager
                try {
                    val newPackages = linkedMapOf<String, String>()

                    // 1. 优先扫描全部桌面可启动应用（ACTION_MAIN + CATEGORY_LAUNCHER），天然包含所有国产系统应用（计算器/时钟/备忘录/设置等）
                    val launcherIntent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                        addCategory(android.content.Intent.CATEGORY_LAUNCHER)
                    }
                    val resolveInfos = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
                    for (ri in resolveInfos) {
                        val pkg = ri.activityInfo?.packageName?.takeIf { it.isNotBlank() } ?: continue
                        val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault("")
                        if (label.isNotEmpty()) {
                            newPackages.putIfAbsent(label, pkg)
                            newPackages.putIfAbsent(label.lowercase(Locale.getDefault()), pkg)
                        }
                    }

                    // 2. 补充全部已安装应用（仅在尚未映射时加入，不覆盖桌面可启动应用）
                    val apps = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
                    for (app in apps) {
                        val pkg = app.packageName?.takeIf { it.isNotBlank() } ?: continue
                        val appName = runCatching { pm.getApplicationLabel(app).toString().trim() }.getOrDefault("")
                        if (appName.isNotEmpty()) {
                            newPackages.putIfAbsent(appName, pkg)
                            newPackages.putIfAbsent(appName.lowercase(Locale.getDefault()), pkg)
                        }
                    }

                    if (newPackages.isNotEmpty()) {
                        addAppPackages(newPackages)
                    }
                    AppLogger.d(TAG, "Found and added ${newPackages.size} application mappings (launcher=${resolveInfos.size}).")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    AppLogger.e(TAG, "Failed to scan installed applications", e)
                } finally {
                    appsScanned = true
                }
            }
        }
    }

    // UI操作反馈覆盖层（使用单例避免多窗口叠加）
    protected val operationOverlay = UIOperationOverlay.getInstance(context)

    private var cachedMediaProjection: MediaProjection? = null
    private var cachedMediaProjectionCaptureManager: MediaProjectionCaptureManager? = null

    /** Gets the current UI page/window information */
    open suspend fun getPageInfo(tool: AITool): ToolResult {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    data class UINode(
            val className: String?,
            val text: String?,
            val contentDesc: String?,
            val resourceId: String?,
            val bounds: String?,
            val isClickable: Boolean,
            val children: MutableList<UINode> = mutableListOf()
    )

    protected fun UINode.toUINode(): SimplifiedUINode {
        return SimplifiedUINode(
                className = className,
                text = text,
                contentDesc = contentDesc,
                resourceId = resourceId,
                bounds = bounds,
                isClickable = isClickable,
                children = children.map { it.toUINode() }
        )
    }

    protected data class FocusInfo(
            var packageName: String? = null,
            var activityName: String? = null
    )

    /** Simulates a tap/click at specific coordinates */
    override suspend fun tap(tool: AITool): ToolResult {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    /** Simulates a long press at specific coordinates */
    override suspend fun longPress(tool: AITool): ToolResult {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    /** Simulates a click on an element identified by resource ID or class name */
    open suspend fun clickElement(tool: AITool): ToolResult {
                    return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    /** Sets text in an input field */
    override suspend fun setInputText(tool: AITool): ToolResult {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    /** Simulates pressing a specific key */
    override suspend fun pressKey(tool: AITool): ToolResult {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    /** Performs a swipe gesture */
    override suspend fun swipe(tool: AITool): ToolResult {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                error = OPERATION_NOT_SUPPORTED
        )
    }

    /**
     * Executes a lightweight UI automation subagent loop using the UI_CONTROLLER function type.
     * This subagent uses the UI_AUTOMATION_AGENT_PROMPT and returns an AutomationExecutionResult
     * that contains a log of all <think>/<answer> pairs and parsed actions.
     */
    open suspend fun runUiSubAgent(tool: AITool, onStep: ((com.kiyori.runtime.tools.agent.StepResult) -> Unit)? = null): ToolResult {
        val intent = tool.parameters.find { it.name == "intent" }?.value
        val maxSteps = try {
            parsePhoneAgentMaxSteps(tool.parameters.find { it.name == "max_steps" }?.value, intent.orEmpty())
        } catch (invalid: IllegalArgumentException) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = invalid.message)
        }
        val requestedAgentId = tool.parameters.find { it.name == "agent_id" }?.value
        val targetApp = tool.parameters.find { it.name == "target_app" }?.value
        val rawLaunchMode = tool.parameters.find { it.name == "launch_mode" }?.value
        val rawVirtualScreen = tool.parameters.find { it.name == "virtual_screen" }?.value
        val launchMode = try {
            PhoneAgentLaunchMode.parse(rawLaunchMode, hasTargetApp = !targetApp.isNullOrBlank())
        } catch (invalid: IllegalArgumentException) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = invalid.message)
        }

        if (intent.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Missing required parameter: intent"
            )
        }

        val uiConfig = EnhancedAIService.getModelConfigForFunction(context, FunctionType.UI_CONTROLLER)
        if (!uiConfig.enableDirectImageProcessing) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "当前 UI 控制器模型未启用识图能力，请在设置-功能模型中为 UI 控制器功能选择支持图片理解的模型后再试。"
            )
        }

        // B01 宿主侧二次参数冲突校验：拒绝 default + virtual_screen=true、自定义 agent_id + virtual_screen=false 等冲突组合
        val targetSpec = when (val resolved = PhoneActionPolicy.resolveTargetSpec(requestedAgentId, rawVirtualScreen)) {
            is PhoneActionPolicy.TargetResolution.Valid -> resolved.spec
            is PhoneActionPolicy.TargetResolution.Conflict -> {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = resolved.message,
                )
            }
        }
        val agentId = targetSpec.agentId
        val wantsVirtualScreen = targetSpec.isHostedVirtual

        val runtimeCtx = ToolExecutionManager.currentToolRuntimeContext()
        val turn = runtimeCtx?.screenControlTurn
        val rejection = turn?.admit(intent, agentId)
            ?: if (com.kiyori.runtime.tools.agent.KeypadSequence.parse(intent).conflict) {
                "KEYPAD_CONFLICT: 无法确定唯一按键序列，未发送输入。"
            } else null
        if (rejection != null) return ToolResult(tool.name, false, StringResultData(""), rejection)
        val automationSource = AutomationSource.fromCaller(runtimeCtx?.callerChatId)
        val owner = OwnerIdentity(
            ownerKey = runtimeCtx?.callerChatId?.let { "chat:$it" } ?: "agent:$agentId",
            source = automationSource,
            callerChatId = runtimeCtx?.callerChatId,
            callerTurnId = turn?.id,
            legacyAgentId = agentId,
        )
        val runId = PhoneAutomationCoordinator.newRunId()
        val taskLogStore = PhoneAutomationTaskLogStore.getInstance(context)
        val taskLogId = taskLogStore.startTask(
            source = automationSource.wireValue,
            intent = intent,
            targetApp = targetApp,
            agentId = agentId,
            maxSteps = maxSteps,
            preferredTaskId = runId,
        )
        val startedMonoMs = android.os.SystemClock.elapsedRealtime()
        var loggedSteps = 0

        return try {
            val uiService = EnhancedAIService.getAIServiceForFunction(context, FunctionType.UI_CONTROLLER)
            val uiModelParameters = runCatching {
                EnhancedAIService.getModelParametersForFunction(context, FunctionType.UI_CONTROLLER)
            }.getOrDefault(emptyList())
            val uiModelName = runCatching {
                EnhancedAIService.getProviderAndModelForFunction(context, FunctionType.UI_CONTROLLER).second
            }.getOrDefault("").ifBlank { uiConfig.modelName }
            val userThinkingEnabled = runCatching {
                ApiPreferences.getInstance(context).enableThinkingModeFlow.first()
            }.getOrDefault(false)
            val fallbackSupportsNodeActions = !wantsVirtualScreen && UIHierarchyManager.isServiceConnected()
            val fallbackPrompt = buildUiAutomationSystemPrompt(
                supportsNodeActions = fallbackSupportsNodeActions,
                allowedActions = null,
                isReadOnlyTask = PhoneActionPolicy.isReadOnlyIntent(intent),
                isHostedDisplay = wantsVirtualScreen,
            )

            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
            val (screenWidth, screenHeight) = if (wm != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                bounds.width() to bounds.height()
            } else {
                val metrics = context.resources.displayMetrics
                metrics.widthPixels to metrics.heightPixels
            }

            val agentConfig = AgentConfig(maxSteps = maxSteps)
            val actionHandler = ActionHandler(
                context = context,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                toolImplementations = this,
            )

            val agent = PhoneAgent(
                context = context,
                config = agentConfig,
                uiService = uiService,
                actionHandler = actionHandler,
                agentId = agentId,
                cleanupOnFinish = false,
                taskLogStore = taskLogStore,
                taskLogId = taskLogId,
                ownerIdentity = owner,
                runId = runId,
                systemPromptFactory = { caps: UiCapabilities, readOnly: Boolean ->
                    buildUiAutomationSystemPrompt(
                        supportsNodeActions = caps.supportsNodeActions,
                        allowedActions = caps.allowedActionNames(
                            hasVisualFrame = caps.captureStill,
                            isHostedDisplay = wantsVirtualScreen,
                            isReadOnlyTask = readOnly,
                        ),
                        isReadOnlyTask = readOnly,
                        isHostedDisplay = wantsVirtualScreen,
                    )
                },
                uiModelName = uiModelName,
                uiModelParameters = uiModelParameters,
                userThinkingEnabled = userThinkingEnabled,
            )

            val finalMessage = agent.run(
                task = intent,
                systemPrompt = fallbackPrompt,
                targetApp = targetApp,
                launchMode = launchMode,
                onStep = { step ->
                    loggedSteps = agent.stepCount.coerceAtLeast(loggedSteps + 1)
                    val actionLabel = step.action?.actionName ?: if (step.finished) "核验" else "观察"
                    val title = step.title?.takeIf { it.isNotBlank() } ?: actionLabel
                    taskLogStore.appendStep(
                        taskId = taskLogId,
                        stepNumber = loggedSteps,
                        title = title,
                        action = actionLabel,
                        success = step.success,
                        refreshRequired = step.refreshRequired,
                        message = step.message.orEmpty(),
                        elapsedMs = android.os.SystemClock.elapsedRealtime() - startedMonoMs,
                        receipt = step.receiptStatus,
                        durationMs = step.elapsedMs,
                        eventsSent = step.eventsSent.takeIf { step.action?.actionName != null },
                    )
                    onStep?.invoke(step)
                },
            )

            val displayId = agent.activeDisplayId ?: runCatching {
                if (wantsVirtualScreen) ShowerController.getDisplayId(agentId) else 0
            }.getOrNull()

            val success = agent.completionVerified
            turn?.finish(agentId, success, agent.lastReasonCode, agent.executedActionCount)
            val outcome = agent.lastOutcomeState
            val logStatus = when (outcome) {
                OutcomeState.VERIFIED -> PhoneAutomationTaskStatus.VERIFIED
                OutcomeState.CANCELLED -> PhoneAutomationTaskStatus.CANCELLED
                OutcomeState.FAILED -> PhoneAutomationTaskStatus.FAILED
                else -> if (success) PhoneAutomationTaskStatus.VERIFIED else PhoneAutomationTaskStatus.UNVERIFIED
            }
            taskLogStore.finishTask(
                taskId = taskLogId,
                status = logStatus,
                executedSteps = agent.stepCount,
                finalMessage = finalMessage,
                reasonCode = agent.lastReasonCode,
                cleanupState = agent.lastCleanupState.wireValue,
                lastVerifiedFact = agent.lastVerifiedFact,
            )

            val screenLabel = if (!wantsVirtualScreen) "主屏接管" else "小窗接管 ($agentId, #${displayId ?: "-"})"
            val nextActionHint = when {
                success -> null
                outcome == OutcomeState.CANCELLED -> "任务已由你停止，可根据需要重新发起。"
                agent.lastReasonCode == "SESSION_LOST" -> "虚拟屏连接已断开，请检查 Shizuku/Root 服务后重试。"
                agent.lastReasonCode in setOf("IME_OCCLUDED", "IME_POLICY_UNAVAILABLE", "NO_EDITABLE_NODE") ->
                    "请接管小窗检查输入区域，禁止盲点键盘或重放输入。"
                agent.lastReasonCode?.startsWith("KEYPAD_") == true || agent.lastReasonCode?.startsWith("OUTCOME_UNKNOWN") == true ->
                    context.getString(com.ai.assistance.operit.R.string.screen_control_resolve)
                agent.lastReasonCode?.startsWith("SENSITIVE_") == true || agent.lastReasonCode == "TAKE_OVER_REQUESTED" ->
                    "请在设备上完成敏感确认或登录操作后继续。"
                else -> "可查看执行步骤详情，或调整指令后再试。"
            }
            val safeIntent = SafeAutomationEvent.redactSensitiveText(intent, 140)
            val safeConclusion = SafeAutomationEvent.redactSensitiveText(finalMessage, 360)
            val safeFact = agent.lastVerifiedFact?.let { SafeAutomationEvent.redactSensitiveText(it, 240) }
            val safeRecentTrace = agent.recentDiagnosticTrace(8).takeIf { it.isNotBlank() }?.let {
                SafeAutomationEvent.redactSensitiveText(it, 320)
            }
            val resolvedTargetLabel = agent.lastObservedPackage ?: targetApp

            val summary = AutomationSummary(
                runId = runId,
                status = outcome.wireValue,
                screen = screenLabel,
                effect = if (agent.executedActionCount > 0) "executed" else "none",
                lastVerifiedFact = safeFact,
                reasonCode = agent.lastReasonCode,
                nextAction = nextActionHint,
                cleanup = agent.lastCleanupState.wireValue,
                targetApp = resolvedTargetLabel,
                stepsExecuted = agent.executedActionCount,
                roundsUsed = agent.stepCount,
                maxSteps = agentConfig.maxSteps,
                confirmedKeys = agent.keypadProgress,
                channel = agent.observationChannel,
            )

            // B06 根治：仅回传精简、脱敏的受控结构化摘要，绝不把 12 轮原始 LLM <think>/页面文本灌回主聊天上下文；
            // 失败/循环停止时附带最近脱敏轨迹以保障排障可观测性
            val executionMessage = buildString {
                append(
                    summary.toCompactPromptText(
                        intentSummary = safeIntent,
                        conclusion = safeConclusion,
                    ),
                )
                if (!success && !safeRecentTrace.isNullOrBlank()) {
                    appendLine()
                    append("最近轨迹：").append(safeRecentTrace)
                }
            }
            val summaryMap = buildMap<String, String> {
                put("runId", summary.runId)
                put("status", summary.status)
                put("screen", summary.screen)
                put("effect", summary.effect)
                put("cleanup", summary.cleanup)
                put("stepsExecuted", summary.stepsExecuted.toString())
                put("roundsUsed", summary.roundsUsed.toString())
                summary.confirmedKeys?.let { put("confirmedKeys", it) }
                summary.channel?.let { put("channel", it) }
                put("maxSteps", summary.maxSteps.toString())
                put("conclusion", safeConclusion)
                put("intent", safeIntent)
                summary.targetApp?.takeIf { it.isNotBlank() }?.let { put("targetApp", it) }
                summary.lastVerifiedFact?.takeIf { it.isNotBlank() }?.let { put("lastVerifiedFact", it) }
                summary.reasonCode?.takeIf { it.isNotBlank() }?.let { put("reasonCode", it) }
                summary.nextAction?.takeIf { it.isNotBlank() }?.let { put("nextAction", it) }
                if (!success && !safeRecentTrace.isNullOrBlank()) {
                    put("recentTrace", safeRecentTrace)
                }
            }

            val resultData = AutomationExecutionResult(
                functionName = "UIAutomationSubAgent",
                providedParameters = buildMap {
                    put("intent", safeIntent)
                    put("max_steps", maxSteps.toString())
                    put("launch_mode", launchMode.wireValue)
                    if (!targetApp.isNullOrBlank()) {
                        put("target_app", targetApp)
                    }
                    if (agentId != "default") {
                        put("agent_id", agentId)
                    }
                    if (wantsVirtualScreen) {
                        put("virtual_screen", "true")
                    }
                },
                agentId = agentId,
                displayId = displayId,
                executionSuccess = success,
                executionMessage = executionMessage,
                executionError = if (!success) safeConclusion else null,
                finalState = agent.lastObservedPackage?.takeIf { it.isNotBlank() }?.let { pkg ->
                    AutomationExecutionResult.UIStateInfo(
                        nodeId = "",
                        packageName = pkg,
                        activityName = "",
                    )
                },
                executionSteps = agent.stepCount,
                runId = runId,
                automationSummary = summaryMap,
            )

            ToolResult(toolName = tool.name, success = success, result = resultData, error = if (success) "" else safeConclusion)
        } catch (e: CancellationException) {
            turn?.finish(agentId, false, "user_stopped")
            taskLogStore.finishTask(
                taskId = taskLogId,
                status = PhoneAutomationTaskStatus.CANCELLED,
                executedSteps = loggedSteps,
                finalMessage = e.message?.takeIf { it.isNotBlank() } ?: "任务已取消，已执行的设备操作不会撤销。",
                reasonCode = "user_stopped",
            )
            AppLogger.e(TAG, "UI subagent cancelled", e)
            throw e
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val errMsg = "执行失败: ${e.message ?: e.javaClass.simpleName}"
            turn?.finish(agentId, false, "UNHANDLED_EXCEPTION")
            taskLogStore.finishTask(
                taskId = taskLogId,
                status = PhoneAutomationTaskStatus.FAILED,
                executedSteps = loggedSteps,
                finalMessage = errMsg,
                reasonCode = "UNHANDLED_EXCEPTION",
            )
            AppLogger.e(TAG, "Error running UI subagent", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error running UI subagent: ${e.message}",
            )
        }
    }

    private fun buildUiAutomationSystemPrompt(
        supportsNodeActions: Boolean,
        allowedActions: Set<String>? = null,
        isReadOnlyTask: Boolean = false,
        isHostedDisplay: Boolean = false,
    ): String {
        val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
        val formattedDate =
            if (useEnglish) {
                SimpleDateFormat("yyyy-MM-dd EEEE", Locale.ENGLISH).format(Date())
            } else {
                val calendar = Calendar.getInstance()
                val sdf = SimpleDateFormat("yyyy年MM月dd日", Locale.getDefault())
                val datePart = sdf.format(Date())
                val weekdayNames =
                    arrayOf(
                        "星期日",
                        "星期一",
                        "星期二",
                        "星期三",
                        "星期四",
                        "星期五",
                        "星期六"
                    )
                val weekday = weekdayNames[calendar.get(Calendar.DAY_OF_WEEK) - 1]
                "$datePart $weekday"
            }
        return FunctionalPrompts.buildUiAutomationAgentPrompt(
            currentDate = formattedDate,
            useEnglish = useEnglish,
            supportsNodeActions = supportsNodeActions,
            allowedActions = allowedActions,
            isReadOnlyTask = isReadOnlyTask,
            isHostedDisplay = isHostedDisplay,
        )
    }

    private suspend fun ensureMediaProjectionCaptureManager(): MediaProjectionCaptureManager? {
        if (MediaProjectionHolder.mediaProjection == null) {
            AppLogger.d(TAG, "captureScreenshot: Requesting MediaProjection permission...")
            withContext(Dispatchers.Main) {
                ScreenCaptureActivity.cleanStart(context)
            }

            var retries = 0
            while (MediaProjectionHolder.mediaProjection == null && retries < 20) {
                delay(500)
                retries++
            }

            if (MediaProjectionHolder.mediaProjection == null) {
                AppLogger.w(TAG, "captureScreenshot: MediaProjection permission not granted or timed out")
                return null
            }
        }

        return try {
            val projection = MediaProjectionHolder.mediaProjection ?: return null
            val manager =
                if (cachedMediaProjectionCaptureManager == null || cachedMediaProjection !== projection) {
                    try {
                        cachedMediaProjectionCaptureManager?.release()
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                    }
                    cachedMediaProjection = projection
                    MediaProjectionCaptureManager(context, projection).also {
                        cachedMediaProjectionCaptureManager = it
                    }
                } else {
                    cachedMediaProjectionCaptureManager!!
                }

            manager.setupDisplay()
            delay(200)
            manager
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "captureScreenshot: Error preparing MediaProjectionCaptureManager", e)
            try {
                cachedMediaProjectionCaptureManager?.release()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
            cachedMediaProjectionCaptureManager = null
            cachedMediaProjection = null
            null
        }
    }

    protected open suspend fun captureScreenshotToFile(tool: AITool): Pair<String?, Pair<Int, Int>?> {
        return try {
            val screenshotDir = OperitPaths.cleanOnExitDir()

            val shortName = System.currentTimeMillis().toString().takeLast(4)
            val file = File(screenshotDir, "$shortName.png")

            val manager = ensureMediaProjectionCaptureManager() ?: return Pair(null, null)

            var success = false
            var attempt = 0
            while (!success && attempt < 3) {
                success = manager.captureToFile(file)
                if (!success) {
                    delay(120)
                }
                attempt++
            }

            if (success) {
                AppLogger.d(TAG, "captureScreenshotToFile: captured via MediaProjectionCaptureManager")
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, options)
                val dimensions =
                    if (options.outWidth > 0 && options.outHeight > 0) {
                        Pair(options.outWidth, options.outHeight)
                    } else {
                        null
                    }
                Pair(file.absolutePath, dimensions)
            } else {
                AppLogger.w(TAG, "captureScreenshotToFile: MediaProjectionCaptureManager capture failed")
                Pair(null, null)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "captureScreenshotToFile failed", e)
            Pair(null, null)
        }
    }

    override suspend fun captureScreenshot(tool: AITool): Pair<String?, Pair<Int, Int>?> {
        return captureScreenshotToFile(tool)
    }

    override suspend fun captureScreenshotBitmap(tool: AITool): Pair<Bitmap?, Pair<Int, Int>?> {
        return try {
            val manager = ensureMediaProjectionCaptureManager() ?: return Pair(null, null)

            var attempt = 0
            while (attempt < 3) {
                val bitmap = manager.captureToBitmap()
                if (bitmap != null) {
                    return Pair(bitmap, Pair(bitmap.width, bitmap.height))
                }
                if (attempt < 2) {
                    delay(120)
                }
                attempt++
            }

            AppLogger.w(TAG, "captureScreenshotToFile: MediaProjectionCaptureManager capture failed")
            Pair(null, null)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "captureScreenshotBitmap failed", e)
            Pair(null, null)
        }
    }

}
