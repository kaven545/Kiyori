package com.kiyori.design.theme

import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.atomic.AtomicLong

/**
 * 中立、版本化、轻量的跨进程全局外观协议（主进程 → `:reader` / `:webtoapp` / `:nightmare` 等隔离进程）。
 *
 * 约束：
 * 1. 仅携带原生轻量键值（布尔/整型/浮点/短字符串），绝不在 Bundle 中传递大图、字体字节或任意外部路径；
 * 2. 兼容既有 `kiyori.appearance.*` 键，同时新增配色、主题包 ID、材质、圆角缩放、动效与语言；
 * 3. 单调递增 [revision] 防止晚到的旧 Intent 覆盖更新后的已生效外观；
 * 4. 变更时通过仅限本包名的内部广播 [ACTION_APPEARANCE_CHANGED] 通知已打开的隔离窗口实时刷新，
 *    隔离进程不反向创建第二个宿主 DataStore 或覆写主配置。
 */
data class KiyoriCrossProcessAppearanceSnapshot(
    val revision: Long = 0L,
    val useSystemTheme: Boolean = false,
    val darkTheme: Boolean = false,
    val useCustomFont: Boolean = false,
    val fontType: String = "system",
    val systemFontName: String = "default",
    val customFontPath: String? = null,
    val fontScale: Float = 1.0f,
    val statusBarHidden: Boolean = false,
    val languageCode: String = "auto",
    val accentSource: String = KiyoriAccentSource.PRESET.wireName,
    val accentPresetId: String = KiyoriAppAccent.ID_MIST,
    val customAccentArgb: Int = 0xFF256DB0.toInt(),
    val wallpaperAccentArgb: Int = 0,
    val activeThemePackId: String? = null,
    val surfacePreset: String = KiyoriThemeSurfacePreset.GLASS.wireName,
    val cornerScale: Float = 1.0f,
    val reduceTransparency: Boolean = false,
    val reduceMotion: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val featureIconStyle: String = KiyoriFeatureIconStyle.SOFT_TINTED.wireName,
    val tableTintMode: String = KiyoriTableTintMode.FOLLOW.wireName,
    val dynamicMediaAccent: String = KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT.wireName,
    val compactDensity: Boolean = false,
) {
    fun toGlobalAppearanceConfig(): KiyoriGlobalAppearanceConfig =
        KiyoriGlobalAppearanceConfig(
            useSystemTheme = useSystemTheme,
            darkTheme = darkTheme,
            accentSource = KiyoriAccentSource.parse(accentSource),
            accentPresetId = accentPresetId,
            customAccentArgb = customAccentArgb,
            wallpaperAccentArgb = wallpaperAccentArgb.takeIf { it != 0 },
            activeThemePackId = activeThemePackId,
            surfacePreset = KiyoriThemeSurfacePreset.parseOrNull(surfacePreset) ?: KiyoriThemeSurfacePreset.GLASS,
            cornerScale = cornerScale.coerceIn(0f, 1.6f),
            reduceTransparency = reduceTransparency,
            reduceMotion = reduceMotion,
            hapticsEnabled = hapticsEnabled,
            featureIconStyle = KiyoriFeatureIconStyle.parse(featureIconStyle),
            tableTintMode = KiyoriTableTintMode.parse(tableTintMode),
            dynamicMediaAccent = KiyoriDynamicMediaAccentPolicy.parse(dynamicMediaAccent),
            compactDensity = compactDensity,
            revision = revision,
        )

    fun toBundle(): Bundle = Bundle().apply {
        putInt(EXTRA_PROTOCOL_VERSION, PROTOCOL_VERSION)
        putLong(EXTRA_REVISION, revision)
        putBoolean(EXTRA_SYSTEM, useSystemTheme)
        putBoolean(EXTRA_DARK, darkTheme)
        putBoolean(EXTRA_CUSTOM_FONT, useCustomFont)
        putString(EXTRA_FONT_TYPE, fontType)
        putString(EXTRA_SYSTEM_FONT, systemFontName)
        putString(EXTRA_FONT_PATH, customFontPath)
        putFloat(EXTRA_FONT_SCALE, fontScale)
        putBoolean(EXTRA_HIDE_STATUS, statusBarHidden)
        putString(EXTRA_LANGUAGE, languageCode)
        putString(EXTRA_ACCENT_SOURCE, accentSource)
        putString(EXTRA_ACCENT_PRESET, accentPresetId)
        putInt(EXTRA_CUSTOM_ACCENT_ARGB, customAccentArgb)
        putInt(EXTRA_WALLPAPER_ACCENT_ARGB, wallpaperAccentArgb)
        putString(EXTRA_THEME_PACK_ID, activeThemePackId)
        putString(EXTRA_SURFACE_PRESET, surfacePreset)
        putFloat(EXTRA_CORNER_SCALE, cornerScale)
        putBoolean(EXTRA_REDUCE_TRANSPARENCY, reduceTransparency)
        putBoolean(EXTRA_REDUCE_MOTION, reduceMotion)
        putBoolean(EXTRA_HAPTICS_ENABLED, hapticsEnabled)
        putString(EXTRA_FEATURE_ICON_STYLE, featureIconStyle)
        putString(EXTRA_TABLE_TINT_MODE, tableTintMode)
        putString(EXTRA_DYNAMIC_MEDIA_ACCENT, dynamicMediaAccent)
        putBoolean(EXTRA_COMPACT_DENSITY, compactDensity)
    }

    companion object {
        const val PROTOCOL_VERSION: Int = 1
        const val ACTION_APPEARANCE_CHANGED: String = "com.kiyori.action.APPEARANCE_CHANGED"

        const val EXTRA_PROTOCOL_VERSION = "kiyori.appearance.protocolVersion"
        const val EXTRA_REVISION = "kiyori.appearance.revision"
        const val EXTRA_SYSTEM = "kiyori.appearance.system"
        const val EXTRA_DARK = "kiyori.appearance.dark"
        const val EXTRA_CUSTOM_FONT = "kiyori.appearance.custom"
        const val EXTRA_FONT_TYPE = "kiyori.appearance.fontType"
        const val EXTRA_SYSTEM_FONT = "kiyori.appearance.systemFont"
        const val EXTRA_FONT_PATH = "kiyori.appearance.fontPath"
        const val EXTRA_FONT_SCALE = "kiyori.appearance.scale"
        const val EXTRA_HIDE_STATUS = "kiyori.appearance.hideStatus"
        const val EXTRA_LANGUAGE = "kiyori.appearance.language"
        const val EXTRA_ACCENT_SOURCE = "kiyori.appearance.accentSource"
        const val EXTRA_ACCENT_PRESET = "kiyori.appearance.accentPreset"
        const val EXTRA_CUSTOM_ACCENT_ARGB = "kiyori.appearance.customAccentArgb"
        const val EXTRA_WALLPAPER_ACCENT_ARGB = "kiyori.appearance.wallpaperAccentArgb"
        const val EXTRA_THEME_PACK_ID = "kiyori.appearance.themePackId"
        const val EXTRA_SURFACE_PRESET = "kiyori.appearance.surfacePreset"
        const val EXTRA_CORNER_SCALE = "kiyori.appearance.cornerScale"
        const val EXTRA_REDUCE_TRANSPARENCY = "kiyori.appearance.reduceTransparency"
        const val EXTRA_REDUCE_MOTION = "kiyori.appearance.reduceMotion"
        const val EXTRA_HAPTICS_ENABLED = "kiyori.appearance.hapticsEnabled"
        const val EXTRA_FEATURE_ICON_STYLE = "kiyori.appearance.featureIconStyle"
        const val EXTRA_TABLE_TINT_MODE = "kiyori.appearance.tableTintMode"
        const val EXTRA_DYNAMIC_MEDIA_ACCENT = "kiyori.appearance.dynamicMediaAccent"
        const val EXTRA_COMPACT_DENSITY = "kiyori.appearance.compactDensity"

        fun fromIntent(intent: Intent?): KiyoriCrossProcessAppearanceSnapshot? {
            if (intent == null) return null
            if (!intent.hasExtra(EXTRA_SYSTEM) && !intent.hasExtra(EXTRA_DARK) && !intent.hasExtra(EXTRA_REVISION)) {
                return null
            }
            return fromBundle(intent.extras)
        }

        fun fromBundle(bundle: Bundle?): KiyoriCrossProcessAppearanceSnapshot? {
            if (bundle == null) return null
            if (!bundle.containsKey(EXTRA_SYSTEM) && !bundle.containsKey(EXTRA_DARK) && !bundle.containsKey(EXTRA_REVISION)) {
                return null
            }
            return KiyoriCrossProcessAppearanceSnapshot(
                revision = bundle.getLong(EXTRA_REVISION, 0L),
                useSystemTheme = bundle.getBoolean(EXTRA_SYSTEM, false),
                darkTheme = bundle.getBoolean(EXTRA_DARK, false),
                useCustomFont = bundle.getBoolean(EXTRA_CUSTOM_FONT, false),
                fontType = bundle.getString(EXTRA_FONT_TYPE) ?: "system",
                systemFontName = bundle.getString(EXTRA_SYSTEM_FONT) ?: "default",
                customFontPath = bundle.getString(EXTRA_FONT_PATH),
                fontScale = bundle.getFloat(EXTRA_FONT_SCALE, 1.0f).coerceIn(0.75f, 2.0f),
                statusBarHidden = bundle.getBoolean(EXTRA_HIDE_STATUS, false),
                languageCode = bundle.getString(EXTRA_LANGUAGE) ?: "auto",
                accentSource = bundle.getString(EXTRA_ACCENT_SOURCE) ?: KiyoriAccentSource.PRESET.wireName,
                accentPresetId = bundle.getString(EXTRA_ACCENT_PRESET) ?: KiyoriAppAccent.ID_MIST,
                customAccentArgb = bundle.getInt(EXTRA_CUSTOM_ACCENT_ARGB, 0xFF256DB0.toInt()),
                wallpaperAccentArgb = bundle.getInt(EXTRA_WALLPAPER_ACCENT_ARGB, 0),
                activeThemePackId = bundle.getString(EXTRA_THEME_PACK_ID),
                surfacePreset = bundle.getString(EXTRA_SURFACE_PRESET) ?: KiyoriThemeSurfacePreset.GLASS.wireName,
                cornerScale = bundle.getFloat(EXTRA_CORNER_SCALE, 1.0f).coerceIn(0f, 1.6f),
                reduceTransparency = bundle.getBoolean(EXTRA_REDUCE_TRANSPARENCY, false),
                reduceMotion = bundle.getBoolean(EXTRA_REDUCE_MOTION, false),
                hapticsEnabled = bundle.getBoolean(EXTRA_HAPTICS_ENABLED, true),
                featureIconStyle = bundle.getString(EXTRA_FEATURE_ICON_STYLE)
                    ?: KiyoriFeatureIconStyle.SOFT_TINTED.wireName,
                tableTintMode = bundle.getString(EXTRA_TABLE_TINT_MODE) ?: KiyoriTableTintMode.FOLLOW.wireName,
                dynamicMediaAccent = bundle.getString(EXTRA_DYNAMIC_MEDIA_ACCENT)
                    ?: KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT.wireName,
                compactDensity = bundle.getBoolean(EXTRA_COMPACT_DENSITY, false),
            )
        }
    }
}

/**
 * 跨进程外观发布与代际防倒退总线（主进程写入，隔离进程只读接收）。
 */
object KiyoriCrossProcessAppearance {
    private val sequence = AtomicLong(1L)

    @Volatile
    private var latestSnapshot: KiyoriCrossProcessAppearanceSnapshot = KiyoriCrossProcessAppearanceSnapshot()

    @Volatile
    private var lastBroadcastFingerprint: String? = null

    fun currentSnapshot(): KiyoriCrossProcessAppearanceSnapshot = latestSnapshot

    fun publish(
        context: Context?,
        snapshot: KiyoriCrossProcessAppearanceSnapshot,
    ) {
        val effectiveRevision = maxOf(snapshot.revision, sequence.incrementAndGet())
        val stamped = snapshot.copy(revision = effectiveRevision)
        latestSnapshot = stamped
        val fingerprint = stamped.copy(revision = 0L).toString()
        if (context != null && fingerprint != lastBroadcastFingerprint) {
            lastBroadcastFingerprint = fingerprint
            runCatching {
                val broadcast = Intent(KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED).apply {
                    setPackage(context.packageName)
                    putExtras(stamped.toBundle())
                }
                context.applicationContext.sendBroadcast(broadcast)
            }
        }
    }

    fun applyTo(intent: Intent) {
        intent.putExtras(latestSnapshot.toBundle())
    }

    /** 隔离进程判断新收到的快照是否允许覆盖当前快照（拒绝晚到旧 revision）。 */
    fun shouldAcceptRevision(currentRevision: Long?, incomingRevision: Long): Boolean {
        if (currentRevision == null) return true
        if (incomingRevision == 0L && currentRevision == 0L) return true
        return incomingRevision >= currentRevision
    }

    internal fun resetForTest() {
        sequence.set(1L)
        latestSnapshot = KiyoriCrossProcessAppearanceSnapshot()
        lastBroadcastFingerprint = null
    }
}
