package com.ai.assistance.operit.integrations.intent

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ai.assistance.operit.integrations.externalchat.ExternalChatRequest
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.data.preferences.ExternalHttpApiPreferences
import com.kiyori.integration.externalchat.ExternalChatRequestExecutor
import com.kiyori.integration.http.ExternalIntegrationSecurity
import com.kiyori.platform.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ExternalChatReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ExternalChatReceiver"

        const val ACTION_EXTERNAL_CHAT = "com.kiyori.EXTERNAL_CHAT"
        const val ACTION_EXTERNAL_CHAT_RESULT = "com.kiyori.EXTERNAL_CHAT_RESULT"

        const val EXTRA_AUTH_TOKEN = ExternalIntegrationSecurity.EXTRA_AUTH_TOKEN
        const val EXTRA_BEARER_TOKEN = ExternalIntegrationSecurity.EXTRA_BEARER_TOKEN
        const val EXTRA_REQUEST_ID = "request_id"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_GROUP = "group"
        const val EXTRA_CREATE_NEW_CHAT = "create_new_chat"
        const val EXTRA_CHAT_ID = "chat_id"
        const val EXTRA_CREATE_IF_NONE = "create_if_none"

        const val EXTRA_SHOW_FLOATING = "show_floating"
        const val EXTRA_RETURN_TOOL_STATUS = "return_tool_status"
        const val EXTRA_INITIAL_MODE = "initial_mode"
        const val EXTRA_AUTO_EXIT_AFTER_MS = "auto_exit_after_ms"
        const val EXTRA_TIMEOUT_MS = "timeout_ms"
        const val EXTRA_STOP_AFTER = "stop_after"

        const val EXTRA_REPLY_ACTION = "reply_action"
        const val EXTRA_REPLY_PACKAGE = "reply_package"
        const val EXTRA_REPLY_PENDING_INTENT = "reply_pending_intent"

        const val EXTRA_RESULT_SUCCESS = "success"
        const val EXTRA_RESULT_CHAT_ID = "chat_id"
        const val EXTRA_RESULT_AI_RESPONSE = "ai_response"
        const val EXTRA_RESULT_ERROR = "error"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_EXTERNAL_CHAT) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
                val isInternal = ExternalIntegrationSecurity.isInternalProcessIntent(
                    intent.getStringExtra(ExternalIntegrationSecurity.EXTRA_INTERNAL_NONCE)
                )
                if (!isInternal) {
                    val config = ExternalHttpApiPreferences.getInstance(appContext).getConfig()
                    if (!config.intentIntegrationEnabled) {
                        AppLogger.w(
                            TAG,
                            "Rejected external chat broadcast: Intent integration is disabled (requestId=$requestId)"
                        )
                        return@launch
                    }
                    val providedToken = intent.getStringExtra(EXTRA_AUTH_TOKEN)
                        ?.takeIf { it.isNotBlank() }
                        ?: intent.getStringExtra(EXTRA_BEARER_TOKEN)?.takeIf { it.isNotBlank() }
                    if (config.bearerToken.isBlank() ||
                        !ExternalIntegrationSecurity.constantTimeEquals(config.bearerToken, providedToken)
                    ) {
                        AppLogger.w(
                            TAG,
                            "Rejected external chat broadcast: missing or invalid auth_token (requestId=$requestId)"
                        )
                        return@launch
                    }
                    if (!ExternalIntegrationSecurity.externalChatRateLimiter.tryAcquire()) {
                        AppLogger.w(
                            TAG,
                            "Rejected external chat broadcast: rate limit exceeded (requestId=$requestId)"
                        )
                        return@launch
                    }
                }

                val replyAction = intent.getStringExtra(EXTRA_REPLY_ACTION)?.takeIf { it.isNotBlank() }
                    ?: ACTION_EXTERNAL_CHAT_RESULT
                val replyPackage = intent.getStringExtra(EXTRA_REPLY_PACKAGE)?.takeIf { it.isNotBlank() }
                val replyPendingIntent = extractReplyPendingIntent(intent)
                val result = ExternalChatRequestExecutor(appContext).execute(
                    ExternalChatRequest(
                        requestId = requestId,
                        message = intent.getStringExtra(EXTRA_MESSAGE),
                        group = intent.getStringExtra(EXTRA_GROUP),
                        createNewChat = intent.getBooleanExtra(EXTRA_CREATE_NEW_CHAT, false),
                        chatId = intent.getStringExtra(EXTRA_CHAT_ID),
                        createIfNone = intent.getBooleanExtra(EXTRA_CREATE_IF_NONE, true),
                        showFloating = intent.getBooleanExtra(EXTRA_SHOW_FLOATING, false),
                        returnToolStatus = intent.getBooleanExtra(EXTRA_RETURN_TOOL_STATUS, true),
                        initialMode = intent.getStringExtra(EXTRA_INITIAL_MODE),
                        autoExitAfterMs = intent.getLongExtra(EXTRA_AUTO_EXIT_AFTER_MS, -1L),
                        timeoutMs = intent.getLongExtra(EXTRA_TIMEOUT_MS, -1L),
                        stopAfter = intent.getBooleanExtra(EXTRA_STOP_AFTER, false)
                    )
                )

                sendResultBroadcast(
                    context = appContext,
                    action = replyAction,
                    packageName = replyPackage,
                    replyPendingIntent = replyPendingIntent,
                    result = result
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to handle external chat", e)
                val replyAction = intent.getStringExtra(EXTRA_REPLY_ACTION)?.takeIf { it.isNotBlank() }
                    ?: ACTION_EXTERNAL_CHAT_RESULT
                val replyPackage = intent.getStringExtra(EXTRA_REPLY_PACKAGE)?.takeIf { it.isNotBlank() }
                val replyPendingIntent = extractReplyPendingIntent(intent)
                sendResultBroadcast(
                    context = context.applicationContext,
                    action = replyAction,
                    packageName = replyPackage,
                    replyPendingIntent = replyPendingIntent,
                    result = ExternalChatResult(
                        requestId = intent.getStringExtra(EXTRA_REQUEST_ID),
                        success = false,
                        error = e.message ?: "Unknown error"
                    )
                )
            } finally {
                pending.finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractReplyPendingIntent(intent: Intent): PendingIntent? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(EXTRA_REPLY_PENDING_INTENT, PendingIntent::class.java)
            } else {
                intent.getParcelableExtra(EXTRA_REPLY_PENDING_INTENT)
            }
        }.getOrNull()
    }

    private fun sendResultBroadcast(
        context: Context,
        action: String,
        packageName: String?,
        replyPendingIntent: PendingIntent?,
        result: ExternalChatResult
    ) {
        val out = Intent(action)
        if (!result.requestId.isNullOrBlank()) {
            out.putExtra(EXTRA_REQUEST_ID, result.requestId)
        }
        out.putExtra(EXTRA_RESULT_SUCCESS, result.success)
        if (!result.chatId.isNullOrBlank()) {
            out.putExtra(EXTRA_RESULT_CHAT_ID, result.chatId)
        }
        if (!result.aiResponse.isNullOrBlank()) {
            out.putExtra(EXTRA_RESULT_AI_RESPONSE, result.aiResponse)
        }
        if (!result.error.isNullOrBlank()) {
            out.putExtra(EXTRA_RESULT_ERROR, result.error)
        }

        // 优先使用与原请求调用方绑定的 PendingIntent 投递结果；其次仅允许显式指定目标包名的定向广播，
        // 严禁在未指定目标接收者时发出包含 AI 正文的无权限隐式全局广播。
        if (replyPendingIntent != null) {
            try {
                replyPendingIntent.send(context, 0, out)
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to deliver external chat result via PendingIntent: ${e.message}")
            }
            return
        }

        if (packageName.isNullOrBlank()) {
            AppLogger.w(
                TAG,
                "Suppressed implicit external chat result broadcast (requestId=${result.requestId}): reply_package or reply_pending_intent is required"
            )
            return
        }

        out.`package` = packageName
        context.sendBroadcast(out)
    }
}
