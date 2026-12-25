package com.kiyori.app.ai.screens

import com.ai.assistance.operit.data.model.FunctionType
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail

internal fun resolveKiyoriSettingsDetailScreen(
    detail: KiyoriSettingsDetail,
    anchor: KiyoriSettingsAnchor? = null,
): Screen = when (detail) {
    KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS -> Screen.AccountConnectionsSettings
    KiyoriSettingsDetail.KIYORI_ACCOUNT_DETAIL -> Screen.KiyoriAccountDetail
    KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS -> Screen.KiyoriAccountAccess
    KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY -> Screen.KiyoriAccountSecurity
    KiyoriSettingsDetail.CODEX_ACCOUNTS -> Screen.CodexAccounts
    KiyoriSettingsDetail.ANTIGRAVITY_ACCOUNT ->
        if (anchor != null) Screen.AntigravityAccountAnchored(anchor) else Screen.AntigravityAccount
    KiyoriSettingsDetail.CHATGPT_ACCOUNT_DETAIL -> Screen.ChatGptAccount
    KiyoriSettingsDetail.DEEPSEEK_ACCOUNT_DETAIL -> Screen.DeepSeekAccount
    KiyoriSettingsDetail.GITHUB_ACCOUNT_DETAIL -> Screen.GitHubAccount
    KiyoriSettingsDetail.BILIBILI_ACCOUNT_DETAIL -> Screen.BilibiliAccount
    KiyoriSettingsDetail.DOUBAO_ACCOUNT_DETAIL -> Screen.DoubaoAccount
    KiyoriSettingsDetail.BANGUMI_ACCOUNT_DETAIL -> Screen.BangumiAccount
    KiyoriSettingsDetail.SETTINGS ->
        if (anchor != null) Screen.AgentSettingsAnchored(anchor) else Screen.Settings
    KiyoriSettingsDetail.APPEARANCE_SETTINGS ->
        if (anchor != null) Screen.AppearanceSettingsAnchored(anchor) else Screen.AppearanceSettings
    KiyoriSettingsDetail.DATA_MANAGEMENT_SETTINGS -> Screen.DataManagementSettings
    KiyoriSettingsDetail.MODEL_CONFIG -> Screen.ModelConfig
    KiyoriSettingsDetail.ENGINE_MANAGEMENT -> Screen.EngineManagement
    KiyoriSettingsDetail.KIYORI_AGENT_SETTINGS ->
        if (anchor != null) Screen.KiyoriRuntimeAnchored(anchor) else Screen.KiyoriRuntime
    KiyoriSettingsDetail.CODEX_SETTINGS -> Screen.CodexSettings
    KiyoriSettingsDetail.DSH_RUNTIME_SETTINGS -> Screen.DshRuntime
    KiyoriSettingsDetail.ENGINE_TOOL_CONNECTION -> Screen.EngineToolConnection
    KiyoriSettingsDetail.ANTIGRAVITY_TOOL_CONNECTION -> Screen.AntigravityToolConnection
    KiyoriSettingsDetail.FUNCTIONAL_CONFIG -> when (anchor) {
        KiyoriSettingsAnchor.FUNCTIONAL_CHAT -> Screen.FunctionalConfigAnchored(FunctionType.CHAT)
        KiyoriSettingsAnchor.FUNCTIONAL_UI_CONTROLLER -> Screen.FunctionalConfigAnchored(FunctionType.UI_CONTROLLER)
        else -> Screen.FunctionalConfig
    }
    KiyoriSettingsDetail.MODEL_PROMPTS_SETTINGS -> Screen.ModelPromptsSettings
    KiyoriSettingsDetail.USER_PREFERENCES_SETTINGS -> Screen.UserPreferencesSettings
    KiyoriSettingsDetail.AVATAR_SETTINGS -> Screen.AvatarSettings
    KiyoriSettingsDetail.WAIFU_MODE_SETTINGS -> Screen.WaifuModeSettings
    KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS -> Screen.TextToSpeechSettings
    KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS -> Screen.SpeechToTextSettings
    KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS -> Screen.VoiceWakeupSettings
    KiyoriSettingsDetail.CONTEXT_SUMMARY_SETTINGS -> when (anchor) {
        KiyoriSettingsAnchor.CONTEXT_HISTORY_MEDIA -> Screen.ContextSummarySettingsAnchored(initialSection = 2)
        else -> Screen.ContextSummarySettings
    }
    KiyoriSettingsDetail.TOOL_PERMISSION ->
        if (anchor != null) Screen.ToolPermissionAnchored(anchor) else Screen.ToolPermission
    KiyoriSettingsDetail.TOKEN_USAGE_STATISTICS -> Screen.TokenUsageStatistics
    KiyoriSettingsDetail.EXTERNAL_HTTP_CHAT_SETTINGS -> Screen.ExternalHttpChatSettings
    KiyoriSettingsDetail.ARTIFACT_STORAGE_SETTINGS -> Screen.ArtifactStorageSettings
    KiyoriSettingsDetail.LANGUAGE_SETTINGS -> Screen.LanguageSettings
    // 兼容旧搜索/快捷方式：主题设置指向全局界面定制，全局显示指向对话与输入。
    KiyoriSettingsDetail.THEME_SETTINGS ->
        if (anchor != null) Screen.AppearanceSettingsAnchored(anchor) else Screen.AppearanceSettings
    KiyoriSettingsDetail.GLOBAL_DISPLAY_SETTINGS -> Screen.AgentInteractionSettings
    KiyoriSettingsDetail.LAYOUT_ADJUSTMENT_SETTINGS -> Screen.LayoutAdjustmentSettings
    KiyoriSettingsDetail.CHAT_BACKUP_SETTINGS -> Screen.ChatBackupSettings
    KiyoriSettingsDetail.CHAT_HISTORY_SETTINGS -> Screen.ChatHistorySettings
    KiyoriSettingsDetail.AGENT_PERSONALIZATION -> Screen.AgentPersonalization(anchor)
    KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS ->
        if (anchor != null) Screen.ScreenControlSettingsAnchored(anchor) else Screen.ScreenControlSettings
    KiyoriSettingsDetail.SUBAGENT_SETTINGS ->
        if (anchor != null) Screen.SubagentSettingsAnchored(anchor) else Screen.SubagentSettings
    KiyoriSettingsDetail.MEMORY_SETTINGS -> Screen.MemorySettings(anchor)
    KiyoriSettingsDetail.MEMORY_LIBRARY -> Screen.MemoryBase
    KiyoriSettingsDetail.EXTENSIONS_PACKAGES ->
        Screen.ExtensionsSettings(openRunParams = anchor == KiyoriSettingsAnchor.EXTENSION_RUN_PARAMS)
    KiyoriSettingsDetail.WORKFLOWS -> Screen.Workflow
    KiyoriSettingsDetail.TERMINAL_SETTINGS -> Screen.TerminalSettings
    KiyoriSettingsDetail.TERMINAL_SETUP -> Screen.TerminalSettingsSetup
    KiyoriSettingsDetail.ENV_VARIABLES_SETTINGS -> Screen.EnvironmentVariablesSettings(anchor)
    KiyoriSettingsDetail.CHAT_STYLE_SETTINGS -> Screen.ChatStyleSettings(anchor)
    KiyoriSettingsDetail.CHAT_BACKGROUND_SETTINGS -> Screen.ChatBackgroundSettings
    KiyoriSettingsDetail.CHAT_CHROME_SETTINGS -> Screen.ChatChromeSettings(anchor)
    KiyoriSettingsDetail.AGENT_INTERACTION_SETTINGS -> Screen.AgentInteractionSettings
    KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS -> Screen.AgentNotificationSettings(anchor)
    KiyoriSettingsDetail.GLOBAL_FONT_SETTINGS -> Screen.GlobalFontSettings
}
