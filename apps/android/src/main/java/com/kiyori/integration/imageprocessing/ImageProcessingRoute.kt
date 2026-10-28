package com.kiyori.integration.imageprocessing

import androidx.compose.runtime.Composable
import com.kiyori.feature.toolbox.screens.imageprocessing.ImageTool
import com.kiyori.feature.toolbox.screens.imageprocessing.ImageWorkbenchScreen

/** 壳仅装配路由，任务与会话始终留在图片处理领域。 */
@Composable fun ImageStitchRoute() { ImageWorkbenchScreen(ImageTool.STITCH) }
@Composable fun ImageShrinkRoute() { ImageWorkbenchScreen(ImageTool.COMPRESS) }
@Composable fun ImageEnlargeRoute() { ImageWorkbenchScreen(ImageTool.UPSCALE) }
