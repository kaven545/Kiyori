package io.legado.app.embedded

import android.content.Context
import android.content.Intent

/** 宿主平台设置入口；阅读库不复制 Kiyori 的权限事实或授权逻辑。 */
internal object ReaderHost {
    fun filesIntent(context: Context): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostFilesActivity",
    )

    fun permissionsIntent(context: Context): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostSettingsActivity",
    )
}
