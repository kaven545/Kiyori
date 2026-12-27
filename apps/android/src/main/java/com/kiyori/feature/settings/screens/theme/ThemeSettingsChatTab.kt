package com.kiyori.feature.settings.screens.theme

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.canhub.cropper.CropImageContract
import com.canhub.cropper.CropImageContractOptions
import com.canhub.cropper.CropImageOptions
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.getTextColorForBackground
import com.kiyori.design.theme.resolveConfiguredFontFamily
import com.kiyori.feature.chat.components.ChatStyle
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.feature.settings.components.ColorPickerDialog
import com.kiyori.feature.settings.sections.BubbleSurfaceMaterial
import com.kiyori.feature.settings.sections.CursorUserSurfaceMaterial
import com.kiyori.feature.settings.sections.ThemeSettingsAiMessageCard
import com.kiyori.feature.settings.sections.ThemeSettingsAvatarSection
import com.kiyori.feature.settings.sections.ThemeSettingsCharacterBindingInfoCard
import com.kiyori.feature.settings.sections.ThemeSettingsChatLayoutCard
import com.kiyori.feature.settings.sections.ThemeSettingsDisplayOptionsSection
import com.kiyori.feature.settings.sections.ThemeSettingsUserMessageCard
import com.kiyori.platform.util.FileUtils
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class NinePatchBubbleAutoParams(
    val cropLeftRatio: Float,
    val cropTopRatio: Float,
    val cropRightRatio: Float,
    val cropBottomRatio: Float,
    val repeatXStartRatio: Float,
    val repeatXEndRatio: Float,
    val repeatYStartRatio: Float,
    val repeatYEndRatio: Float,
)

internal enum class ThemePickSource { BUBBLE, AVATAR, FONT }
internal enum class ThemePickPhase { PICK, CROP }

internal enum class ThemePickTarget(val source: ThemePickSource, val filePrefix: String) {
    USER_BUBBLE(ThemePickSource.BUBBLE, "bubble_user"),
    AI_BUBBLE(ThemePickSource.BUBBLE, "bubble_ai"),
    USER_AVATAR(ThemePickSource.AVATAR, "user_avatar"),
    AI_AVATAR(ThemePickSource.AVATAR, "ai_avatar"),
    GLOBAL_AVATAR(ThemePickSource.AVATAR, "global_user_avatar"),
    USER_FONT(ThemePickSource.FONT, "bubble_user_font"),
    AI_FONT(ThemePickSource.FONT, "bubble_ai_font"),
}

internal data class PendingThemePick(
    val requestId: String,
    val owner: ActivePrompt,
    val target: ThemePickTarget,
    val phase: ThemePickPhase,
)

private val ActivePrompt.pickerId: String
    get() = when (this) {
        is ActivePrompt.CharacterCard -> id
        is ActivePrompt.CharacterGroup -> id
    }

// The Activity result contains no request id. Rotate all registrations together on
// completion so a late result cannot be attributed to a newer pick of the same kind.
internal class ThemePickerRequests private constructor(
    private var pending: PendingThemePick?,
    val interrupted: Boolean,
) {
    constructor() : this(null, false)

    var registrationId by mutableStateOf(pending?.requestId ?: UUID.randomUUID().toString())
        private set
    private var handling = false

    fun begin(key: String, owner: ActivePrompt, target: ThemePickTarget): Boolean {
        if (pending != null || registrationId != key || !validOwner(owner)) return false
        pending = PendingThemePick(key, owner, target, ThemePickPhase.PICK)
        return true
    }

    fun claim(
        key: String,
        owner: ActivePrompt,
        source: ThemePickSource,
        phase: ThemePickPhase,
    ): PendingThemePick? {
        val pick = pending ?: return null
        if (handling || pick.requestId != key || pick.target.source != source || pick.phase != phase) return null
        if (pick.owner != owner) {
            cancel(key)
            return null
        }
        handling = true
        return pick
    }

    fun crop(pick: PendingThemePick): Boolean {
        if (!handling || pick !== pending || pick.phase != ThemePickPhase.PICK ||
            pick.target.source == ThemePickSource.FONT) return false
        pending = pick.copy(phase = ThemePickPhase.CROP)
        handling = false
        return true
    }

    fun finish(pick: PendingThemePick, current: ActivePrompt): Boolean {
        if (!handling || pick !== pending) return false
        cancel(pick.requestId)
        return pick.owner == current
    }

    fun cancel(key: String) {
        if (key != registrationId) return
        pending = null
        handling = false
        registrationId = UUID.randomUUID().toString()
    }

    fun save(): List<String> {
        val pick = pending ?: return emptyList()
        // Copying cannot resume without the original URI grant. Never replay a write.
        if (handling) return listOf("interrupted")
        val kind = if (pick.owner is ActivePrompt.CharacterCard) "card" else "group"
        return listOf("1", pick.requestId, kind, pick.owner.pickerId, pick.target.name, pick.phase.name)
    }

    companion object {
        private fun validOwner(owner: ActivePrompt) = owner.pickerId.run { isNotBlank() && length <= 256 }

        fun restore(values: List<*>): ThemePickerRequests {
            fun invalid() = ThemePickerRequests(null, true)
            if (values.size != 6) return invalid()
            val saved = values.map { it as? String ?: return invalid() }
            if (saved[0] != "1" || saved[1].length != 36 ||
                runCatching { UUID.fromString(saved[1]).toString() }.getOrNull() != saved[1]) return invalid()
            val owner = when (saved[2]) {
                "card" -> ActivePrompt.CharacterCard(saved[3])
                "group" -> ActivePrompt.CharacterGroup(saved[3])
                else -> return invalid()
            }
            val target = ThemePickTarget.entries.find { it.name == saved[4] } ?: return invalid()
            val phase = ThemePickPhase.entries.find { it.name == saved[5] } ?: return invalid()
            if (!validOwner(owner) || (target.source == ThemePickSource.FONT && phase == ThemePickPhase.CROP)) {
                return invalid()
            }
            return ThemePickerRequests(PendingThemePick(saved[1], owner, target, phase), false)
        }
    }
}

private class ThemePicker(
    private val requests: ThemePickerRequests,
    private val scope: CoroutineScope,
    private val shared: ThemeSettingsShared,
) {
    val key = requests.registrationId
    private val context = shared.context
    private val manager = ActivePromptManager.getInstance(context)

    fun failed() = shared.onFeedback(context.getString(R.string.kiyori_settings_operation_failed))

    fun begin(target: ThemePickTarget?): Boolean {
        if (target != null && requests.begin(key, shared.activePrompt, target)) return true
        failed()
        return false
    }

    fun launch(target: ThemePickTarget, start: () -> Unit) {
        if (!begin(target)) return
        try {
            start()
        } catch (_: Exception) {
            requests.cancel(key)
            failed()
        }
    }

    fun crop(pick: PendingThemePick, start: () -> Unit) {
        check(requests.crop(pick))
        try {
            start()
        } catch (error: Exception) {
            requests.cancel(key)
            throw error
        }
    }

    fun result(
        source: ThemePickSource,
        phase: ThemePickPhase,
        uri: Uri?,
        error: Throwable? = null,
        action: suspend (PendingThemePick, Uri) -> Unit,
    ) {
        val pick = requests.claim(key, shared.activePrompt, source, phase) ?: return failed()
        if (uri == null || error != null) {
            requests.cancel(key)
            if (error != null) failed()
            return
        }
        scope.launch {
            try {
                check(manager.getActivePrompt() == pick.owner)
                action(pick, uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed()
            } finally {
                // A successful PICK -> CROP already replaced this exact claim.
                requests.finish(pick, pick.owner)
            }
        }
    }

    suspend fun beforeWrite(pick: PendingThemePick) {
        val exists = when (val owner = pick.owner) {
            is ActivePrompt.CharacterCard -> owner.id == CharacterCardManager.DEFAULT_CHARACTER_CARD_ID ||
                owner.id in CharacterCardManager.getInstance(context).characterCardListFlow.first()
            is ActivePrompt.CharacterGroup ->
                CharacterGroupCardManager.getInstance(context).getCharacterGroupCard(owner.id) != null
        }
        check(exists)
        check(requests.finish(pick, manager.getActivePrompt()))
    }
}

// The avatar section calls onAvatarPickerModeChange and then launches unconditionally.
// Block a second launch synchronously, without cancelling the first request.
private class AvatarContentContract : ActivityResultContract<String, Uri?>() {
    private val content = ActivityResultContracts.GetContent()
    var allowed = false

    override fun getSynchronousResult(context: Context, input: String): SynchronousResult<Uri?>? {
        val launch = allowed
        allowed = false
        return if (launch) null else SynchronousResult<Uri?>(Uri.EMPTY)
    }

    override fun createIntent(context: Context, input: String): Intent = content.createIntent(context, input)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        content.parseResult(resultCode, intent)?.takeUnless { it == Uri.EMPTY }
}

private data class ThemeSettingsChatRuntime(
    val onPickBubbleUserFont: () -> Unit,
    val onPickBubbleAiFont: () -> Unit,
    val onPickBubbleUserImage: () -> Unit,
    val onPickBubbleAiImage: () -> Unit,
    val onClearBubbleUserImage: () -> Unit,
    val onClearBubbleAiImage: () -> Unit,
    val avatarImagePicker: ManagedActivityResultLauncher<String, Uri?>,
    val onAvatarPickerModeChange: (String) -> Unit,
)

private fun isNinePatchMarker(colorInt: Int): Boolean {
    val alpha = (colorInt ushr 24) and 0xFF
    if (alpha < 0x80) return false
    val red = (colorInt ushr 16) and 0xFF
    val green = (colorInt ushr 8) and 0xFF
    val blue = colorInt and 0xFF
    return red < 32 && green < 32 && blue < 32
}

private fun buildStretchRange(marked: List<Int>, innerSize: Int): Pair<Float, Float>? {
    if (marked.isEmpty() || innerSize <= 0) return null
    val start = marked.first().toFloat() / innerSize.toFloat()
    val endExclusive = (marked.last() + 1).toFloat() / innerSize.toFloat()
    return start.coerceIn(0f, 1f) to endExclusive.coerceIn(0f, 1f)
}

private suspend fun parseNinePatchBubbleParams(
    context: android.content.Context,
    uri: Uri,
): NinePatchBubbleAutoParams? =
    withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()?.let { bitmap ->
            val width = bitmap.width
            val height = bitmap.height
            if (width < 3 || height < 3) return@let null

            val innerWidth = width - 2
            val innerHeight = height - 2
            if (innerWidth <= 0 || innerHeight <= 0) return@let null

            val topMarkers = mutableListOf<Int>()
            val leftMarkers = mutableListOf<Int>()
            for (x in 0 until innerWidth) {
                if (isNinePatchMarker(bitmap.getPixel(x + 1, 0))) {
                    topMarkers.add(x)
                }
            }
            for (y in 0 until innerHeight) {
                if (isNinePatchMarker(bitmap.getPixel(0, y + 1))) {
                    leftMarkers.add(y)
                }
            }

            val xRange = buildStretchRange(topMarkers, innerWidth) ?: (0.35f to 0.65f)
            val yRange = buildStretchRange(leftMarkers, innerHeight) ?: (0.35f to 0.65f)

            NinePatchBubbleAutoParams(
                cropLeftRatio = (1f / width.toFloat()).coerceIn(0f, 0.45f),
                cropTopRatio = (1f / height.toFloat()).coerceIn(0f, 0.45f),
                cropRightRatio = (1f / width.toFloat()).coerceIn(0f, 0.45f),
                cropBottomRatio = (1f / height.toFloat()).coerceIn(0f, 0.45f),
                repeatXStartRatio = xRange.first,
                repeatXEndRatio = xRange.second,
                repeatYStartRatio = yRange.first,
                repeatYEndRatio = yRange.second,
            )
        }
    }

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            }
    }.getOrNull()
}

private fun isNinePatchPngUri(context: android.content.Context, uri: Uri): Boolean {
    val displayName = resolveDisplayName(context, uri)?.lowercase()
    if (displayName != null && displayName.endsWith(".9.png")) {
        return true
    }
    val pathName = uri.lastPathSegment?.lowercase()
    return pathName?.endsWith(".9.png") == true
}

@Composable
private fun rememberThemeSettingsChatRuntime(
    shared: ThemeSettingsShared,
    picker: ThemePicker,
    clearUserPreview: () -> Unit,
    clearAiPreview: () -> Unit,
): ThemeSettingsChatRuntime {
    val context = shared.context
    val cropContract = remember { CropImageContract() }
    val contentContract = remember { ActivityResultContracts.GetContent() }

    suspend fun saveBubble(pick: PendingThemePick, uri: Uri, ninePatch: Boolean) {
        val internalUri = checkNotNull(FileUtils.copyFileToInternalStorage(context, uri, pick.target.filePrefix))
        val params = if (ninePatch) {
            checkNotNull(parseNinePatchBubbleParams(context, uri) ?: parseNinePatchBubbleParams(context, internalUri))
        } else null
        val renderMode = params?.let { UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_NINE_PATCH }
        picker.beforeWrite(pick)
        // The existing preference collectors update the preview only after the owner writes.
        shared.saveThemeSettingsWithCharacterCard {
            when (pick.target) {
                ThemePickTarget.AI_BUBBLE -> shared.preferencesManager.saveThemeSettings(
                    bubbleAiImageUri = internalUri.toString(),
                    bubbleAiUseImage = true,
                    bubbleAiBubbleLiquidGlass = false,
                    bubbleAiBubbleWaterGlass = false,
                    bubbleAiImageCropLeft = params?.cropLeftRatio,
                    bubbleAiImageCropTop = params?.cropTopRatio,
                    bubbleAiImageCropRight = params?.cropRightRatio,
                    bubbleAiImageCropBottom = params?.cropBottomRatio,
                    bubbleAiImageRepeatStart = params?.repeatXStartRatio,
                    bubbleAiImageRepeatEnd = params?.repeatXEndRatio,
                    bubbleAiImageRepeatYStart = params?.repeatYStartRatio,
                    bubbleAiImageRepeatYEnd = params?.repeatYEndRatio,
                    bubbleAiImageScale = params?.let { 1f },
                    bubbleImageRenderMode = renderMode,
                )
                ThemePickTarget.USER_BUBBLE -> shared.preferencesManager.saveThemeSettings(
                    bubbleUserImageUri = internalUri.toString(),
                    bubbleUserUseImage = true,
                    bubbleUserBubbleLiquidGlass = false,
                    bubbleUserBubbleWaterGlass = false,
                    bubbleUserImageCropLeft = params?.cropLeftRatio,
                    bubbleUserImageCropTop = params?.cropTopRatio,
                    bubbleUserImageCropRight = params?.cropRightRatio,
                    bubbleUserImageCropBottom = params?.cropBottomRatio,
                    bubbleUserImageRepeatStart = params?.repeatXStartRatio,
                    bubbleUserImageRepeatEnd = params?.repeatXEndRatio,
                    bubbleUserImageRepeatYStart = params?.repeatYStartRatio,
                    bubbleUserImageRepeatYEnd = params?.repeatYEndRatio,
                    bubbleUserImageScale = params?.let { 1f },
                    bubbleImageRenderMode = renderMode,
                )
                else -> error("Invalid bubble picker target")
            }
            shared.onFeedback(context.getString(R.string.chat_style_bubble_image_saved))
        }
    }

    val bubbleImageCropLauncher =
        rememberLauncherForActivityResult(cropContract) { result ->
            picker.result(
                ThemePickSource.BUBBLE, ThemePickPhase.CROP,
                result.uriContent.takeIf { result.isSuccessful }, result.error,
            ) { pick, uri ->
                saveBubble(pick, uri, ninePatch = false)
            }
        }

    fun launchBubbleImageCrop(uri: Uri) {
        val cropOptions =
            CropImageContractOptions(
                uri,
                CropImageOptions().apply {
                    guidelines = com.canhub.cropper.CropImageView.Guidelines.ON
                    outputCompressFormat = android.graphics.Bitmap.CompressFormat.PNG
                    outputCompressQuality = 90
                    fixAspectRatio = false
                    cropMenuCropButtonTitle = context.getString(R.string.theme_crop_done)
                    activityTitle = context.getString(R.string.theme_crop_image)
                    showCropOverlay = true
                    showProgressBar = true
                    multiTouchEnabled = true
                    autoZoomEnabled = true
                },
            )
        bubbleImageCropLauncher.launch(cropOptions)
    }

    val bubbleImagePickerLauncher =
        rememberLauncherForActivityResult(contentContract) { result ->
            picker.result(ThemePickSource.BUBBLE, ThemePickPhase.PICK, result) { pick, uri ->
                if (withContext(Dispatchers.IO) { isNinePatchPngUri(context, uri) }) {
                    saveBubble(pick, uri, ninePatch = true)
                } else {
                    picker.crop(pick) { launchBubbleImageCrop(uri) }
                }
            }
        }

    val cropAvatarLauncher = rememberLauncherForActivityResult(cropContract) { result ->
        picker.result(
            ThemePickSource.AVATAR, ThemePickPhase.CROP,
            result.uriContent.takeIf { result.isSuccessful }, result.error,
        ) { pick, uri ->
            val path = checkNotNull(FileUtils.copyFileToInternalStorage(context, uri, pick.target.filePrefix)).toString()
            picker.beforeWrite(pick)
            when (pick.target) {
                ThemePickTarget.GLOBAL_AVATAR -> {
                    shared.displayPreferencesManager.saveDisplaySettings(globalUserAvatarUri = path)
                    shared.onFeedback(context.getString(R.string.avatar_updated))
                }
                ThemePickTarget.AI_AVATAR, ThemePickTarget.USER_AVATAR -> shared.saveThemeSettingsWithCharacterCard {
                    if (pick.target == ThemePickTarget.AI_AVATAR) {
                        shared.preferencesManager.saveThemeSettings(customAiAvatarUri = path)
                    } else {
                        shared.preferencesManager.saveThemeSettings(customUserAvatarUri = path)
                    }
                    shared.onFeedback(context.getString(R.string.avatar_updated))
                }
                else -> error("Invalid avatar picker target")
            }
        }
    }

    // 局部函数不是 @Composable，语义色在组合作用域先读取再传入裁剪页参数。
    val cropToolbarColor = MaterialTheme.colorScheme.primary.toArgb()
    val cropToolbarTitleColor = MaterialTheme.colorScheme.onPrimary.toArgb()
    fun launchAvatarCrop(uri: Uri) {
        val cropOptions =
            CropImageContractOptions(
                uri,
                CropImageOptions().apply {
                    guidelines = com.canhub.cropper.CropImageView.Guidelines.ON
                    outputCompressFormat = android.graphics.Bitmap.CompressFormat.PNG
                    outputCompressQuality = 90
                    fixAspectRatio = true
                    aspectRatioX = 1
                    aspectRatioY = 1
                    cropMenuCropButtonTitle = context.getString(R.string.theme_crop_done)
                    activityTitle = context.getString(R.string.crop_avatar)
                    toolbarColor = cropToolbarColor
                    toolbarTitleColor = cropToolbarTitleColor
                },
            )
        cropAvatarLauncher.launch(cropOptions)
    }

    val avatarContract = remember { AvatarContentContract() }
    val avatarImagePicker = rememberLauncherForActivityResult(avatarContract) { result ->
        if (result != Uri.EMPTY) {
            picker.result(ThemePickSource.AVATAR, ThemePickPhase.PICK, result) { pick, uri ->
                picker.crop(pick) { launchAvatarCrop(uri) }
            }
        }
    }
    val fontPicker = rememberLauncherForActivityResult(contentContract) { result ->
        picker.result(ThemePickSource.FONT, ThemePickPhase.PICK, result) { pick, uri ->
            val extension = withContext(Dispatchers.IO) { FileUtils.getFileExtension(context, uri)?.lowercase() }
            if (extension != "ttf" && extension != "otf" && extension != "ttc") {
                shared.onFeedback(context.getString(R.string.unsupported_font_format))
                return@result
            }
            val internalUri = FileUtils.copyFileToInternalStorage(context, uri, pick.target.filePrefix)
            if (internalUri == null) {
                shared.onFeedback(context.getString(R.string.font_file_save_failed))
                return@result
            }
            picker.beforeWrite(pick)
            shared.saveThemeSettingsWithCharacterCard {
                when (pick.target) {
                    ThemePickTarget.USER_FONT -> shared.preferencesManager.saveThemeSettings(
                        bubbleUserCustomFontPath = internalUri.toString(),
                        bubbleUserFontType = UserPreferencesManager.FONT_TYPE_FILE,
                    )
                    ThemePickTarget.AI_FONT -> shared.preferencesManager.saveThemeSettings(
                        bubbleAiCustomFontPath = internalUri.toString(),
                        bubbleAiFontType = UserPreferencesManager.FONT_TYPE_FILE,
                    )
                    else -> error("Invalid font picker target")
                }
                shared.onFeedback(context.getString(R.string.font_file_saved, extension))
            }
        }
    }

    return ThemeSettingsChatRuntime(
        onPickBubbleUserFont = { picker.launch(ThemePickTarget.USER_FONT) { fontPicker.launch("*/*") } },
        onPickBubbleAiFont = { picker.launch(ThemePickTarget.AI_FONT) { fontPicker.launch("*/*") } },
        onPickBubbleUserImage = {
            picker.launch(ThemePickTarget.USER_BUBBLE) { bubbleImagePickerLauncher.launch("image/*") }
        },
        onPickBubbleAiImage = {
            picker.launch(ThemePickTarget.AI_BUBBLE) { bubbleImagePickerLauncher.launch("image/*") }
        },
        onClearBubbleUserImage = {
            clearUserPreview()
            shared.saveThemeSettingsWithCharacterCard {
                shared.preferencesManager.saveThemeSettings(
                    bubbleUserImageUri = "",
                    bubbleUserUseImage = false,
                )
            }
        },
        onClearBubbleAiImage = {
            clearAiPreview()
            shared.saveThemeSettingsWithCharacterCard {
                shared.preferencesManager.saveThemeSettings(
                    bubbleAiImageUri = "",
                    bubbleAiUseImage = false,
                )
            }
        },
        avatarImagePicker = avatarImagePicker,
        onAvatarPickerModeChange = {
            val target = when (it) {
                "user" -> ThemePickTarget.USER_AVATAR
                "ai" -> ThemePickTarget.AI_AVATAR
                "global_user" -> ThemePickTarget.GLOBAL_AVATAR
                else -> null
            }
            avatarContract.allowed = picker.begin(target)
        },
    )
}

@Composable
internal fun ThemeSettingsChatTab(
    shared: ThemeSettingsShared,
    cardColors: CardColors,
    scrollState: ScrollState,
    footerContent: @Composable () -> Unit,
) {
    val preferencesManager = shared.preferencesManager
    val displayPreferencesManager = shared.displayPreferencesManager
    val defaultCursorUserBubbleColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
    val defaultBubbleUserBubbleColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
    val defaultBubbleAiBubbleColor = MaterialTheme.colorScheme.surface.toArgb()
    val defaultOnSurfaceColor = MaterialTheme.colorScheme.onSurface.toArgb()

    val chatStyle by preferencesManager.chatStyle.collectAsState(
        initial = UserPreferencesManager.CHAT_STYLE_CURSOR,
    )
    val bubbleShowAvatar by preferencesManager.bubbleShowAvatar.collectAsState(initial = true)
    val bubbleWideLayoutEnabled by preferencesManager.bubbleWideLayoutEnabled.collectAsState(initial = false)
    val cursorUserBubbleFollowTheme by preferencesManager.cursorUserBubbleFollowTheme.collectAsState(initial = true)
    val cursorUserBubbleLiquidGlassRaw by preferencesManager.cursorUserBubbleLiquidGlass.collectAsState(initial = false)
    val cursorUserBubbleWaterGlass by preferencesManager.cursorUserBubbleWaterGlass.collectAsState(initial = false)
    val cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlassRaw && !cursorUserBubbleWaterGlass
    val bubbleUserBubbleLiquidGlassRaw by preferencesManager.bubbleUserBubbleLiquidGlass.collectAsState(initial = false)
    val bubbleUserBubbleWaterGlass by preferencesManager.bubbleUserBubbleWaterGlass.collectAsState(initial = false)
    val bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlassRaw && !bubbleUserBubbleWaterGlass
    val bubbleAiBubbleLiquidGlassRaw by preferencesManager.bubbleAiBubbleLiquidGlass.collectAsState(initial = false)
    val bubbleAiBubbleWaterGlass by preferencesManager.bubbleAiBubbleWaterGlass.collectAsState(initial = false)
    val bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlassRaw && !bubbleAiBubbleWaterGlass
    val cursorUserBubbleColor by preferencesManager.cursorUserBubbleColor.collectAsState(initial = null)
    val bubbleUserBubbleColor by preferencesManager.bubbleUserBubbleColor.collectAsState(initial = null)
    val bubbleAiBubbleColor by preferencesManager.bubbleAiBubbleColor.collectAsState(initial = null)
    val bubbleUserTextColor by preferencesManager.bubbleUserTextColor.collectAsState(initial = null)
    val bubbleAiTextColor by preferencesManager.bubbleAiTextColor.collectAsState(initial = null)
    val bubbleUserUseCustomFont by preferencesManager.bubbleUserUseCustomFont.collectAsState(initial = false)
    val bubbleUserFontType by preferencesManager.bubbleUserFontType.collectAsState(
        initial = UserPreferencesManager.FONT_TYPE_SYSTEM,
    )
    val bubbleUserSystemFontName by preferencesManager.bubbleUserSystemFontName.collectAsState(
        initial = UserPreferencesManager.SYSTEM_FONT_DEFAULT,
    )
    val bubbleUserCustomFontPath by preferencesManager.bubbleUserCustomFontPath.collectAsState(initial = null)
    val bubbleAiUseCustomFont by preferencesManager.bubbleAiUseCustomFont.collectAsState(initial = false)
    val bubbleAiFontType by preferencesManager.bubbleAiFontType.collectAsState(
        initial = UserPreferencesManager.FONT_TYPE_SYSTEM,
    )
    val bubbleAiSystemFontName by preferencesManager.bubbleAiSystemFontName.collectAsState(
        initial = UserPreferencesManager.SYSTEM_FONT_DEFAULT,
    )
    val bubbleAiCustomFontPath by preferencesManager.bubbleAiCustomFontPath.collectAsState(initial = null)
    val bubbleUserFontScale by preferencesManager.bubbleUserFontScale.collectAsState(
        initial = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
    )
    val bubbleAiFontScale by preferencesManager.bubbleAiFontScale.collectAsState(
        initial = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
    )
    val bubbleUserShowBubble by preferencesManager.bubbleUserShowBubble.collectAsState(initial = true)
    val bubbleAiShowBubble by preferencesManager.bubbleAiShowBubble.collectAsState(initial = true)
    val bubbleUserUseImage by preferencesManager.bubbleUserUseImage.collectAsState(initial = false)
    val bubbleAiUseImage by preferencesManager.bubbleAiUseImage.collectAsState(initial = false)
    val bubbleUserImageUri by preferencesManager.bubbleUserImageUri.collectAsState(initial = null)
    val bubbleAiImageUri by preferencesManager.bubbleAiImageUri.collectAsState(initial = null)
    val bubbleUserImageCropLeft by preferencesManager.bubbleUserImageCropLeft.collectAsState(initial = 0f)
    val bubbleUserImageCropTop by preferencesManager.bubbleUserImageCropTop.collectAsState(initial = 0f)
    val bubbleUserImageCropRight by preferencesManager.bubbleUserImageCropRight.collectAsState(initial = 0f)
    val bubbleUserImageCropBottom by preferencesManager.bubbleUserImageCropBottom.collectAsState(initial = 0f)
    val bubbleUserImageRepeatStart by preferencesManager.bubbleUserImageRepeatStart.collectAsState(initial = 0.35f)
    val bubbleUserImageRepeatEnd by preferencesManager.bubbleUserImageRepeatEnd.collectAsState(initial = 0.65f)
    val bubbleUserImageRepeatYStart by preferencesManager.bubbleUserImageRepeatYStart.collectAsState(initial = 0.35f)
    val bubbleUserImageRepeatYEnd by preferencesManager.bubbleUserImageRepeatYEnd.collectAsState(initial = 0.65f)
    val bubbleUserImageScale by preferencesManager.bubbleUserImageScale.collectAsState(initial = 1f)
    val bubbleAiImageCropLeft by preferencesManager.bubbleAiImageCropLeft.collectAsState(initial = 0f)
    val bubbleAiImageCropTop by preferencesManager.bubbleAiImageCropTop.collectAsState(initial = 0f)
    val bubbleAiImageCropRight by preferencesManager.bubbleAiImageCropRight.collectAsState(initial = 0f)
    val bubbleAiImageCropBottom by preferencesManager.bubbleAiImageCropBottom.collectAsState(initial = 0f)
    val bubbleAiImageRepeatStart by preferencesManager.bubbleAiImageRepeatStart.collectAsState(initial = 0.35f)
    val bubbleAiImageRepeatEnd by preferencesManager.bubbleAiImageRepeatEnd.collectAsState(initial = 0.65f)
    val bubbleAiImageRepeatYStart by preferencesManager.bubbleAiImageRepeatYStart.collectAsState(initial = 0.35f)
    val bubbleAiImageRepeatYEnd by preferencesManager.bubbleAiImageRepeatYEnd.collectAsState(initial = 0.65f)
    val bubbleAiImageScale by preferencesManager.bubbleAiImageScale.collectAsState(initial = 1f)
    val bubbleImageRenderMode by preferencesManager.bubbleImageRenderMode.collectAsState(
        initial = UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_TILED_NINE_SLICE,
    )
    val bubbleUserRoundedCornersEnabled by preferencesManager.bubbleUserRoundedCornersEnabled.collectAsState(initial = true)
    val bubbleAiRoundedCornersEnabled by preferencesManager.bubbleAiRoundedCornersEnabled.collectAsState(initial = true)
    val bubbleUserContentPaddingLeft by preferencesManager.bubbleUserContentPaddingLeft.collectAsState(initial = 12f)
    val bubbleUserContentPaddingRight by preferencesManager.bubbleUserContentPaddingRight.collectAsState(initial = 12f)
    val bubbleAiContentPaddingLeft by preferencesManager.bubbleAiContentPaddingLeft.collectAsState(initial = 12f)
    val bubbleAiContentPaddingRight by preferencesManager.bubbleAiContentPaddingRight.collectAsState(initial = 12f)
    val userAvatarUri by preferencesManager.customUserAvatarUri.collectAsState(initial = null)
    val aiAvatarUri by preferencesManager.customAiAvatarUri.collectAsState(initial = null)
    val globalUserAvatarUri by displayPreferencesManager.globalUserAvatarUri.collectAsState(initial = null)
    val globalUserName by displayPreferencesManager.globalUserName.collectAsState(initial = null)
    val avatarShape by preferencesManager.avatarShape.collectAsState(
        initial = UserPreferencesManager.AVATAR_SHAPE_CIRCLE,
    )
    val avatarCornerRadius by preferencesManager.avatarCornerRadius.collectAsState(initial = 8f)
    val showThinkingProcess by preferencesManager.showThinkingProcess.collectAsState(initial = true)
    val showStatusTags by preferencesManager.showStatusTags.collectAsState(initial = true)
    val showModelProvider by preferencesManager.showModelProvider.collectAsState(initial = false)
    val showModelName by preferencesManager.showModelName.collectAsState(initial = false)
    val showRoleName by preferencesManager.showRoleName.collectAsState(initial = true)
    val showUserName by preferencesManager.showUserName.collectAsState(initial = true)
    val showMessageTokenStats by preferencesManager.showMessageTokenStats.collectAsState(initial = false)
    val showMessageTimingStats by preferencesManager.showMessageTimingStats.collectAsState(initial = false)
    val showMessageTimestamp by preferencesManager.showMessageTimestamp.collectAsState(initial = false)
    val showInputProcessingStatus by preferencesManager.showInputProcessingStatus.collectAsState(initial = true)
    val showChatFloatingDotsAnimation by preferencesManager.showChatFloatingDotsAnimation.collectAsState(initial = true)
    val useBackgroundImage by preferencesManager.useBackgroundImage.collectAsState(initial = false)
    val backgroundImageUri by preferencesManager.backgroundImageUri.collectAsState(initial = null)
    val backgroundMediaType by preferencesManager.backgroundMediaType.collectAsState(
        initial = UserPreferencesManager.MEDIA_TYPE_IMAGE,
    )
    val backgroundImageOpacity by preferencesManager.backgroundImageOpacity.collectAsState(initial = 0.3f)
    val useBackgroundBlur by preferencesManager.useBackgroundBlur.collectAsState(initial = false)
    val backgroundBlurRadius by preferencesManager.backgroundBlurRadius.collectAsState(initial = 10f)
    val recentColors by preferencesManager.recentColorsFlow.collectAsState(initial = emptyList())

    var previewExpanded by rememberSaveable { mutableStateOf(true) }
    var showColorPicker by remember { mutableStateOf(false) }
    var currentColorPickerMode by remember { mutableStateOf("bubbleUserBubble") }

    var chatStyleInput by remember { mutableStateOf(chatStyle) }
    var bubbleShowAvatarInput by remember { mutableStateOf(bubbleShowAvatar) }
    var bubbleWideLayoutEnabledInput by remember { mutableStateOf(bubbleWideLayoutEnabled) }
    var cursorUserBubbleFollowThemeInput by remember { mutableStateOf(cursorUserBubbleFollowTheme) }
    var cursorUserBubbleLiquidGlassInput by remember { mutableStateOf(cursorUserBubbleLiquidGlass) }
    var cursorUserBubbleWaterGlassInput by remember { mutableStateOf(cursorUserBubbleWaterGlass) }
    var bubbleUserBubbleLiquidGlassInput by remember { mutableStateOf(bubbleUserBubbleLiquidGlass) }
    var bubbleUserBubbleWaterGlassInput by remember { mutableStateOf(bubbleUserBubbleWaterGlass) }
    var bubbleAiBubbleLiquidGlassInput by remember { mutableStateOf(bubbleAiBubbleLiquidGlass) }
    var bubbleAiBubbleWaterGlassInput by remember { mutableStateOf(bubbleAiBubbleWaterGlass) }
    var cursorUserBubbleColorInput by remember { mutableIntStateOf(cursorUserBubbleColor ?: defaultCursorUserBubbleColor) }
    var bubbleUserBubbleColorInput by remember { mutableIntStateOf(bubbleUserBubbleColor ?: defaultBubbleUserBubbleColor) }
    var bubbleAiBubbleColorInput by remember { mutableIntStateOf(bubbleAiBubbleColor ?: defaultBubbleAiBubbleColor) }
    var bubbleUserTextColorInput by remember {
        mutableIntStateOf(
            bubbleUserTextColor ?: getTextColorForBackground(Color(bubbleUserBubbleColor ?: defaultBubbleUserBubbleColor)).toArgb(),
        )
    }
    var bubbleAiTextColorInput by remember {
        mutableIntStateOf(
            bubbleAiTextColor ?: getTextColorForBackground(Color(bubbleAiBubbleColor ?: defaultBubbleAiBubbleColor)).toArgb(),
        )
    }
    var bubbleUserUseCustomFontInput by remember { mutableStateOf(bubbleUserUseCustomFont) }
    var bubbleUserFontTypeInput by remember { mutableStateOf(bubbleUserFontType) }
    var bubbleUserSystemFontNameInput by remember { mutableStateOf(bubbleUserSystemFontName) }
    var bubbleUserCustomFontPathInput by remember { mutableStateOf(bubbleUserCustomFontPath) }
    var bubbleAiUseCustomFontInput by remember { mutableStateOf(bubbleAiUseCustomFont) }
    var bubbleAiFontTypeInput by remember { mutableStateOf(bubbleAiFontType) }
    var bubbleAiSystemFontNameInput by remember { mutableStateOf(bubbleAiSystemFontName) }
    var bubbleAiCustomFontPathInput by remember { mutableStateOf(bubbleAiCustomFontPath) }
    var bubbleUserFontScaleInput by remember { mutableFloatStateOf(bubbleUserFontScale) }
    var bubbleAiFontScaleInput by remember { mutableFloatStateOf(bubbleAiFontScale) }
    var bubbleUserShowBubbleInput by remember { mutableStateOf(bubbleUserShowBubble) }
    var bubbleAiShowBubbleInput by remember { mutableStateOf(bubbleAiShowBubble) }
    var bubbleUserUseImageInput by remember { mutableStateOf(bubbleUserUseImage) }
    var bubbleAiUseImageInput by remember { mutableStateOf(bubbleAiUseImage) }
    var bubbleUserImageUriInput by remember { mutableStateOf(bubbleUserImageUri) }
    var bubbleAiImageUriInput by remember { mutableStateOf(bubbleAiImageUri) }
    var bubbleUserImageCropLeftInput by remember { mutableFloatStateOf(bubbleUserImageCropLeft) }
    var bubbleUserImageCropTopInput by remember { mutableFloatStateOf(bubbleUserImageCropTop) }
    var bubbleUserImageCropRightInput by remember { mutableFloatStateOf(bubbleUserImageCropRight) }
    var bubbleUserImageCropBottomInput by remember { mutableFloatStateOf(bubbleUserImageCropBottom) }
    var bubbleUserImageRepeatStartInput by remember { mutableFloatStateOf(bubbleUserImageRepeatStart) }
    var bubbleUserImageRepeatEndInput by remember { mutableFloatStateOf(bubbleUserImageRepeatEnd) }
    var bubbleUserImageRepeatYStartInput by remember { mutableFloatStateOf(bubbleUserImageRepeatYStart) }
    var bubbleUserImageRepeatYEndInput by remember { mutableFloatStateOf(bubbleUserImageRepeatYEnd) }
    var bubbleUserImageScaleInput by remember { mutableFloatStateOf(bubbleUserImageScale) }
    var bubbleAiImageCropLeftInput by remember { mutableFloatStateOf(bubbleAiImageCropLeft) }
    var bubbleAiImageCropTopInput by remember { mutableFloatStateOf(bubbleAiImageCropTop) }
    var bubbleAiImageCropRightInput by remember { mutableFloatStateOf(bubbleAiImageCropRight) }
    var bubbleAiImageCropBottomInput by remember { mutableFloatStateOf(bubbleAiImageCropBottom) }
    var bubbleAiImageRepeatStartInput by remember { mutableFloatStateOf(bubbleAiImageRepeatStart) }
    var bubbleAiImageRepeatEndInput by remember { mutableFloatStateOf(bubbleAiImageRepeatEnd) }
    var bubbleAiImageRepeatYStartInput by remember { mutableFloatStateOf(bubbleAiImageRepeatYStart) }
    var bubbleAiImageRepeatYEndInput by remember { mutableFloatStateOf(bubbleAiImageRepeatYEnd) }
    var bubbleAiImageScaleInput by remember { mutableFloatStateOf(bubbleAiImageScale) }
    var bubbleImageRenderModeInput by remember { mutableStateOf(bubbleImageRenderMode) }
    var bubbleUserRoundedCornersEnabledInput by remember { mutableStateOf(bubbleUserRoundedCornersEnabled) }
    var bubbleAiRoundedCornersEnabledInput by remember { mutableStateOf(bubbleAiRoundedCornersEnabled) }
    var bubbleUserContentPaddingLeftInput by remember { mutableFloatStateOf(bubbleUserContentPaddingLeft) }
    var bubbleUserContentPaddingRightInput by remember { mutableFloatStateOf(bubbleUserContentPaddingRight) }
    var bubbleAiContentPaddingLeftInput by remember { mutableFloatStateOf(bubbleAiContentPaddingLeft) }
    var bubbleAiContentPaddingRightInput by remember { mutableFloatStateOf(bubbleAiContentPaddingRight) }
    var userAvatarUriInput by remember { mutableStateOf(userAvatarUri) }
    var aiAvatarUriInput by remember { mutableStateOf(aiAvatarUri) }
    var globalUserAvatarUriInput by remember { mutableStateOf(globalUserAvatarUri) }
    var globalUserNameInput by remember { mutableStateOf(globalUserName) }
    var avatarShapeInput by remember { mutableStateOf(avatarShape) }
    var avatarCornerRadiusInput by remember { mutableFloatStateOf(avatarCornerRadius) }
    var showThinkingProcessInput by remember { mutableStateOf(showThinkingProcess) }
    var showStatusTagsInput by remember { mutableStateOf(showStatusTags) }
    var showModelProviderInput by remember { mutableStateOf(showModelProvider) }
    var showModelNameInput by remember { mutableStateOf(showModelName) }
    var showRoleNameInput by remember { mutableStateOf(showRoleName) }
    var showUserNameInput by remember { mutableStateOf(showUserName) }
    var showMessageTokenStatsInput by remember { mutableStateOf(showMessageTokenStats) }
    var showMessageTimingStatsInput by remember { mutableStateOf(showMessageTimingStats) }
    var showMessageTimestampInput by remember { mutableStateOf(showMessageTimestamp) }
    var showInputProcessingStatusInput by remember { mutableStateOf(showInputProcessingStatus) }
    var showChatFloatingDotsAnimationInput by remember { mutableStateOf(showChatFloatingDotsAnimation) }

    LaunchedEffect(
        chatStyle,
        bubbleShowAvatar,
        bubbleWideLayoutEnabled,
        cursorUserBubbleFollowTheme,
        cursorUserBubbleLiquidGlass,
        cursorUserBubbleWaterGlass,
        bubbleUserBubbleLiquidGlass,
        bubbleUserBubbleWaterGlass,
        bubbleAiBubbleLiquidGlass,
        bubbleAiBubbleWaterGlass,
        cursorUserBubbleColor,
        bubbleUserBubbleColor,
        bubbleAiBubbleColor,
        bubbleUserTextColor,
        bubbleAiTextColor,
        bubbleUserUseCustomFont,
        bubbleUserFontType,
        bubbleUserSystemFontName,
        bubbleUserCustomFontPath,
        bubbleAiUseCustomFont,
        bubbleAiFontType,
        bubbleAiSystemFontName,
        bubbleAiCustomFontPath,
        bubbleUserFontScale,
        bubbleAiFontScale,
        bubbleUserShowBubble,
        bubbleAiShowBubble,
        bubbleUserUseImage,
        bubbleAiUseImage,
        bubbleUserImageUri,
        bubbleAiImageUri,
        bubbleUserImageCropLeft,
        bubbleUserImageCropTop,
        bubbleUserImageCropRight,
        bubbleUserImageCropBottom,
        bubbleUserImageRepeatStart,
        bubbleUserImageRepeatEnd,
        bubbleUserImageRepeatYStart,
        bubbleUserImageRepeatYEnd,
        bubbleUserImageScale,
        bubbleAiImageCropLeft,
        bubbleAiImageCropTop,
        bubbleAiImageCropRight,
        bubbleAiImageCropBottom,
        bubbleAiImageRepeatStart,
        bubbleAiImageRepeatEnd,
        bubbleAiImageRepeatYStart,
        bubbleAiImageRepeatYEnd,
        bubbleAiImageScale,
        bubbleImageRenderMode,
        bubbleUserRoundedCornersEnabled,
        bubbleAiRoundedCornersEnabled,
        bubbleUserContentPaddingLeft,
        bubbleUserContentPaddingRight,
        bubbleAiContentPaddingLeft,
        bubbleAiContentPaddingRight,
        userAvatarUri,
        aiAvatarUri,
        globalUserAvatarUri,
        globalUserName,
        avatarShape,
        avatarCornerRadius,
        showThinkingProcess,
        showStatusTags,
        showModelProvider,
        showModelName,
        showRoleName,
        showUserName,
        showMessageTokenStats,
        showMessageTimingStats,
        showMessageTimestamp,
        showInputProcessingStatus,
        showChatFloatingDotsAnimation,
    ) {
        val resolvedUserBubble = bubbleUserBubbleColor ?: defaultBubbleUserBubbleColor
        val resolvedAiBubble = bubbleAiBubbleColor ?: defaultBubbleAiBubbleColor
        chatStyleInput = chatStyle
        bubbleShowAvatarInput = bubbleShowAvatar
        bubbleWideLayoutEnabledInput = bubbleWideLayoutEnabled
        cursorUserBubbleFollowThemeInput = cursorUserBubbleFollowTheme
        cursorUserBubbleLiquidGlassInput = cursorUserBubbleLiquidGlass
        cursorUserBubbleWaterGlassInput = cursorUserBubbleWaterGlass
        bubbleUserBubbleLiquidGlassInput = bubbleUserBubbleLiquidGlass
        bubbleUserBubbleWaterGlassInput = bubbleUserBubbleWaterGlass
        bubbleAiBubbleLiquidGlassInput = bubbleAiBubbleLiquidGlass
        bubbleAiBubbleWaterGlassInput = bubbleAiBubbleWaterGlass
        cursorUserBubbleColorInput = cursorUserBubbleColor ?: defaultCursorUserBubbleColor
        bubbleUserBubbleColorInput = resolvedUserBubble
        bubbleAiBubbleColorInput = resolvedAiBubble
        bubbleUserTextColorInput =
            bubbleUserTextColor ?: getTextColorForBackground(Color(resolvedUserBubble)).toArgb()
        bubbleAiTextColorInput =
            bubbleAiTextColor ?: getTextColorForBackground(Color(resolvedAiBubble)).toArgb()
        bubbleUserUseCustomFontInput = bubbleUserUseCustomFont
        bubbleUserFontTypeInput = bubbleUserFontType
        bubbleUserSystemFontNameInput = bubbleUserSystemFontName
        bubbleUserCustomFontPathInput = bubbleUserCustomFontPath
        bubbleAiUseCustomFontInput = bubbleAiUseCustomFont
        bubbleAiFontTypeInput = bubbleAiFontType
        bubbleAiSystemFontNameInput = bubbleAiSystemFontName
        bubbleAiCustomFontPathInput = bubbleAiCustomFontPath
        bubbleUserFontScaleInput = bubbleUserFontScale
        bubbleAiFontScaleInput = bubbleAiFontScale
        bubbleUserShowBubbleInput = bubbleUserShowBubble
        bubbleAiShowBubbleInput = bubbleAiShowBubble
        bubbleUserUseImageInput = bubbleUserUseImage
        bubbleAiUseImageInput = bubbleAiUseImage
        bubbleUserImageUriInput = bubbleUserImageUri
        bubbleAiImageUriInput = bubbleAiImageUri
        bubbleUserImageCropLeftInput = bubbleUserImageCropLeft
        bubbleUserImageCropTopInput = bubbleUserImageCropTop
        bubbleUserImageCropRightInput = bubbleUserImageCropRight
        bubbleUserImageCropBottomInput = bubbleUserImageCropBottom
        bubbleUserImageRepeatStartInput = bubbleUserImageRepeatStart
        bubbleUserImageRepeatEndInput = bubbleUserImageRepeatEnd
        bubbleUserImageRepeatYStartInput = bubbleUserImageRepeatYStart
        bubbleUserImageRepeatYEndInput = bubbleUserImageRepeatYEnd
        bubbleUserImageScaleInput = bubbleUserImageScale
        bubbleAiImageCropLeftInput = bubbleAiImageCropLeft
        bubbleAiImageCropTopInput = bubbleAiImageCropTop
        bubbleAiImageCropRightInput = bubbleAiImageCropRight
        bubbleAiImageCropBottomInput = bubbleAiImageCropBottom
        bubbleAiImageRepeatStartInput = bubbleAiImageRepeatStart
        bubbleAiImageRepeatEndInput = bubbleAiImageRepeatEnd
        bubbleAiImageRepeatYStartInput = bubbleAiImageRepeatYStart
        bubbleAiImageRepeatYEndInput = bubbleAiImageRepeatYEnd
        bubbleAiImageScaleInput = bubbleAiImageScale
        bubbleImageRenderModeInput = bubbleImageRenderMode
        bubbleUserRoundedCornersEnabledInput = bubbleUserRoundedCornersEnabled
        bubbleAiRoundedCornersEnabledInput = bubbleAiRoundedCornersEnabled
        bubbleUserContentPaddingLeftInput = bubbleUserContentPaddingLeft
        bubbleUserContentPaddingRightInput = bubbleUserContentPaddingRight
        bubbleAiContentPaddingLeftInput = bubbleAiContentPaddingLeft
        bubbleAiContentPaddingRightInput = bubbleAiContentPaddingRight
        userAvatarUriInput = userAvatarUri
        aiAvatarUriInput = aiAvatarUri
        globalUserAvatarUriInput = globalUserAvatarUri
        globalUserNameInput = globalUserName
        avatarShapeInput = avatarShape
        avatarCornerRadiusInput = avatarCornerRadius
        showThinkingProcessInput = showThinkingProcess
        showStatusTagsInput = showStatusTags
        showModelProviderInput = showModelProvider
        showModelNameInput = showModelName
        showRoleNameInput = showRoleName
        showUserNameInput = showUserName
        showMessageTokenStatsInput = showMessageTokenStats
        showMessageTimingStatsInput = showMessageTimingStats
        showMessageTimestampInput = showMessageTimestamp
        showInputProcessingStatusInput = showInputProcessingStatus
        showChatFloatingDotsAnimationInput = showChatFloatingDotsAnimation
    }

    val requests = rememberSaveable(
        saver = listSaver<ThemePickerRequests, Any>(
            save = { it.save() },
            restore = { ThemePickerRequests.restore(it) },
        ),
    ) { ThemePickerRequests() }
    val pickerScope = rememberCoroutineScope()
    val picker = ThemePicker(requests, pickerScope, shared)
    LaunchedEffect(requests) {
        if (requests.interrupted) picker.failed()
    }
    val runtime = key(picker.key) {
        rememberThemeSettingsChatRuntime(
            shared = shared,
            picker = picker,
            clearUserPreview = {
                bubbleUserImageUriInput = null
                bubbleUserUseImageInput = false
            },
            clearAiPreview = {
                bubbleAiImageUriInput = null
                bubbleAiUseImageInput = false
            },
        )
    }

    val isBubbleMode = chatStyleInput == UserPreferencesManager.CHAT_STYLE_BUBBLE
    val previewChatStyle = if (isBubbleMode) ChatStyle.BUBBLE else ChatStyle.CURSOR

    val previewUserImageStyle =
        remember(
            isBubbleMode,
            bubbleUserShowBubbleInput,
            bubbleUserBubbleLiquidGlassInput,
            bubbleUserBubbleWaterGlassInput,
            bubbleUserUseImageInput,
            bubbleUserImageUriInput,
            bubbleUserImageCropLeftInput,
            bubbleUserImageCropTopInput,
            bubbleUserImageCropRightInput,
            bubbleUserImageCropBottomInput,
            bubbleUserImageRepeatStartInput,
            bubbleUserImageRepeatEndInput,
            bubbleUserImageRepeatYStartInput,
            bubbleUserImageRepeatYEndInput,
            bubbleUserImageScaleInput,
            bubbleImageRenderModeInput,
        ) {
            val uri = bubbleUserImageUriInput
            if (
                isBubbleMode &&
                    bubbleUserShowBubbleInput &&
                    !bubbleUserBubbleLiquidGlassInput &&
                    !bubbleUserBubbleWaterGlassInput &&
                    bubbleUserUseImageInput &&
                    !uri.isNullOrBlank()
            ) {
                BubbleImageStyleConfig(
                    imageUri = uri,
                    cropLeftRatio = bubbleUserImageCropLeftInput,
                    cropTopRatio = bubbleUserImageCropTopInput,
                    cropRightRatio = bubbleUserImageCropRightInput,
                    cropBottomRatio = bubbleUserImageCropBottomInput,
                    repeatXStartRatio = bubbleUserImageRepeatStartInput,
                    repeatXEndRatio = bubbleUserImageRepeatEndInput,
                    repeatYStartRatio = bubbleUserImageRepeatYStartInput,
                    repeatYEndRatio = bubbleUserImageRepeatYEndInput,
                    imageScale = bubbleUserImageScaleInput,
                    renderMode = bubbleImageRenderModeInput,
                )
            } else {
                null
            }
        }
    val previewAiImageStyle =
        remember(
            isBubbleMode,
            bubbleAiShowBubbleInput,
            bubbleAiBubbleLiquidGlassInput,
            bubbleAiBubbleWaterGlassInput,
            bubbleAiUseImageInput,
            bubbleAiImageUriInput,
            bubbleAiImageCropLeftInput,
            bubbleAiImageCropTopInput,
            bubbleAiImageCropRightInput,
            bubbleAiImageCropBottomInput,
            bubbleAiImageRepeatStartInput,
            bubbleAiImageRepeatEndInput,
            bubbleAiImageRepeatYStartInput,
            bubbleAiImageRepeatYEndInput,
            bubbleAiImageScaleInput,
            bubbleImageRenderModeInput,
        ) {
            val uri = bubbleAiImageUriInput
            if (
                isBubbleMode &&
                    bubbleAiShowBubbleInput &&
                    !bubbleAiBubbleLiquidGlassInput &&
                    !bubbleAiBubbleWaterGlassInput &&
                    bubbleAiUseImageInput &&
                    !uri.isNullOrBlank()
            ) {
                BubbleImageStyleConfig(
                    imageUri = uri,
                    cropLeftRatio = bubbleAiImageCropLeftInput,
                    cropTopRatio = bubbleAiImageCropTopInput,
                    cropRightRatio = bubbleAiImageCropRightInput,
                    cropBottomRatio = bubbleAiImageCropBottomInput,
                    repeatXStartRatio = bubbleAiImageRepeatStartInput,
                    repeatXEndRatio = bubbleAiImageRepeatEndInput,
                    repeatYStartRatio = bubbleAiImageRepeatYStartInput,
                    repeatYEndRatio = bubbleAiImageRepeatYEndInput,
                    imageScale = bubbleAiImageScaleInput,
                    renderMode = bubbleImageRenderModeInput,
                )
            } else {
                null
            }
        }
    val previewUserFontFamily =
        remember(
            shared.context,
            bubbleUserUseCustomFontInput,
            bubbleUserFontTypeInput,
            bubbleUserSystemFontNameInput,
            bubbleUserCustomFontPathInput,
        ) {
            resolveConfiguredFontFamily(
                context = shared.context,
                useCustomFont = bubbleUserUseCustomFontInput,
                fontType = bubbleUserFontTypeInput,
                systemFontName = bubbleUserSystemFontNameInput,
                customFontPath = bubbleUserCustomFontPathInput,
            )
        }
    val previewAiFontFamily =
        remember(
            shared.context,
            bubbleAiUseCustomFontInput,
            bubbleAiFontTypeInput,
            bubbleAiSystemFontNameInput,
            bubbleAiCustomFontPathInput,
        ) {
            resolveConfiguredFontFamily(
                context = shared.context,
                useCustomFont = bubbleAiUseCustomFontInput,
                fontType = bubbleAiFontTypeInput,
                systemFontName = bubbleAiSystemFontNameInput,
                customFontPath = bubbleAiCustomFontPathInput,
            )
        }

    val previewUserBubbleColor =
        when {
            !isBubbleMode && cursorUserBubbleFollowThemeInput -> MaterialTheme.colorScheme.primaryContainer
            !isBubbleMode -> Color(cursorUserBubbleColorInput)
            else -> Color(bubbleUserBubbleColorInput)
        }
    val previewAiBubbleColor =
        if (isBubbleMode) Color(bubbleAiBubbleColorInput) else MaterialTheme.colorScheme.surface
    val previewUserTextColor =
        when {
            !bubbleUserShowBubbleInput && isBubbleMode && bubbleUserTextColor != null ->
                Color(bubbleUserTextColorInput)
            !bubbleUserShowBubbleInput -> Color(defaultOnSurfaceColor)
            !isBubbleMode && cursorUserBubbleFollowThemeInput -> MaterialTheme.colorScheme.onPrimaryContainer
            !isBubbleMode -> getTextColorForBackground(previewUserBubbleColor.copy(alpha = 1f))
            else -> Color(bubbleUserTextColorInput)
        }
    val previewAiTextColor =
        when {
            !bubbleAiShowBubbleInput && isBubbleMode && bubbleAiTextColor != null ->
                Color(bubbleAiTextColorInput)
            !bubbleAiShowBubbleInput -> Color(defaultOnSurfaceColor)
            isBubbleMode -> Color(bubbleAiTextColorInput)
            else -> Color(defaultOnSurfaceColor)
        }

    val userBubbleMaterial =
        when {
            bubbleUserBubbleWaterGlassInput -> BubbleSurfaceMaterial.WATER_GLASS
            bubbleUserBubbleLiquidGlassInput -> BubbleSurfaceMaterial.LIQUID_GLASS
            bubbleUserUseImageInput -> BubbleSurfaceMaterial.IMAGE
            else -> BubbleSurfaceMaterial.SOLID
        }
    val aiBubbleMaterial =
        when {
            bubbleAiBubbleWaterGlassInput -> BubbleSurfaceMaterial.WATER_GLASS
            bubbleAiBubbleLiquidGlassInput -> BubbleSurfaceMaterial.LIQUID_GLASS
            bubbleAiUseImageInput -> BubbleSurfaceMaterial.IMAGE
            else -> BubbleSurfaceMaterial.SOLID
        }
    val cursorUserMaterial =
        when {
            cursorUserBubbleWaterGlassInput -> CursorUserSurfaceMaterial.WATER_GLASS
            cursorUserBubbleLiquidGlassInput -> CursorUserSurfaceMaterial.LIQUID_GLASS
            else -> CursorUserSurfaceMaterial.SOLID
        }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 顶部固定实时预览：调整下方气泡、字号、字体、颜色或取消边框时立刻可见。
        StickyChatStylePreviewCard(
            expanded = previewExpanded,
            onToggleExpanded = { previewExpanded = !previewExpanded },
            bubble = previewChatStyle == ChatStyle.BUBBLE,
            userShowBubble = bubbleUserShowBubbleInput,
            aiShowBubble = bubbleAiShowBubbleInput,
            userColor = previewUserBubbleColor,
            aiColor = previewAiBubbleColor,
            userTextColor = previewUserTextColor,
            aiTextColor = previewAiTextColor,
            userLiquidGlass = if (isBubbleMode) bubbleUserBubbleLiquidGlassInput else cursorUserBubbleLiquidGlassInput,
            userWaterGlass = if (isBubbleMode) bubbleUserBubbleWaterGlassInput else cursorUserBubbleWaterGlassInput,
            aiLiquidGlass = isBubbleMode && bubbleAiBubbleLiquidGlassInput,
            aiWaterGlass = isBubbleMode && bubbleAiBubbleWaterGlassInput,
            userFontFamily = previewUserFontFamily,
            aiFontFamily = previewAiFontFamily,
            userFontScale = bubbleUserFontScaleInput,
            aiFontScale = bubbleAiFontScaleInput,
            userImageStyle = previewUserImageStyle,
            aiImageStyle = previewAiImageStyle,
            bubbleShowAvatar = bubbleShowAvatarInput,
            bubbleWideLayoutEnabled = bubbleWideLayoutEnabledInput,
            bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabledInput,
            bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabledInput,
            bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeftInput,
            bubbleUserContentPaddingRight = bubbleUserContentPaddingRightInput,
            bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeftInput,
            bubbleAiContentPaddingRight = bubbleAiContentPaddingRightInput,
            userAvatarUri = userAvatarUriInput ?: globalUserAvatarUriInput,
            aiAvatarUri = aiAvatarUriInput ?: shared.activeThemeTargetAvatarUri,
            avatarShapePref = avatarShapeInput,
            avatarCornerRadius = avatarCornerRadiusInput,
            userName = globalUserNameInput,
            roleName = shared.activeThemeTargetName,
            showUserName = showUserNameInput,
            showRoleName = showRoleNameInput,
            backgroundImageUri =
                if (backgroundMediaType == UserPreferencesManager.MEDIA_TYPE_IMAGE) backgroundImageUri else null,
            useBackgroundImage = useBackgroundImage,
            backgroundImageOpacity = backgroundImageOpacity,
            useBackgroundBlur = useBackgroundBlur,
            backgroundBlurRadius = backgroundBlurRadius,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThemeSettingsCharacterBindingInfoCard(
                aiAvatarUri = shared.activeThemeTargetAvatarUri,
                activeCharacterName = shared.activeThemeTargetName,
                isGroupTarget = shared.isGroupThemeTarget,
                cardColors = cardColors,
            )

            ThemeSettingsChatLayoutCard(
                chatStyleInput = chatStyleInput,
                onChatStyleChange = { style ->
                    chatStyleInput = style
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(chatStyle = style)
                    }
                },
                bubbleShowAvatarInput = bubbleShowAvatarInput,
                onBubbleShowAvatarChange = { show ->
                    bubbleShowAvatarInput = show
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleShowAvatar = show)
                    }
                },
                bubbleWideLayoutEnabledInput = bubbleWideLayoutEnabledInput,
                onBubbleWideLayoutEnabledChange = { wide ->
                    bubbleWideLayoutEnabledInput = wide
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleWideLayoutEnabled = wide)
                    }
                },
            )

            ThemeSettingsUserMessageCard(
                isBubbleMode = isBubbleMode,
                showBubble = bubbleUserShowBubbleInput,
                onShowBubbleChange = { show ->
                    bubbleUserShowBubbleInput = show
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserShowBubble = show)
                    }
                },
                fontScale = bubbleUserFontScaleInput,
                onFontScaleChange = { bubbleUserFontScaleInput = it },
                onFontScaleChangeFinished = { committed ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserFontScale = committed)
                    }
                },
                cursorFollowTheme = cursorUserBubbleFollowThemeInput,
                onCursorFollowThemeChange = { follow ->
                    cursorUserBubbleFollowThemeInput = follow
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(cursorUserBubbleFollowTheme = follow)
                    }
                },
                cursorMaterial = cursorUserMaterial,
                onCursorMaterialChange = { material ->
                    val liquid = material == CursorUserSurfaceMaterial.LIQUID_GLASS
                    val water = material == CursorUserSurfaceMaterial.WATER_GLASS
                    cursorUserBubbleLiquidGlassInput = liquid
                    cursorUserBubbleWaterGlassInput = water
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(
                            cursorUserBubbleLiquidGlass = liquid,
                            cursorUserBubbleWaterGlass = water,
                        )
                    }
                },
                bubbleMaterial = userBubbleMaterial,
                onBubbleMaterialChange = { material ->
                    val liquid = material == BubbleSurfaceMaterial.LIQUID_GLASS
                    val water = material == BubbleSurfaceMaterial.WATER_GLASS
                    val useImg = material == BubbleSurfaceMaterial.IMAGE
                    bubbleUserBubbleLiquidGlassInput = liquid
                    bubbleUserBubbleWaterGlassInput = water
                    bubbleUserUseImageInput = useImg
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(
                            bubbleUserBubbleLiquidGlass = liquid,
                            bubbleUserBubbleWaterGlass = water,
                            bubbleUserUseImage = useImg,
                        )
                    }
                },
                bubbleRoundedCorners = bubbleUserRoundedCornersEnabledInput,
                onBubbleRoundedCornersChange = { enabled ->
                    bubbleUserRoundedCornersEnabledInput = enabled
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserRoundedCornersEnabled = enabled)
                    }
                },
                bubbleColor = previewUserBubbleColor,
                hasCustomBubbleColor =
                    if (isBubbleMode) bubbleUserBubbleColor != null else cursorUserBubbleColor != null,
                onPickBubbleColor = {
                    currentColorPickerMode = if (isBubbleMode) "bubbleUserBubble" else "cursorUserBubble"
                    showColorPicker = true
                },
                onResetBubbleColor = {
                    if (isBubbleMode) {
                        bubbleUserBubbleColorInput = defaultBubbleUserBubbleColor
                        shared.saveThemeSettingsWithCharacterCard {
                            preferencesManager.clearThemeColors(clearBubbleUserBubbleColor = true)
                        }
                    } else {
                        cursorUserBubbleColorInput = defaultCursorUserBubbleColor
                        shared.saveThemeSettingsWithCharacterCard {
                            preferencesManager.clearThemeColors(clearCursorUserBubbleColor = true)
                        }
                    }
                },
                textColor = previewUserTextColor,
                hasCustomTextColor = bubbleUserTextColor != null,
                onPickTextColor = {
                    currentColorPickerMode = "bubbleUserText"
                    showColorPicker = true
                },
                onResetTextColor = {
                    bubbleUserTextColorInput =
                        if (bubbleUserShowBubbleInput) {
                            getTextColorForBackground(Color(bubbleUserBubbleColorInput)).toArgb()
                        } else {
                            defaultOnSurfaceColor
                        }
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.clearThemeColors(clearBubbleUserTextColor = true)
                    }
                },
                useCustomFont = bubbleUserUseCustomFontInput,
                onUseCustomFontChange = { enabled ->
                    bubbleUserUseCustomFontInput = enabled
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserUseCustomFont = enabled)
                    }
                },
                fontType = bubbleUserFontTypeInput,
                onFontTypeChange = { type ->
                    bubbleUserFontTypeInput = type
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserFontType = type)
                    }
                },
                systemFontName = bubbleUserSystemFontNameInput,
                onSystemFontNameChange = { fontName ->
                    bubbleUserSystemFontNameInput = fontName
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserSystemFontName = fontName)
                    }
                },
                customFontPath = bubbleUserCustomFontPathInput,
                onPickFont = runtime.onPickBubbleUserFont,
                onClearFont = {
                    bubbleUserCustomFontPathInput = null
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserCustomFontPath = "")
                    }
                },
                imageRenderMode = bubbleImageRenderModeInput,
                onImageRenderModeChange = { mode ->
                    bubbleImageRenderModeInput = mode
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleImageRenderMode = mode)
                    }
                },
                imageUri = bubbleUserImageUriInput,
                onPickImage = runtime.onPickBubbleUserImage,
                onClearImage = runtime.onClearBubbleUserImage,
                previewImageStyle = previewUserImageStyle,
                cropLeft = bubbleUserImageCropLeftInput,
                onCropLeftChange = { bubbleUserImageCropLeftInput = it },
                onCropLeftFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageCropLeft = v)
                    }
                },
                cropTop = bubbleUserImageCropTopInput,
                onCropTopChange = { bubbleUserImageCropTopInput = it },
                onCropTopFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageCropTop = v)
                    }
                },
                cropRight = bubbleUserImageCropRightInput,
                onCropRightChange = { bubbleUserImageCropRightInput = it },
                onCropRightFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageCropRight = v)
                    }
                },
                cropBottom = bubbleUserImageCropBottomInput,
                onCropBottomChange = { bubbleUserImageCropBottomInput = it },
                onCropBottomFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageCropBottom = v)
                    }
                },
                repeatXStart = bubbleUserImageRepeatStartInput,
                onRepeatXStartChange = { bubbleUserImageRepeatStartInput = it },
                onRepeatXStartFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageRepeatStart = v)
                    }
                },
                repeatXEnd = bubbleUserImageRepeatEndInput,
                onRepeatXEndChange = { bubbleUserImageRepeatEndInput = it },
                onRepeatXEndFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageRepeatEnd = v)
                    }
                },
                repeatYStart = bubbleUserImageRepeatYStartInput,
                onRepeatYStartChange = { bubbleUserImageRepeatYStartInput = it },
                onRepeatYStartFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageRepeatYStart = v)
                    }
                },
                repeatYEnd = bubbleUserImageRepeatYEndInput,
                onRepeatYEndChange = { bubbleUserImageRepeatYEndInput = it },
                onRepeatYEndFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageRepeatYEnd = v)
                    }
                },
                imageScale = bubbleUserImageScaleInput,
                onImageScaleChange = { bubbleUserImageScaleInput = it },
                onImageScaleFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserImageScale = v)
                    }
                },
                contentPaddingLeft = bubbleUserContentPaddingLeftInput,
                onContentPaddingLeftChange = { bubbleUserContentPaddingLeftInput = it },
                onContentPaddingLeftFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserContentPaddingLeft = v)
                    }
                },
                contentPaddingRight = bubbleUserContentPaddingRightInput,
                onContentPaddingRightChange = { bubbleUserContentPaddingRightInput = it },
                onContentPaddingRightFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleUserContentPaddingRight = v)
                    }
                },
            )

            ThemeSettingsAiMessageCard(
                isBubbleMode = isBubbleMode,
                showBubble = bubbleAiShowBubbleInput,
                onShowBubbleChange = { show ->
                    bubbleAiShowBubbleInput = show
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiShowBubble = show)
                    }
                },
                fontScale = bubbleAiFontScaleInput,
                onFontScaleChange = { bubbleAiFontScaleInput = it },
                onFontScaleChangeFinished = { committed ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiFontScale = committed)
                    }
                },
                bubbleMaterial = aiBubbleMaterial,
                onBubbleMaterialChange = { material ->
                    val liquid = material == BubbleSurfaceMaterial.LIQUID_GLASS
                    val water = material == BubbleSurfaceMaterial.WATER_GLASS
                    val useImg = material == BubbleSurfaceMaterial.IMAGE
                    bubbleAiBubbleLiquidGlassInput = liquid
                    bubbleAiBubbleWaterGlassInput = water
                    bubbleAiUseImageInput = useImg
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(
                            bubbleAiBubbleLiquidGlass = liquid,
                            bubbleAiBubbleWaterGlass = water,
                            bubbleAiUseImage = useImg,
                        )
                    }
                },
                bubbleRoundedCorners = bubbleAiRoundedCornersEnabledInput,
                onBubbleRoundedCornersChange = { enabled ->
                    bubbleAiRoundedCornersEnabledInput = enabled
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiRoundedCornersEnabled = enabled)
                    }
                },
                bubbleColor = previewAiBubbleColor,
                hasCustomBubbleColor = bubbleAiBubbleColor != null,
                onPickBubbleColor = {
                    currentColorPickerMode = "bubbleAiBubble"
                    showColorPicker = true
                },
                onResetBubbleColor = {
                    bubbleAiBubbleColorInput = defaultBubbleAiBubbleColor
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.clearThemeColors(clearBubbleAiBubbleColor = true)
                    }
                },
                textColor = previewAiTextColor,
                hasCustomTextColor = bubbleAiTextColor != null,
                onPickTextColor = {
                    currentColorPickerMode = "bubbleAiText"
                    showColorPicker = true
                },
                onResetTextColor = {
                    bubbleAiTextColorInput =
                        if (bubbleAiShowBubbleInput) {
                            getTextColorForBackground(Color(bubbleAiBubbleColorInput)).toArgb()
                        } else {
                            defaultOnSurfaceColor
                        }
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.clearThemeColors(clearBubbleAiTextColor = true)
                    }
                },
                useCustomFont = bubbleAiUseCustomFontInput,
                onUseCustomFontChange = { enabled ->
                    bubbleAiUseCustomFontInput = enabled
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiUseCustomFont = enabled)
                    }
                },
                fontType = bubbleAiFontTypeInput,
                onFontTypeChange = { type ->
                    bubbleAiFontTypeInput = type
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiFontType = type)
                    }
                },
                systemFontName = bubbleAiSystemFontNameInput,
                onSystemFontNameChange = { fontName ->
                    bubbleAiSystemFontNameInput = fontName
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiSystemFontName = fontName)
                    }
                },
                customFontPath = bubbleAiCustomFontPathInput,
                onPickFont = runtime.onPickBubbleAiFont,
                onClearFont = {
                    bubbleAiCustomFontPathInput = null
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiCustomFontPath = "")
                    }
                },
                imageRenderMode = bubbleImageRenderModeInput,
                onImageRenderModeChange = { mode ->
                    bubbleImageRenderModeInput = mode
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleImageRenderMode = mode)
                    }
                },
                imageUri = bubbleAiImageUriInput,
                onPickImage = runtime.onPickBubbleAiImage,
                onClearImage = runtime.onClearBubbleAiImage,
                previewImageStyle = previewAiImageStyle,
                cropLeft = bubbleAiImageCropLeftInput,
                onCropLeftChange = { bubbleAiImageCropLeftInput = it },
                onCropLeftFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageCropLeft = v)
                    }
                },
                cropTop = bubbleAiImageCropTopInput,
                onCropTopChange = { bubbleAiImageCropTopInput = it },
                onCropTopFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageCropTop = v)
                    }
                },
                cropRight = bubbleAiImageCropRightInput,
                onCropRightChange = { bubbleAiImageCropRightInput = it },
                onCropRightFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageCropRight = v)
                    }
                },
                cropBottom = bubbleAiImageCropBottomInput,
                onCropBottomChange = { bubbleAiImageCropBottomInput = it },
                onCropBottomFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageCropBottom = v)
                    }
                },
                repeatXStart = bubbleAiImageRepeatStartInput,
                onRepeatXStartChange = { bubbleAiImageRepeatStartInput = it },
                onRepeatXStartFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageRepeatStart = v)
                    }
                },
                repeatXEnd = bubbleAiImageRepeatEndInput,
                onRepeatXEndChange = { bubbleAiImageRepeatEndInput = it },
                onRepeatXEndFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageRepeatEnd = v)
                    }
                },
                repeatYStart = bubbleAiImageRepeatYStartInput,
                onRepeatYStartChange = { bubbleAiImageRepeatYStartInput = it },
                onRepeatYStartFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageRepeatYStart = v)
                    }
                },
                repeatYEnd = bubbleAiImageRepeatYEndInput,
                onRepeatYEndChange = { bubbleAiImageRepeatYEndInput = it },
                onRepeatYEndFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageRepeatYEnd = v)
                    }
                },
                imageScale = bubbleAiImageScaleInput,
                onImageScaleChange = { bubbleAiImageScaleInput = it },
                onImageScaleFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiImageScale = v)
                    }
                },
                contentPaddingLeft = bubbleAiContentPaddingLeftInput,
                onContentPaddingLeftChange = { bubbleAiContentPaddingLeftInput = it },
                onContentPaddingLeftFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiContentPaddingLeft = v)
                    }
                },
                contentPaddingRight = bubbleAiContentPaddingRightInput,
                onContentPaddingRightChange = { bubbleAiContentPaddingRightInput = it },
                onContentPaddingRightFinished = { v ->
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(bubbleAiContentPaddingRight = v)
                    }
                },
            )

            ThemeSettingsAvatarSection(
                scope = shared.scope,
                preferencesManager = preferencesManager,
                displayPreferencesManager = displayPreferencesManager,
                saveThemeSettingsWithCharacterCard = shared.saveThemeSettingsWithCharacterCard,
                userAvatarUriInput = userAvatarUriInput,
                onUserAvatarUriInputChange = { userAvatarUriInput = it },
                globalUserAvatarUriInput = globalUserAvatarUriInput,
                onGlobalUserAvatarUriInputChange = { globalUserAvatarUriInput = it },
                savedGlobalUserName = globalUserName,
                globalUserNameInput = globalUserNameInput,
                onGlobalUserNameInputChange = { globalUserNameInput = it },
                avatarShapeInput = avatarShapeInput,
                onAvatarShapeInputChange = { avatarShapeInput = it },
                avatarCornerRadiusInput = avatarCornerRadiusInput,
                onAvatarCornerRadiusInputChange = { avatarCornerRadiusInput = it },
                avatarImagePicker = runtime.avatarImagePicker,
                onAvatarPickerModeChange = runtime.onAvatarPickerModeChange,
                onFeedback = shared.onFeedback,
            )

            ThemeSettingsDisplayOptionsSection(
                showThinkingProcessInput = showThinkingProcessInput,
                onShowThinkingProcessInputChange = { showThinkingProcessInput = it },
                showStatusTagsInput = showStatusTagsInput,
                onShowStatusTagsInputChange = { showStatusTagsInput = it },
                showModelProviderInput = showModelProviderInput,
                onShowModelProviderInputChange = { showModelProviderInput = it },
                showModelNameInput = showModelNameInput,
                onShowModelNameInputChange = { showModelNameInput = it },
                showRoleNameInput = showRoleNameInput,
                onShowRoleNameInputChange = { showRoleNameInput = it },
                showUserNameInput = showUserNameInput,
                onShowUserNameInputChange = { showUserNameInput = it },
                showMessageTokenStatsInput = showMessageTokenStatsInput,
                onShowMessageTokenStatsInputChange = { showMessageTokenStatsInput = it },
                showMessageTimingStatsInput = showMessageTimingStatsInput,
                onShowMessageTimingStatsInputChange = { showMessageTimingStatsInput = it },
                showMessageTimestampInput = showMessageTimestampInput,
                onShowMessageTimestampInputChange = { showMessageTimestampInput = it },
                showInputProcessingStatusInput = showInputProcessingStatusInput,
                onShowInputProcessingStatusInputChange = { showInputProcessingStatusInput = it },
                showChatFloatingDotsAnimationInput = showChatFloatingDotsAnimationInput,
                onShowChatFloatingDotsAnimationInputChange = { showChatFloatingDotsAnimationInput = it },
                saveThemeSettingsWithCharacterCard = shared.saveThemeSettingsWithCharacterCard,
                preferencesManager = preferencesManager,
            )

            footerContent()
        }
    }

    if (showColorPicker) {
        ColorPickerDialog(
            showColorPicker = showColorPicker,
            currentColorPickerMode = currentColorPickerMode,
            primaryColorInput = MaterialTheme.colorScheme.primary.toArgb(),
            secondaryColorInput = MaterialTheme.colorScheme.secondary.toArgb(),
            appBarColorInput = MaterialTheme.colorScheme.surface.toArgb(),
            historyIconColorInput = MaterialTheme.colorScheme.onSurfaceVariant.toArgb(),
            pipIconColorInput = MaterialTheme.colorScheme.onSurfaceVariant.toArgb(),
            cursorUserBubbleColorInput = cursorUserBubbleColorInput,
            bubbleUserBubbleColorInput = bubbleUserBubbleColorInput,
            bubbleAiBubbleColorInput = bubbleAiBubbleColorInput,
            bubbleUserTextColorInput = bubbleUserTextColorInput,
            bubbleAiTextColorInput = bubbleAiTextColorInput,
            recentColors = recentColors,
            onColorSelected = { _, _, _, _, _, cursorUser, bubbleUser, bubbleAi, userText, aiText ->
                cursorUser?.let { cursorUserBubbleColorInput = it }
                bubbleUser?.let { bubbleUserBubbleColorInput = it }
                bubbleAi?.let { bubbleAiBubbleColorInput = it }
                userText?.let { bubbleUserTextColorInput = it }
                aiText?.let { bubbleAiTextColorInput = it }
                saveSelectedChatColor(
                    shared = shared,
                    currentColorPickerMode = currentColorPickerMode,
                    cursorUserBubbleColor = cursorUser,
                    bubbleUserBubbleColor = bubbleUser,
                    bubbleAiBubbleColor = bubbleAi,
                    bubbleUserTextColor = userText,
                    bubbleAiTextColor = aiText,
                )
            },
            onDismiss = { showColorPicker = false },
        )
    }
}

private fun saveSelectedChatColor(
    shared: ThemeSettingsShared,
    currentColorPickerMode: String,
    cursorUserBubbleColor: Int?,
    bubbleUserBubbleColor: Int?,
    bubbleAiBubbleColor: Int?,
    bubbleUserTextColor: Int?,
    bubbleAiTextColor: Int?,
) {
    val selectedColor = cursorUserBubbleColor ?: bubbleUserBubbleColor ?: bubbleAiBubbleColor
        ?: bubbleUserTextColor ?: bubbleAiTextColor
    selectedColor?.let { shared.scope.launch { shared.preferencesManager.addRecentColor(it) } }
    shared.saveThemeSettingsWithCharacterCard {
        when (currentColorPickerMode) {
            "cursorUserBubble" -> cursorUserBubbleColor?.let {
                shared.preferencesManager.saveThemeSettings(cursorUserBubbleColor = it)
            }
            "bubbleUserBubble" -> bubbleUserBubbleColor?.let {
                shared.preferencesManager.saveThemeSettings(bubbleUserBubbleColor = it)
            }
            "bubbleAiBubble" -> bubbleAiBubbleColor?.let {
                shared.preferencesManager.saveThemeSettings(bubbleAiBubbleColor = it)
            }
            "bubbleUserText" -> bubbleUserTextColor?.let {
                shared.preferencesManager.saveThemeSettings(bubbleUserTextColor = it)
            }
            "bubbleAiText" -> bubbleAiTextColor?.let {
                shared.preferencesManager.saveThemeSettings(bubbleAiTextColor = it)
            }
        }
    }
}
