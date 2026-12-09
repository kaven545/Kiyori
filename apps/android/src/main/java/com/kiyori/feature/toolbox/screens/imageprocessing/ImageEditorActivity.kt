package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import com.kiyori.app.startup.KiyoriExternalIntentActivity
import com.kiyori.app.theme.KiyoriTheme
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * 统一图片编辑器独立入口 Activity（导出组件，仅承接系统 ACTION_EDIT 与显式图片分享）：
 * - 严格拒绝外部伪造内部图库 action 或任意 file:// 原始路径（F02）；
 * - 绝不在进入时用 "w" 模式打开 EXTRA_OUTPUT 探针（F01），写操作延迟到用户明确确认导出；
 * - 完整沿用宿主 `com.kiyori.app.theme.KiyoriTheme`（手动明暗、自定义字体/字号与系统栏 owner，F41）；
 * - 通过 SavedStateHandle 与 onSaveInstanceState 保留轻量恢复身份与外部请求元信息（F19）。
 */
open class ImageEditorActivity : KiyoriExternalIntentActivity() {
    protected open val allowTrustedInternalSource: Boolean = false
    private var incomingRequest by mutableStateOf<ExternalEditorRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incomingRequest = if (savedInstanceState != null) {
            restoreRequestFromBundle(savedInstanceState)
        } else {
            decodeImageEditorIntent(
                intent = intent,
                allowInternalSource = allowTrustedInternalSource,
                isWritable = { uri -> checkUriWritableWithoutOpening(intent, uri) },
            )
        }
        val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                val handle: SavedStateHandle = extras.createSavedStateHandle()
                return ImageEditorViewModel(application, initialTool = null, savedStateHandle = handle) as T
            }
        }
        val editorVm = ViewModelProvider(this, vmFactory)[ImageEditorViewModel::class.java]
        setContent {
            KiyoriTheme {
                ImageEditorScreen(
                    externalRequest = incomingRequest,
                    onBack = { finish() },
                    onDeliverExternalResult = { resultIntent ->
                        setResult(Activity.RESULT_OK, resultIntent)
                        finish()
                    },
                    vmOverride = editorVm,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        incomingRequest?.let { req ->
            outState.putString(STATE_REQ_ID, req.requestId)
            outState.putString(STATE_REQ_MODE, req.mode.name)
            outState.putStringArrayList(STATE_REQ_URIS, ArrayList(req.uris.map { it.toString() }))
            outState.putString(STATE_REQ_INTERNAL_PATH, req.internalFilePath)
            outState.putString(STATE_REQ_DISPLAY_NAME, req.displayName)
            outState.putString(STATE_REQ_CALLER_OUTPUT, req.callerOutputUri?.toString())
            outState.putBoolean(STATE_REQ_CALLER_WRITABLE, req.callerOutputWritable)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        decodeImageEditorIntent(
            intent = intent,
            allowInternalSource = allowTrustedInternalSource,
            isWritable = { uri -> checkUriWritableWithoutOpening(intent, uri) },
        )?.let { req ->
            incomingRequest = req
        }
    }

    /**
     * 无副作用检查调用方 EXTRA_OUTPUT 是否具备写授权与可写能力（F01）：
     * 绝不调用 openFileDescriptor(uri, "w") 或 openOutputStream，防止 provider 截断原文件。
     */
    private fun checkUriWritableWithoutOpening(sourceIntent: Intent?, uri: Uri): Boolean {
        if (uri.scheme != "content") return false
        val hasIntentGrant = sourceIntent != null && (sourceIntent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0
        val hasSelfPermission = runCatching {
            checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!hasIntentGrant && !hasSelfPermission) return false
        // 若为 DocumentsProvider，再做只读元信息检查确认未显式声明不可写
        if (DocumentsContract.isDocumentUri(this, uri)) {
            val flags = runCatching {
                contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) else null
                }
            }.getOrNull()
            if (flags != null) {
                return (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
            }
        }
        return true
    }

    private fun restoreRequestFromBundle(bundle: Bundle): ExternalEditorRequest? {
        val modeName = bundle.getString(STATE_REQ_MODE) ?: return null
        val mode = runCatching { ExternalEntryMode.valueOf(modeName) }.getOrNull() ?: return null
        val reqId = bundle.getString(STATE_REQ_ID) ?: return null
        val uris = bundle.getStringArrayList(STATE_REQ_URIS).orEmpty().mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
        val callerOut = bundle.getString(STATE_REQ_CALLER_OUTPUT)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        return ExternalEditorRequest(
            requestId = reqId,
            mode = mode,
            uris = uris,
            internalFilePath = bundle.getString(STATE_REQ_INTERNAL_PATH),
            displayName = bundle.getString(STATE_REQ_DISPLAY_NAME),
            callerOutputUri = callerOut,
            callerOutputWritable = bundle.getBoolean(STATE_REQ_CALLER_WRITABLE, false),
        )
    }

    companion object {
        internal const val ACTION_GALLERY_EDIT = "com.kiyori.action.EDIT_GALLERY_IMAGE"
        internal const val EXTRA_INTERNAL_FILE_PATH = "com.kiyori.extra.INTERNAL_IMAGE_PATH"
        internal const val EXTRA_DISPLAY_NAME = "com.kiyori.extra.IMAGE_DISPLAY_NAME"
        internal const val EXTRA_REQUEST_ID = "com.kiyori.extra.EDITOR_REQUEST_ID"

        private const val STATE_REQ_ID = "image_editor.req.id"
        private const val STATE_REQ_MODE = "image_editor.req.mode"
        private const val STATE_REQ_URIS = "image_editor.req.uris"
        private const val STATE_REQ_INTERNAL_PATH = "image_editor.req.internal_path"
        private const val STATE_REQ_DISPLAY_NAME = "image_editor.req.display_name"
        private const val STATE_REQ_CALLER_OUTPUT = "image_editor.req.caller_output"
        private const val STATE_REQ_CALLER_WRITABLE = "image_editor.req.caller_writable"

        /**
         * 仅指向不可导出的 InternalGalleryImageEditorActivity（F02），由系统强制保证外部应用无法唤起。
         */
        fun createGalleryEditIntent(
            context: Context,
            uri: Uri,
            internalFilePath: String?,
            displayName: String?,
        ): Intent = Intent(context, InternalGalleryImageEditorActivity::class.java).apply {
            action = ACTION_GALLERY_EDIT
            data = uri
            if (uri.scheme == "content") addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!internalFilePath.isNullOrBlank()) putExtra(EXTRA_INTERNAL_FILE_PATH, internalFilePath)
            if (!displayName.isNullOrBlank()) putExtra(EXTRA_DISPLAY_NAME, displayName)
            putExtra(EXTRA_REQUEST_ID, UUID.randomUUID().toString())
        }

        /**
         * 纯 Intent 解码函数：
         * - 导出入口（allowInternalSource=false）严格拒绝 ACTION_GALLERY_EDIT 及任意内部原始路径/file://（F02）；
         * - 不可导出内部入口（allowInternalSource=true）才允许受信任图库路径（并拒绝符号链接）；
         * - 谨慎识别 MediaStore.EXTRA_OUTPUT：仅在为 content://、与源 URI 不同且无副作用权限检查通过时开放调用方目标写入选项（F01）。
         */
        internal fun decodeImageEditorIntent(
            intent: Intent?,
            allowInternalSource: Boolean = false,
            isWritable: (Uri) -> Boolean,
        ): ExternalEditorRequest? {
            if (intent == null) return null
            val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            return when (intent.action) {
                ACTION_GALLERY_EDIT -> {
                    if (!allowInternalSource) return null
                    val rawInternal = intent.getStringExtra(EXTRA_INTERNAL_FILE_PATH)
                    val safeInternalPath = rawInternal?.takeIf { path ->
                        val f = File(path)
                        f.isFile && f.canRead() && !runCatching { Files.isSymbolicLink(f.toPath()) }.getOrDefault(true)
                    }
                    val uri = intent.data
                    val contentUris = if (uri?.scheme == "content") listOf(uri) else emptyList()
                    val fallbackFilePath = safeInternalPath ?: uri?.takeIf { it.scheme == "file" }?.path?.takeIf { path ->
                        val f = File(path)
                        f.isFile && f.canRead() && !runCatching { Files.isSymbolicLink(f.toPath()) }.getOrDefault(true)
                    }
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

/**
 * 不可导出的内部图库编辑入口（android:exported="false"）：
 * 仅允许本应用内部文件管理器/图库启动并传递受信任文件路径，彻底隔离外部伪造 Intent（F02）。
 */
class InternalGalleryImageEditorActivity : ImageEditorActivity() {
    override val allowTrustedInternalSource: Boolean = true
}
