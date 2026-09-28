package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** 只向其他应用发出显式 Intent，避免系统默认 Kiyori 时再次回到自身。 */
internal fun openFileInOtherApp(context: Context, source: Uri, name: String, mime: String?) {
    val uri = if (source.scheme == "file") FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(requireNotNull(source.path))) else source
    val base = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "application/octet-stream").apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        clipData = ClipData.newRawUri(name, uri)
    }
    val targets = context.packageManager.queryIntentActivities(base, PackageManager.MATCH_DEFAULT_ONLY)
        .filter { it.activityInfo.packageName != context.packageName }.distinctBy { it.activityInfo.packageName to it.activityInfo.name }
        .map { info -> Intent(base).setComponent(ComponentName(info.activityInfo.packageName, info.activityInfo.name)) }
    check(targets.isNotEmpty()) { "没有支持此格式的其他应用，可重新选择内置打开方式" }
    context.startActivity(if (targets.size == 1) targets.single() else Intent.createChooser(targets.first(), "选择其他应用").apply {
        putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.drop(1).toTypedArray())
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    })
}
