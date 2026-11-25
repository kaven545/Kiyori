package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import java.io.File
import java.util.UUID

/**
 * 统一图片编辑器独立入口 Activity：
 * - 承接系统相册图片类型 ACTION_EDIT；
 * - 承接显式标签“在图片编辑器中打开”的图片类型 ACTION_SEND / ACTION_SEND_MULTIPLE（不抢占 MainActivity 的 AI 附件分享）；
 * - 承接内置文件管理/图库的“编辑”入口，结束后自然返回图库并保留队列与浏览位置；
 * - 与工具箱页面挂载完全相同的 ImageEditorScreen 与 ImageEditorViewModel 状态 owner。
 */
class ImageEditorActivity : ComponentActivity() {
    private var incomingRequest by mutableStateOf<ExternalEditorRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            incomingRequest = decodeImageEditorIntent(intent) { uri -> isUriWritable(uri) }
        }
        setContent {
            val scheme = resolveKiyoriColorScheme(isSystemInDarkTheme())
            KiyoriTheme(colorScheme = scheme) {
                ImageEditorScreen(
                    externalRequest = incomingRequest,
                    onBack = { finish() },
                    onDeliverExternalResult = { resultIntent ->
                        setResult(Activity.RESULT_OK, resultIntent)
                        finish()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        decodeImageEditorIntent(intent) { uri -> isUriWritable(uri) }?.let { req ->
            incomingRequest = req
        }
    }

    private fun isUriWritable(uri: Uri): Boolean {
        if (uri.scheme != "content") return false
        return try {
            contentResolver.openFileDescriptor(uri, "w")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        internal const val ACTION_GALLERY_EDIT = "com.kiyori.action.EDIT_GALLERY_IMAGE"
        internal const val EXTRA_INTERNAL_FILE_PATH = "com.kiyori.extra.INTERNAL_IMAGE_PATH"
        internal const val EXTRA_DISPLAY_NAME = "com.kiyori.extra.IMAGE_DISPLAY_NAME"
        internal const val EXTRA_REQUEST_ID = "com.kiyori.extra.EDITOR_REQUEST_ID"

        fun createGalleryEditIntent(
            context: Context,
            uri: Uri,
            internalFilePath: String?,
            displayName: String?,
        ): Intent = Intent(context, ImageEditorActivity::class.java).apply {
            action = ACTION_GALLERY_EDIT
            data = uri
            if (uri.scheme == "content") addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!internalFilePath.isNullOrBlank()) putExtra(EXTRA_INTERNAL_FILE_PATH, internalFilePath)
            if (!displayName.isNullOrBlank()) putExtra(EXTRA_DISPLAY_NAME, displayName)
            putExtra(EXTRA_REQUEST_ID, UUID.randomUUID().toString())
        }

        /**
         * 纯 Intent 解码函数：
         * - 仅消费图片 MIME 或受信任内部图库请求；
         * - 谨慎识别 MediaStore.EXTRA_OUTPUT：仅在为 content://、与源 URI 不同且具备写授权时开放调用方目标写入选项；
         * - 不允许任意外部 file:// 路径进入。
         */
        internal fun decodeImageEditorIntent(
            intent: Intent?,
            isWritable: (Uri) -> Boolean,
        ): ExternalEditorRequest? {
            if (intent == null) return null
            val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            return when (intent.action) {
                ACTION_GALLERY_EDIT -> {
                    val internalPath = intent.getStringExtra(EXTRA_INTERNAL_FILE_PATH)?.takeIf { it.isNotBlank() && File(it).isFile }
                    val uri = intent.data
                    val contentUris = if (uri?.scheme == "content") listOf(uri) else emptyList()
                    val fallbackFilePath = internalPath ?: uri?.takeIf { it.scheme == "file" }?.path?.takeIf { File(it).isFile }
                    if (fallbackFilePath == null && contentUris.isEmpty()) return null
                    ExternalEditorRequest(
                        requestId = requestId,
                        mode = ExternalEntryMode.GALLERY_EDIT,
                        uris = contentUris,
                        internalFilePath = fallbackFilePath,
                        displayName = intent.getStringExtra(EXTRA_DISPLAY_NAME),
                    )
                }
                Intent.ACTION_EDIT -> {
                    val dataUri = intent.data?.takeIf { it.scheme == "content" } ?: return null
                    @Suppress("DEPRECATION")
                    val extraOutput = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)
                    } else {
                        intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT)
                    }
                    val safeOutput = extraOutput?.takeIf { it.scheme == "content" && it != dataUri }
                    val writable = safeOutput != null && isWritable(safeOutput)
                    ExternalEditorRequest(
                        requestId = requestId,
                        mode = ExternalEntryMode.ACTION_EDIT,
                        uris = listOf(dataUri),
                        callerOutputUri = safeOutput,
                        callerOutputWritable = writable,
                    )
                }
                Intent.ACTION_SEND -> {
                    @Suppress("DEPRECATION")
                    val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }?.takeIf { it.scheme == "content" } ?: return null
                    ExternalEditorRequest(
                        requestId = requestId,
                        mode = ExternalEntryMode.SHARE_SINGLE,
                        uris = listOf(streamUri),
                    )
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    @Suppress("DEPRECATION")
                    val streams = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                    } else {
                        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                    }.filter { it.scheme == "content" }
                    if (streams.isEmpty()) return null
                    ExternalEditorRequest(
                        requestId = requestId,
                        mode = ExternalEntryMode.SHARE_MULTIPLE,
                        uris = streams.take(24),
                    )
                }
                else -> null
            }
        }
    }
}
