package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kiyori.data.preferences.DisplayPreferencesManager
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 可在小窗中启动的桌面应用条目（供顶栏控制中心与小窗内嵌快捷启动页共用）。
 */
data class LaunchableAppEntry(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val isRecent: Boolean = false,
)

/**
 * AI 控屏小窗应用目录与图标缓存：
 * - 扫描全部 `ACTION_MAIN + CATEGORY_LAUNCHER` 桌面可启动应用（包含系统计算器、笔记、时钟、设置等）；
 * - 按「最近小窗使用 > 高频日常应用 > 名称排序」智能排列，支持即时关键字搜索；
 * - 使用 LruCache 缓存真实 App 图标的 ImageBitmap，滑动宫格流畅不卡顿。
 */
object VirtualDisplayAppCatalog {

    private val POPULAR_KEYWORDS = listOf(
        "计算器", "笔记", "备忘录", "时钟", "闹钟", "日历", "设置", "浏览器",
        "微信", "qq", "小红书", "抖音", "哔哩哔哩", "bilibili", "淘宝", "京东",
        "美团", "支付宝", "高德", "地图", "图库", "相册", "音乐", "邮件", "文件",
    )

    private val iconCache = LruCache<String, ImageBitmap>(96)

    @Volatile
    private var cachedRawApps: List<LaunchableAppEntry>? = null

    suspend fun loadLaunchableApps(
        context: Context,
        forceRefresh: Boolean = false,
    ): List<LaunchableAppEntry> = withContext(Dispatchers.IO) {
        val recentList = runCatching {
            DisplayPreferencesManager.getInstance(context).getSmallWindowRecentApps()
        }.getOrDefault(emptyList())
        val recentRank = recentList.withIndex().associate { (idx, pkg) -> pkg to idx }

        val raw = if (!forceRefresh && cachedRawApps != null) {
            cachedRawApps!!
        } else {
            val pm = context.packageManager
            val selfPkg = context.packageName
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = runCatching {
                pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            }.getOrElse {
                runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
            }
            val seen = LinkedHashMap<String, LaunchableAppEntry>()
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName?.trim().orEmpty()
                if (pkg.isEmpty() || pkg == selfPkg || seen.containsKey(pkg)) continue
                val appInfo = info.activityInfo?.applicationInfo
                val label = runCatching {
                    info.loadLabel(pm)?.toString()?.trim().orEmpty()
                }.getOrDefault("").ifEmpty {
                    runCatching {
                        if (appInfo != null) pm.getApplicationLabel(appInfo).toString().trim() else pkg
                    }.getOrDefault(pkg)
                }
                val isSystem = appInfo != null &&
                    ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
                seen[pkg] = LaunchableAppEntry(
                    packageName = pkg,
                    label = label.ifBlank { pkg },
                    isSystemApp = isSystem,
                )
            }
            seen.values.toList().also { cachedRawApps = it }
        }

        sortAppsForLauncher(raw, recentRank)
    }

    internal fun sortAppsForLauncher(
        apps: List<LaunchableAppEntry>,
        recentRank: Map<String, Int>,
    ): List<LaunchableAppEntry> {
        return apps
            .map { app -> app.copy(isRecent = recentRank.containsKey(app.packageName)) }
            .sortedWith(
                compareBy<LaunchableAppEntry>(
                    { recentRank[it.packageName] ?: Int.MAX_VALUE },
                    { popularRank(it.label, it.packageName) },
                    { if (it.isSystemApp) 1 else 0 },
                    { it.label.lowercase(Locale.ROOT) },
                ),
            )
    }

    private fun popularRank(label: String, pkg: String): Int {
        val hay = "${label.lowercase(Locale.ROOT)} ${pkg.lowercase(Locale.ROOT)}"
        val idx = POPULAR_KEYWORDS.indexOfFirst { kw -> hay.contains(kw) }
        return if (idx >= 0) idx else Int.MAX_VALUE
    }

    fun filterApps(apps: List<LaunchableAppEntry>, query: String): List<LaunchableAppEntry> {
        val trimmed = query.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return apps
        return apps.filter { app ->
            app.label.lowercase(Locale.ROOT).contains(trimmed) ||
                app.packageName.lowercase(Locale.ROOT).contains(trimmed)
        }
    }

    fun loadAppIconBitmap(
        context: Context,
        packageName: String?,
        sizePx: Int = 96,
    ): ImageBitmap? {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cacheKey = "$pkg@$sizePx"
        iconCache.get(cacheKey)?.let { return it }
        val rendered = runCatching {
            val drawable = context.packageManager.getApplicationIcon(pkg)
            drawableToImageBitmap(drawable, sizePx)
        }.getOrNull() ?: return null
        iconCache.put(cacheKey, rendered)
        return rendered
    }

    private fun drawableToImageBitmap(drawable: Drawable, sizePx: Int): ImageBitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            val bmp = drawable.bitmap
            if (bmp.width <= sizePx * 2 && bmp.height <= sizePx * 2) {
                return bmp.asImageBitmap()
            }
        }
        val target = sizePx.coerceIn(32, 160)
        val bitmap = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, target, target)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }
}
