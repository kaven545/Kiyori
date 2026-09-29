package com.ai.assistance.operit.ui.common.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 内置动作共用字形目录。尺寸、状态、点击与布局仍由消费组件持有。 */
internal object KiyoriActionIcons {
    val desktopLyricOn by lazy { desktopLyricIcon(false) }
    val desktopLyricOff by lazy { desktopLyricIcon(true) }

    private fun desktopLyricIcon(off: Boolean) = ImageVector.Builder("KiyoriLrc${if (off) "Off" else "On"}", 24.dp, 24.dp, 24f, 24f).apply {
        // L/R/C 与 Material 24 单位图标使用相近笔画，避免字体随系统字重或缩放漂移。
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
            moveTo(2f, 8f); lineTo(2f, 16f); lineTo(6f, 16f)
            moveTo(9f, 16f); lineTo(9f, 8f); lineTo(11.5f, 8f)
            curveTo(15f, 8f, 15f, 12f, 11.5f, 12f); lineTo(9f, 12f)
            moveTo(11.5f, 12f); lineTo(14f, 16f)
            moveTo(22f, 9f); curveTo(16f, 5f, 16f, 19f, 22f, 15f)
            if (off) { moveTo(3f, 3f); lineTo(21f, 21f) }
        }
    }.build()

    // 单颗内凹四角星表达 AI；保持 24 单位视口，消费组件仍持有颜色和尺寸。
    val aiAssistant: ImageVector by lazy {
        ImageVector.Builder("KiyoriAiSparkle", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                curveTo(13.3f, 8.7f, 15.3f, 10.7f, 22f, 12f)
                curveTo(15.3f, 13.3f, 13.3f, 15.3f, 12f, 22f)
                curveTo(10.7f, 15.3f, 8.7f, 13.3f, 2f, 12f)
                curveTo(8.7f, 10.7f, 10.7f, 8.7f, 12f, 2f)
                close()
            }
        }.build()
    }
    val addBookmark get() = Icons.Outlined.BookmarkAdd
    val bookmarked get() = Icons.Outlined.BookmarkAdded
    val bookmarks get() = Icons.Outlined.Bookmarks
    val history get() = Icons.Outlined.History
    val download get() = Icons.Outlined.Download
    val extensions get() = Icons.Outlined.Extension
    val userAgent get() = Icons.Outlined.Badge
    val mediaDiscovery get() = Icons.Outlined.Radar
    val networkLog get() = Icons.Outlined.NetworkCheck
    val diagnostics get() = Icons.Outlined.BugReport
    /** 浏览器抽屉专用手提箱，和软件底栏的应用工具箱图形保持区分。 */
    val toolbox get() = Icons.Outlined.BusinessCenter
    val incognito get() = Icons.Outlined.PrivacyTip
    val reader get() = Icons.AutoMirrored.Outlined.MenuBook
    val source get() = Icons.Outlined.Code
    val adMarking get() = Icons.Outlined.Block
    /** 网站级配置使用网页资源图形，避免与筛选、调节等页面动作复用 Tune。 */
    val siteSettings get() = Icons.Outlined.WebAsset
    val update get() = Icons.Outlined.SystemUpdate
    val information get() = Icons.Outlined.Info
    val search get() = Icons.Outlined.Search
    val clean get() = Icons.Outlined.DeleteSweep
    val backup get() = Icons.Outlined.Backup
    val exit get() = Icons.AutoMirrored.Outlined.ExitToApp
}
