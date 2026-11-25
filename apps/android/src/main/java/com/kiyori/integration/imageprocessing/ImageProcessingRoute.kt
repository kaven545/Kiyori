package com.kiyori.integration.imageprocessing

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import com.kiyori.data.imageprocessing.EditorToolCategory
import com.kiyori.feature.toolbox.screens.imageprocessing.ImageEditorActivity
import com.kiyori.feature.toolbox.screens.imageprocessing.ImageEditorScreen

/** 壳仅装配路由，全部入口（工具箱、旧三工具兼容路由与内置图库）共享同一图片编辑 owner。 */
@Composable
fun ImageEditorRoute(onBack: () -> Unit = {}) {
    ImageEditorScreen(initialTool = null, onBack = onBack)
}

@Composable
fun ImageStitchRoute(onBack: () -> Unit = {}) {
    ImageEditorScreen(initialTool = EditorToolCategory.COLLAGE, onBack = onBack)
}

@Composable
fun ImageShrinkRoute(onBack: () -> Unit = {}) {
    ImageEditorScreen(initialTool = EditorToolCategory.RESIZE, onBack = onBack)
}

@Composable
fun ImageEnlargeRoute(onBack: () -> Unit = {}) {
    ImageEditorScreen(initialTool = EditorToolCategory.UPSCALE, onBack = onBack)
}

/** 内置图库与文件管理进入统一图片编辑器，结束后自然返回原图库位置与队列。 */
fun launchGalleryImageEditor(
    context: Context,
    uri: Uri,
    internalFilePath: String?,
    displayName: String?,
) {
    context.startActivity(
        ImageEditorActivity.createGalleryEditIntent(
            context = context,
            uri = uri,
            internalFilePath = internalFilePath,
            displayName = displayName,
        ),
    )
}
