package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Environment

/** 只观察系统授权，不发起请求；从权限设置返回时不能复用授权范围已经变化的索引。 */
fun fileManagerCategoryAccessKey(context: Context): String = buildString {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) append(Environment.isExternalStorageManager())
    append(':').append(context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        append(':').append(context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES))
        append(':').append(context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO))
        append(':').append(context.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO))
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        append(':').append(context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
    }
}
