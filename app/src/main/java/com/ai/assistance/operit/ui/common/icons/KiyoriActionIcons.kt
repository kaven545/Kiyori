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
    // Material 的部分 Outlined 媒体字形仍含实心三角；音乐控制明确使用描边路径。
    val musicPlay: ImageVector by lazy {
        ImageVector.Builder("KiyoriMusicPlay", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
                moveTo(7f, 4f); lineTo(20f, 12f); lineTo(7f, 20f); close()
            }
        }.build()
    }
    val musicPause: ImageVector by lazy {
        ImageVector.Builder("KiyoriMusicPause", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
                moveTo(6f, 4f); lineTo(9f, 4f); lineTo(9f, 20f); lineTo(6f, 20f); close()
                moveTo(15f, 4f); lineTo(18f, 4f); lineTo(18f, 20f); lineTo(15f, 20f); close()
            }
        }.build()
    }
    val musicNext: ImageVector by lazy { musicSkip("KiyoriMusicNext", false) }
    val musicPrevious: ImageVector by lazy { musicSkip("KiyoriMusicPrevious", true) }
    private fun musicSkip(name: String, previous: Boolean) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        fun x(value: Float) = if (previous) 24f - value else value
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
            moveTo(x(5f), 5f); lineTo(x(16f), 12f); lineTo(x(5f), 19f); close()
            moveTo(x(19f), 5f); lineTo(x(19f), 19f)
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
