package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

// DataStore 实例
private val Context.displayPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "display_preferences"
)

/**
 * DisplayPreferencesManager
 * 管理系统显示与行为相关的偏好设置
 * 使用单例模式，避免重复创建实例
 */
class DisplayPreferencesManager private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: DisplayPreferencesManager? = null

        fun getInstance(context: Context): DisplayPreferencesManager {
            return INSTANCE ?: synchronized(this) {
                val instance = DisplayPreferencesManager(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }

        // 显示相关设置的 Key
        private val KEY_SHOW_FPS_COUNTER = booleanPreferencesKey("show_fps_counter")
        private val KEY_ENABLE_REPLY_NOTIFICATION = booleanPreferencesKey("enable_reply_notification")
        private val KEY_ENABLE_REPLY_NOTIFICATION_SOUND =
            booleanPreferencesKey("enable_reply_notification_sound")
        private val KEY_ENABLE_REPLY_NOTIFICATION_VIBRATION =
            booleanPreferencesKey("enable_reply_notification_vibration")
        private val KEY_ENABLE_ENTER_TO_SEND = booleanPreferencesKey("enable_enter_to_send")
        private val KEY_ENABLE_NAVIGATION_ANIMATION =
            booleanPreferencesKey("enable_navigation_animation")
        private val KEY_START_WITH_NEW_CHAT =
            booleanPreferencesKey("start_with_new_chat")

        // 全局用户资料的 Key
        private val KEY_GLOBAL_USER_AVATAR_URI = stringPreferencesKey("global_user_avatar_uri")
        private val KEY_GLOBAL_USER_NAME = stringPreferencesKey("global_user_name")

        // 自动化显示与行为相关设置的 Key
        private val KEY_ENABLE_BACKGROUND_KEEP_ALIVE =
            booleanPreferencesKey("enable_background_keep_alive")
        private val KEY_ENABLE_EXPERIMENTAL_VIRTUAL_DISPLAY =
            booleanPreferencesKey("enable_experimental_virtual_display")
        private val KEY_HIDE_RUNTIME_TASK_VIEW =
            booleanPreferencesKey("hide_runtime_task_view")

        private val KEY_SCREENSHOT_FORMAT = stringPreferencesKey("screenshot_format")
        private val KEY_SCREENSHOT_QUALITY = intPreferencesKey("screenshot_quality")
        private val KEY_SCREENSHOT_SCALE_PERCENT = intPreferencesKey("screenshot_scale_percent")
        private val KEY_VISIT_WEB_WAIT_SECONDS = intPreferencesKey("visit_web_wait_seconds")
        private val KEY_TOOLPKG_HOOK_TIMEOUT_SECONDS = intPreferencesKey("toolpkg_hook_timeout_seconds")

        // 虚拟屏幕与 AI 控屏偏好设置的 Key
        private val KEY_ENABLE_SCREEN_CONTROL_PLUGIN = booleanPreferencesKey("enable_screen_control_plugin")
        private val KEY_VIRTUAL_DISPLAY_BITRATE_KBPS = intPreferencesKey("virtual_display_bitrate_kbps")
        private val KEY_ENABLE_NATIVE_SURFACE_MIRROR = booleanPreferencesKey("enable_native_surface_mirror")
        private val KEY_ENABLE_MULTI_WINDOW_AUTOMATION = booleanPreferencesKey("enable_multi_window_automation")
        private val KEY_SCREEN_CONTROL_FINISH_BEHAVIOR = stringPreferencesKey("screen_control_finish_behavior")
        private val KEY_SMALL_WINDOW_SIZE_PRESET = stringPreferencesKey("small_window_size_preset")
        private val KEY_ENABLE_SMALL_WINDOW_AURA_GLOW = booleanPreferencesKey("enable_small_window_aura_glow")
        private val KEY_SMALL_WINDOW_RECENT_APPS = stringPreferencesKey("small_window_recent_apps")

        // 工具折叠设置（多个只读工具 / 多个任意工具 / 全部工具）
        private val KEY_TOOL_COLLAPSE_MODE = stringPreferencesKey("tool_collapse_mode")

        // 可视化回答（Visual Answers）全局开关与密度
        private val KEY_ENABLE_VISUAL_ANSWERS = booleanPreferencesKey("enable_visual_answers")
        private val KEY_VISUAL_ANSWER_DENSITY = stringPreferencesKey("visual_answer_density")
    }

    /**
     * 是否显示FPS计数器
     * 默认值：false
     */
    val showFpsCounter: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_SHOW_FPS_COUNTER] ?: false
        }

    /**
     * 是否启用回复通知
     * 默认值：true
     */
    val enableReplyNotification: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_REPLY_NOTIFICATION] ?: true
        }

    /**
     * 是否启用回复通知提示音
     * 默认值：false
     */
    val enableReplyNotificationSound: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_REPLY_NOTIFICATION_SOUND] ?: false
        }

    /**
     * 是否启用回复通知震动
     * 默认值：false
     */
    val enableReplyNotificationVibration: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_REPLY_NOTIFICATION_VIBRATION] ?: false
        }

    /**
     * 是否启用回车发送
     * 默认值：false
     */
    val enableEnterToSend: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_ENTER_TO_SEND] ?: false
        }

    /**
     * 是否启用新版导航动画
     * 默认值：true
     */
    val enableNavigationAnimation: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_NAVIGATION_ANIMATION] ?: true
        }

    /**
     * 是否每次启动应用时新建空白聊天
     * 默认值：false
     */
    val startWithNewChat: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_START_WITH_NEW_CHAT] ?: false
        }

    /**
     * 全局用户头像URI
     */
    val globalUserAvatarUri: Flow<String?> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_GLOBAL_USER_AVATAR_URI]
        }

    /**
     * 全局用户名称
     */
    val globalUserName: Flow<String?> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_GLOBAL_USER_NAME]
        }

    val enableBackgroundKeepAlive: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_BACKGROUND_KEEP_ALIVE] ?: false
        }

    val enableExperimentalVirtualDisplay: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_EXPERIMENTAL_VIRTUAL_DISPLAY] ?: true
        }

    val hideRuntimeTaskView: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_HIDE_RUNTIME_TASK_VIEW] ?: false
        }

    val screenshotFormat: Flow<String> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_SCREENSHOT_FORMAT] ?: "JPG"
        }

    val screenshotQuality: Flow<Int> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_SCREENSHOT_QUALITY] ?: 75
        }

    val screenshotScalePercent: Flow<Int> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_SCREENSHOT_SCALE_PERCENT] ?: 75
        }

    val visitWebWaitSeconds: Flow<Int> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_VISIT_WEB_WAIT_SECONDS] ?: 0
        }

    val toolPkgHookTimeoutSeconds: Flow<Int> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_TOOLPKG_HOOK_TIMEOUT_SECONDS] ?: 10
        }

    val virtualDisplayBitrateKbps: Flow<Int> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_VIRTUAL_DISPLAY_BITRATE_KBPS] ?: 3000
        }

    /** M5 实验开关：API 31+ 虚拟屏宿主 Surface 零拷贝直投镜像（默认关闭，回退至 H.264 预览）。 */
    val enableNativeSurfaceMirror: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_NATIVE_SURFACE_MIRROR] ?: false
        }

    /** M6 实验开关：多窗口串行协同自动化（默认关闭）。 */
    val enableMultiWindowAutomation: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_MULTI_WINDOW_AUTOMATION] ?: false
        }

    /** AI 控屏原生插件总开关（默认开启；关闭后向对话注入 0 Token 且不暴露控屏工具）。 */
    val enableScreenControlPlugin: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_SCREEN_CONTROL_PLUGIN] ?: true
        }

    /** AI 控屏小窗任务完成后默认收尾策略（默认几秒后自动收起到顶栏，省电且可随时点开复用）。 */
    val screenControlFinishBehavior: Flow<ScreenControlFinishBehavior> =
        context.displayPreferencesDataStore.data.map { preferences ->
            ScreenControlFinishBehavior.fromValue(preferences[KEY_SCREEN_CONTROL_FINISH_BEHAVIOR])
        }

    /** AI 控屏小窗默认尺寸预设（精巧 / 标准 / 大窗）。 */
    val smallWindowSizePreset: Flow<SmallWindowSizePreset> =
        context.displayPreferencesDataStore.data.map { preferences ->
            SmallWindowSizePreset.fromValue(preferences[KEY_SMALL_WINDOW_SIZE_PRESET])
        }

    /** AI 执行小窗接管时是否显示画面内缘柔和流光动效（默认开启）。 */
    val enableSmallWindowAuraGlow: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_SMALL_WINDOW_AURA_GLOW] ?: true
        }

    /** 最近在小窗启动过的应用包名列表（用于启动器智能置顶）。 */
    val smallWindowRecentApps: Flow<List<String>> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_SMALL_WINDOW_RECENT_APPS]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
        }

    val toolCollapseMode: Flow<ToolCollapseMode> =
        context.displayPreferencesDataStore.data.map { preferences ->
            ToolCollapseMode.fromValue(preferences[KEY_TOOL_COLLAPSE_MODE])
        }

    /** 可视化回答全局总开关（默认开启；关闭后向对话注入 0 Token 且不挂载新图形）。 */
    val enableVisualAnswers: Flow<Boolean> =
        context.displayPreferencesDataStore.data.map { preferences ->
            preferences[KEY_ENABLE_VISUAL_ANSWERS] ?: true
        }

    /** 可视化回答密度偏好（精简 / 智能 / 丰富）。 */
    val visualAnswerDensity: Flow<VisualAnswerDensity> =
        context.displayPreferencesDataStore.data.map { preferences ->
            VisualAnswerDensity.fromValue(preferences[KEY_VISUAL_ANSWER_DENSITY])
        }

    /**
     * 保存显示设置
     */
    suspend fun saveDisplaySettings(
        showFpsCounter: Boolean? = null,
        enableReplyNotification: Boolean? = null,
        enableReplyNotificationSound: Boolean? = null,
        enableReplyNotificationVibration: Boolean? = null,
        enableEnterToSend: Boolean? = null,
        enableNavigationAnimation: Boolean? = null,
        startWithNewChat: Boolean? = null,
        globalUserAvatarUri: String? = null,
        globalUserName: String? = null,
        enableBackgroundKeepAlive: Boolean? = null,
        enableExperimentalVirtualDisplay: Boolean? = null,
        hideRuntimeTaskView: Boolean? = null,
        screenshotFormat: String? = null,
        screenshotQuality: Int? = null,
        screenshotScalePercent: Int? = null,
        visitWebWaitSeconds: Int? = null,
        toolPkgHookTimeoutSeconds: Int? = null,
        virtualDisplayBitrateKbps: Int? = null,
        enableNativeSurfaceMirror: Boolean? = null,
        enableMultiWindowAutomation: Boolean? = null,
        enableScreenControlPlugin: Boolean? = null,
        screenControlFinishBehavior: ScreenControlFinishBehavior? = null,
        smallWindowSizePreset: SmallWindowSizePreset? = null,
        enableSmallWindowAuraGlow: Boolean? = null,
        smallWindowRecentApps: List<String>? = null,
        toolCollapseMode: ToolCollapseMode? = null,
        enableVisualAnswers: Boolean? = null,
        visualAnswerDensity: VisualAnswerDensity? = null,
    ) {
        context.displayPreferencesDataStore.edit { preferences ->
            showFpsCounter?.let { preferences[KEY_SHOW_FPS_COUNTER] = it }
            enableReplyNotification?.let { preferences[KEY_ENABLE_REPLY_NOTIFICATION] = it }
            enableReplyNotificationSound?.let {
                preferences[KEY_ENABLE_REPLY_NOTIFICATION_SOUND] = it
            }
            enableReplyNotificationVibration?.let {
                preferences[KEY_ENABLE_REPLY_NOTIFICATION_VIBRATION] = it
            }
            enableEnterToSend?.let { preferences[KEY_ENABLE_ENTER_TO_SEND] = it }
            enableNavigationAnimation?.let {
                preferences[KEY_ENABLE_NAVIGATION_ANIMATION] = it
            }
            startWithNewChat?.let {
                preferences[KEY_START_WITH_NEW_CHAT] = it
            }
            globalUserAvatarUri?.let { preferences[KEY_GLOBAL_USER_AVATAR_URI] = it }
            globalUserName?.let { preferences[KEY_GLOBAL_USER_NAME] = it }
            enableBackgroundKeepAlive?.let {
                preferences[KEY_ENABLE_BACKGROUND_KEEP_ALIVE] = it
            }
            enableExperimentalVirtualDisplay?.let {
                preferences[KEY_ENABLE_EXPERIMENTAL_VIRTUAL_DISPLAY] = it
            }
            hideRuntimeTaskView?.let {
                preferences[KEY_HIDE_RUNTIME_TASK_VIEW] = it
            }
            screenshotFormat?.let { preferences[KEY_SCREENSHOT_FORMAT] = it }
            screenshotQuality?.let { preferences[KEY_SCREENSHOT_QUALITY] = it }
            screenshotScalePercent?.let { preferences[KEY_SCREENSHOT_SCALE_PERCENT] = it }
            visitWebWaitSeconds?.let { preferences[KEY_VISIT_WEB_WAIT_SECONDS] = it.coerceAtLeast(0) }
            toolPkgHookTimeoutSeconds?.let {
                preferences[KEY_TOOLPKG_HOOK_TIMEOUT_SECONDS] = it.coerceIn(1, 60)
            }
            virtualDisplayBitrateKbps?.let { preferences[KEY_VIRTUAL_DISPLAY_BITRATE_KBPS] = it }
            enableNativeSurfaceMirror?.let { preferences[KEY_ENABLE_NATIVE_SURFACE_MIRROR] = it }
            enableMultiWindowAutomation?.let { preferences[KEY_ENABLE_MULTI_WINDOW_AUTOMATION] = it }
            enableScreenControlPlugin?.let { preferences[KEY_ENABLE_SCREEN_CONTROL_PLUGIN] = it }
            screenControlFinishBehavior?.let { preferences[KEY_SCREEN_CONTROL_FINISH_BEHAVIOR] = it.value }
            smallWindowSizePreset?.let { preferences[KEY_SMALL_WINDOW_SIZE_PRESET] = it.value }
            enableSmallWindowAuraGlow?.let { preferences[KEY_ENABLE_SMALL_WINDOW_AURA_GLOW] = it }
            smallWindowRecentApps?.let { list ->
                preferences[KEY_SMALL_WINDOW_RECENT_APPS] = list
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .take(12)
                    .joinToString(",")
            }
            toolCollapseMode?.let { preferences[KEY_TOOL_COLLAPSE_MODE] = it.value }
            enableVisualAnswers?.let { preferences[KEY_ENABLE_VISUAL_ANSWERS] = it }
            visualAnswerDensity?.let { preferences[KEY_VISUAL_ANSWER_DENSITY] = it.value }
        }
    }

    fun isExperimentalVirtualDisplayEnabled(): Boolean {
        return runBlocking {
            enableExperimentalVirtualDisplay.first()
        }
    }

    fun getScreenshotFormat(): String {
        return runBlocking {
            screenshotFormat.first()
        }
    }

    fun getScreenshotQuality(): Int {
        return runBlocking {
            screenshotQuality.first()
        }
    }

    fun getScreenshotScalePercent(): Int {
        return runBlocking {
            screenshotScalePercent.first()
        }
    }

    fun getVisitWebWaitSeconds(): Int {
        return runBlocking {
            visitWebWaitSeconds.first()
        }
    }

    fun getToolPkgHookTimeoutSeconds(): Int {
        return runBlocking {
            toolPkgHookTimeoutSeconds.first()
        }
    }

    fun getVirtualDisplayBitrateKbps(): Int {
        return runBlocking {
            virtualDisplayBitrateKbps.first()
        }
    }

    fun isNativeSurfaceMirrorEnabled(): Boolean {
        return runBlocking {
            enableNativeSurfaceMirror.first()
        }
    }

    fun isMultiWindowAutomationEnabled(): Boolean {
        return runBlocking {
            enableMultiWindowAutomation.first()
        }
    }

    fun isScreenControlPluginEnabled(): Boolean {
        return runBlocking {
            enableScreenControlPlugin.first()
        }
    }

    fun getScreenControlFinishBehavior(): ScreenControlFinishBehavior {
        return runBlocking {
            screenControlFinishBehavior.first()
        }
    }

    fun getSmallWindowSizePreset(): SmallWindowSizePreset {
        return runBlocking {
            smallWindowSizePreset.first()
        }
    }

    fun isSmallWindowAuraGlowEnabled(): Boolean {
        return runBlocking {
            enableSmallWindowAuraGlow.first()
        }
    }

    fun getSmallWindowRecentApps(): List<String> {
        return runBlocking {
            smallWindowRecentApps.first()
        }
    }

    suspend fun recordSmallWindowRecentApp(packageName: String) {
        val cleaned = packageName.trim()
        if (cleaned.isEmpty()) return
        context.displayPreferencesDataStore.edit { preferences ->
            val current = preferences[KEY_SMALL_WINDOW_RECENT_APPS]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && it != cleaned }
                ?: emptyList()
            val updated = (listOf(cleaned) + current).take(12)
            preferences[KEY_SMALL_WINDOW_RECENT_APPS] = updated.joinToString(",")
        }
    }

    /**
     * 重置所有显示设置为默认值
     */
    suspend fun resetDisplaySettings() {
        context.displayPreferencesDataStore.edit { preferences ->
            preferences[KEY_SHOW_FPS_COUNTER] = false
            preferences[KEY_ENABLE_REPLY_NOTIFICATION] = true
            preferences[KEY_ENABLE_REPLY_NOTIFICATION_SOUND] = false
            preferences[KEY_ENABLE_REPLY_NOTIFICATION_VIBRATION] = false
            preferences[KEY_ENABLE_ENTER_TO_SEND] = false
            preferences.remove(KEY_ENABLE_NAVIGATION_ANIMATION)
            preferences[KEY_START_WITH_NEW_CHAT] = false
            preferences.remove(KEY_GLOBAL_USER_AVATAR_URI)
            preferences.remove(KEY_GLOBAL_USER_NAME)
            preferences[KEY_ENABLE_BACKGROUND_KEEP_ALIVE] = false
            preferences[KEY_ENABLE_EXPERIMENTAL_VIRTUAL_DISPLAY] = true
            preferences[KEY_HIDE_RUNTIME_TASK_VIEW] = false
            preferences.remove(KEY_SCREENSHOT_FORMAT)
            preferences.remove(KEY_SCREENSHOT_QUALITY)
            preferences.remove(KEY_SCREENSHOT_SCALE_PERCENT)
            preferences.remove(KEY_VISIT_WEB_WAIT_SECONDS)
            preferences.remove(KEY_TOOLPKG_HOOK_TIMEOUT_SECONDS)
            preferences.remove(KEY_VIRTUAL_DISPLAY_BITRATE_KBPS)
            preferences.remove(KEY_ENABLE_NATIVE_SURFACE_MIRROR)
            preferences.remove(KEY_ENABLE_MULTI_WINDOW_AUTOMATION)
            preferences.remove(KEY_ENABLE_SCREEN_CONTROL_PLUGIN)
            preferences.remove(KEY_SCREEN_CONTROL_FINISH_BEHAVIOR)
            preferences.remove(KEY_SMALL_WINDOW_SIZE_PRESET)
            preferences.remove(KEY_ENABLE_SMALL_WINDOW_AURA_GLOW)
            preferences.remove(KEY_SMALL_WINDOW_RECENT_APPS)
            preferences.remove(KEY_TOOL_COLLAPSE_MODE)
        }
    }
}

enum class ScreenControlFinishBehavior(
    val value: String,
    val label: String,
    val description: String,
) {
    AUTO_DOCK("auto_dock", "几秒后自动收起", "任务完成后 3 秒自动收起到顶栏管理，省电且随时可点开或续跑"),
    KEEP_OPEN("keep_open", "保持悬浮待命", "任务完成后保持小窗展示，便于立即手动接管操作"),
    AUTO_DESTROY("auto_destroy", "完成后自动销毁", "任务完成后短暂展示结果即自动销毁虚拟屏释放资源");

    companion object {
        fun fromValue(raw: String?): ScreenControlFinishBehavior =
            entries.firstOrNull { it.value == raw } ?: AUTO_DOCK
    }
}

enum class SmallWindowSizePreset(
    val value: String,
    val label: String,
    val widthFraction: Float,
) {
    COMPACT("compact", "精巧", 0.50f),
    STANDARD("standard", "标准", 0.60f),
    LARGE("large", "大窗", 0.72f);

    companion object {
        fun fromValue(raw: String?): SmallWindowSizePreset =
            entries.firstOrNull { it.value == raw } ?: STANDARD
    }
}
