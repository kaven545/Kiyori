package com.kiyori.design.theme

import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * 中立、版本化、轻量的跨进程全局外观协议（主进程 → `:reader` / `:webtoapp` / `:nightmare` 等隔离进程）。
 *
 * 约束：
 * 1. 仅携带原生轻量键值（布尔/整型/浮点/短字符串），绝不在 Bundle 中传递大图、字体字节或任意外部路径；
 * 2. 兼容既有 `kiyori.appearance.*` 键，同时新增配色、主题包 ID/指纹、自定义字体指纹、材质、圆角缩放、动效与语言；
 * 3. 单调递增 [revision]（并持久化跨重启基线）防止晚到的旧 Intent 或主进程重启覆盖更新后的已生效外观；
 * 4. 变更时先比对内容指纹（含 [themePackFingerprint] 与 [customFontFingerprint]）再递增 revision 并广播，
 *    避免无关重组空耗序列号，同时确保同 ID 主题包/自定义字体替换可被隔离进程即时感知；
 * 5. 隔离进程只读接收，不反向创建第二个宿主 DataStore 或覆写主配置。
 */
data class KiyoriCrossProcessAppearanceSnapshot(
    val revision: Long = 0L,
    val useSystemTheme: Boolean = false,
    val darkTheme: Boolean = false,
    val amoledPureBlack: Boolean = false,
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
    val featureIconColorMode: String = KiyoriFeatureIconColorMode.SEMANTIC_MULTI.wireName,
    val topBarIconTintMode: String = KiyoriTopBarIconTintMode.THEME_TINTED.wireName,
    val liquidGlassEnabled: Boolean = true,
    val liquidGlassPresetId: String = KiyoriLiquidGlassConfig.PRESET_MIST_FROST,
    val liquidGlassOpacityPercent: Int = 42,
    val liquidGlassBlurDp: Float = 18f,
    val liquidGlassRefractionHeightDp: Float = 16f,
    val liquidGlassRefractionAmountDp: Float = 20f,
    val liquidGlassDepthEffect: Boolean = true,
    val liquidGlassChromaticAberration: Boolean = true,
    val liquidGlassReduceInPowerSave: Boolean = true,
    val tableTintMode: String = KiyoriTableTintMode.FOLLOW.wireName,
    val dynamicMediaAccent: String = KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT.wireName,
    val compactDensity: Boolean = false,
    val themePackFingerprint: String? = null,
    val customFontFingerprint: String? = null,
) {
    /** 计算覆盖全部外观与资源指纹字段（不含 [revision]）的确定性内容哈希。 */
    fun contentFingerprint(): String {
        val payload = buildString(256) {
            append(useSystemTheme).append('|')
            append(darkTheme).append('|')
            append(amoledPureBlack).append('|')
            append(useCustomFont).append('|')
            append(fontType).append('|')
            append(systemFontName).append('|')
            append(customFontPath.orEmpty()).append('|')
            append(fontScale.toBits()).append('|')
            append(statusBarHidden).append('|')
            append(languageCode).append('|')
            append(accentSource).append('|')
            append(accentPresetId).append('|')
            append(customAccentArgb).append('|')
            append(wallpaperAccentArgb).append('|')
            append(activeThemePackId.orEmpty()).append('|')
            append(surfacePreset).append('|')
            append(cornerScale.toBits()).append('|')
            append(reduceTransparency).append('|')
            append(reduceMotion).append('|')
            append(hapticsEnabled).append('|')
            append(featureIconStyle).append('|')
            append(featureIconColorMode).append('|')
            append(topBarIconTintMode).append('|')
            append(liquidGlassEnabled).append('|')
            append(liquidGlassPresetId).append('|')
            append(liquidGlassOpacityPercent).append('|')
            append(liquidGlassBlurDp.toBits()).append('|')
            append(liquidGlassRefractionHeightDp.toBits()).append('|')
            append(liquidGlassRefractionAmountDp.toBits()).append('|')
            append(liquidGlassDepthEffect).append('|')
            append(liquidGlassChromaticAberration).append('|')
            append(liquidGlassReduceInPowerSave).append('|')
            append(tableTintMode).append('|')
            append(dynamicMediaAccent).append('|')
            append(compactDensity).append('|')
            append(themePackFingerprint.orEmpty()).append('|')
            append(customFontFingerprint.orEmpty())
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun toGlobalAppearanceConfig(): KiyoriGlobalAppearanceConfig =
        KiyoriGlobalAppearanceConfig(
            useSystemTheme = useSystemTheme,
            darkTheme = darkTheme,
            amoledPureBlack = amoledPureBlack,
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
            featureIconColorMode = KiyoriFeatureIconColorMode.parse(featureIconColorMode),
            topBarIconTintMode = KiyoriTopBarIconTintMode.parse(topBarIconTintMode),
            liquidGlass = KiyoriLiquidGlassConfig(
                enabled = liquidGlassEnabled,
                presetId = liquidGlassPresetId,
                opacityPercent = liquidGlassOpacityPercent,
                blurDp = liquidGlassBlurDp,
                refractionHeightDp = liquidGlassRefractionHeightDp,
                refractionAmountDp = liquidGlassRefractionAmountDp,
                depthEffect = liquidGlassDepthEffect,
                chromaticAberration = liquidGlassChromaticAberration,
                reduceInPowerSave = liquidGlassReduceInPowerSave,
            ).normalized(),
            tableTintMode = KiyoriTableTintMode.parse(tableTintMode),
            dynamicMediaAccent = KiyoriDynamicMediaAccentPolicy.parse(dynamicMediaAccent),
            compactDensity = compactDensity,
            revision = revision,
        )

    fun toIntent(action: String = ACTION_APPEARANCE_CHANGED): Intent =
        Intent(action).putExtras(toBundle())

    fun toBundle(): Bundle = Bundle().apply {
        putInt(EXTRA_PROTOCOL_VERSION, PROTOCOL_VERSION)
        putLong(EXTRA_REVISION, revision)
        putBoolean(EXTRA_SYSTEM, useSystemTheme)
        putBoolean(EXTRA_DARK, darkTheme)
        putBoolean(EXTRA_AMOLED_PURE_BLACK, amoledPureBlack)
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
        putString(EXTRA_FEATURE_ICON_COLOR_MODE, featureIconColorMode)
        putString(EXTRA_TOP_BAR_ICON_TINT_MODE, topBarIconTintMode)
        putBoolean(EXTRA_LIQUID_GLASS_ENABLED, liquidGlassEnabled)
        putString(EXTRA_LIQUID_GLASS_PRESET_ID, liquidGlassPresetId)
        putInt(EXTRA_LIQUID_GLASS_OPACITY, liquidGlassOpacityPercent)
        putFloat(EXTRA_LIQUID_GLASS_BLUR, liquidGlassBlurDp)
        putFloat(EXTRA_LIQUID_GLASS_REFRACTION_HEIGHT, liquidGlassRefractionHeightDp)
        putFloat(EXTRA_LIQUID_GLASS_REFRACTION_AMOUNT, liquidGlassRefractionAmountDp)
        putBoolean(EXTRA_LIQUID_GLASS_DEPTH, liquidGlassDepthEffect)
        putBoolean(EXTRA_LIQUID_GLASS_DISPERSION, liquidGlassChromaticAberration)
        putBoolean(EXTRA_LIQUID_GLASS_POWER_SAVE, liquidGlassReduceInPowerSave)
        putString(EXTRA_TABLE_TINT_MODE, tableTintMode)
        putString(EXTRA_DYNAMIC_MEDIA_ACCENT, dynamicMediaAccent)
        putBoolean(EXTRA_COMPACT_DENSITY, compactDensity)
        putString(EXTRA_THEME_PACK_FINGERPRINT, themePackFingerprint)
        putString(EXTRA_CUSTOM_FONT_FINGERPRINT, customFontFingerprint)
    }

    companion object {
        const val PROTOCOL_VERSION: Int = 1
        const val ACTION_APPEARANCE_CHANGED: String = "com.kiyori.action.APPEARANCE_CHANGED"

        const val EXTRA_PROTOCOL_VERSION = "kiyori.appearance.protocolVersion"
        const val EXTRA_REVISION = "kiyori.appearance.revision"
        const val EXTRA_SYSTEM = "kiyori.appearance.system"
        const val EXTRA_DARK = "kiyori.appearance.dark"
        const val EXTRA_AMOLED_PURE_BLACK = "kiyori.appearance.amoledPureBlack"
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
        const val EXTRA_FEATURE_ICON_COLOR_MODE = "kiyori.appearance.featureIconColorMode"
        const val EXTRA_TOP_BAR_ICON_TINT_MODE = "kiyori.appearance.topBarIconTintMode"
        const val EXTRA_LIQUID_GLASS_ENABLED = "kiyori.appearance.liquidGlassEnabled"
        const val EXTRA_LIQUID_GLASS_PRESET_ID = "kiyori.appearance.liquidGlassPresetId"
        const val EXTRA_LIQUID_GLASS_OPACITY = "kiyori.appearance.liquidGlassOpacity"
        const val EXTRA_LIQUID_GLASS_BLUR = "kiyori.appearance.liquidGlassBlur"
        const val EXTRA_LIQUID_GLASS_REFRACTION_HEIGHT = "kiyori.appearance.liquidGlassRefractionHeight"
        const val EXTRA_LIQUID_GLASS_REFRACTION_AMOUNT = "kiyori.appearance.liquidGlassRefractionAmount"
        const val EXTRA_LIQUID_GLASS_DEPTH = "kiyori.appearance.liquidGlassDepth"
        const val EXTRA_LIQUID_GLASS_DISPERSION = "kiyori.appearance.liquidGlassDispersion"
        const val EXTRA_LIQUID_GLASS_POWER_SAVE = "kiyori.appearance.liquidGlassPowerSave"
        const val EXTRA_TABLE_TINT_MODE = "kiyori.appearance.tableTintMode"
        const val EXTRA_DYNAMIC_MEDIA_ACCENT = "kiyori.appearance.dynamicMediaAccent"
        const val EXTRA_COMPACT_DENSITY = "kiyori.appearance.compactDensity"
        const val EXTRA_THEME_PACK_FINGERPRINT = "kiyori.appearance.themePackFingerprint"
        const val EXTRA_CUSTOM_FONT_FINGERPRINT = "kiyori.appearance.customFontFingerprint"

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
                amoledPureBlack = bundle.getBoolean(EXTRA_AMOLED_PURE_BLACK, false),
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
                featureIconColorMode = bundle.getString(EXTRA_FEATURE_ICON_COLOR_MODE)
                    ?: KiyoriFeatureIconColorMode.SEMANTIC_MULTI.wireName,
                topBarIconTintMode = bundle.getString(EXTRA_TOP_BAR_ICON_TINT_MODE)
                    ?: KiyoriTopBarIconTintMode.THEME_TINTED.wireName,
                liquidGlassEnabled = bundle.getBoolean(EXTRA_LIQUID_GLASS_ENABLED, true),
                liquidGlassPresetId = bundle.getString(EXTRA_LIQUID_GLASS_PRESET_ID)
                    ?: KiyoriLiquidGlassConfig.PRESET_MIST_FROST,
                liquidGlassOpacityPercent = bundle.getInt(EXTRA_LIQUID_GLASS_OPACITY, 42).coerceIn(0, 70),
                liquidGlassBlurDp = bundle.getFloat(EXTRA_LIQUID_GLASS_BLUR, 18f).coerceIn(0f, 24f),
                liquidGlassRefractionHeightDp = bundle.getFloat(EXTRA_LIQUID_GLASS_REFRACTION_HEIGHT, 16f).coerceIn(0f, 32f),
                liquidGlassRefractionAmountDp = bundle.getFloat(EXTRA_LIQUID_GLASS_REFRACTION_AMOUNT, 20f).coerceIn(0f, 48f),
                liquidGlassDepthEffect = bundle.getBoolean(EXTRA_LIQUID_GLASS_DEPTH, true),
                liquidGlassChromaticAberration = bundle.getBoolean(EXTRA_LIQUID_GLASS_DISPERSION, true),
                liquidGlassReduceInPowerSave = bundle.getBoolean(EXTRA_LIQUID_GLASS_POWER_SAVE, true),
                tableTintMode = bundle.getString(EXTRA_TABLE_TINT_MODE) ?: KiyoriTableTintMode.FOLLOW.wireName,
                dynamicMediaAccent = bundle.getString(EXTRA_DYNAMIC_MEDIA_ACCENT)
                    ?: KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT.wireName,
                compactDensity = bundle.getBoolean(EXTRA_COMPACT_DENSITY, false),
                themePackFingerprint = bundle.getString(EXTRA_THEME_PACK_FINGERPRINT),
                customFontFingerprint = bundle.getString(EXTRA_CUSTOM_FONT_FINGERPRINT),
            )
        }
    }
}

/**
 * 跨进程外观发布与代际防倒退总线（主进程写入，隔离进程只读接收）。
 */
object KiyoriCrossProcessAppearance {
    private const val STATE_FILE_NAME = "kiyori_cross_process_appearance_sync.state"

    private val publishLock = Any()
    private val sequence = AtomicLong(0L)

    @Volatile
    private var latestSnapshot: KiyoriCrossProcessAppearanceSnapshot = KiyoriCrossProcessAppearanceSnapshot()

    @Volatile
    private var lastContentFingerprint: String? = null

    @Volatile
    private var hydratedFromDisk: Boolean = false

    /** 仅用于测试捕获真实触发广播的快照，不依赖 Android Context。 */
    internal var broadcastSinkForTest: ((KiyoriCrossProcessAppearanceSnapshot) -> Unit)? = null

    fun currentSnapshot(): KiyoriCrossProcessAppearanceSnapshot = latestSnapshot

    private fun stateFile(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, STATE_FILE_NAME)

    fun publish(
        context: Context?,
        snapshot: KiyoriCrossProcessAppearanceSnapshot,
    ) {
        val toBroadcast: KiyoriCrossProcessAppearanceSnapshot? = synchronized(publishLock) {
            if (context != null && !hydratedFromDisk) {
                runCatching {
                    val file = stateFile(context)
                    if (file.isFile) {
                        val lines = file.readLines(Charsets.UTF_8)
                        val persistedRevision = lines.getOrNull(0)?.trim()?.toLongOrNull() ?: 0L
                        val persistedHash = lines.getOrNull(1)?.takeIf { it.isNotBlank() }
                        if (persistedRevision > sequence.get()) {
                            sequence.set(persistedRevision)
                        }
                        if (lastContentFingerprint == null && persistedHash != null) {
                            lastContentFingerprint = persistedHash
                        }
                    }
                }
                hydratedFromDisk = true
            }

            val incomingFingerprint = snapshot.contentFingerprint()
            if (incomingFingerprint == lastContentFingerprint) {
                val stableRevision = maxOf(latestSnapshot.revision, sequence.get(), snapshot.revision)
                if (stableRevision > sequence.get()) {
                    sequence.set(stableRevision)
                }
                latestSnapshot = snapshot.copy(revision = stableRevision)
                return@synchronized null
            }

            val nextRevision = maxOf(snapshot.revision, sequence.get() + 1L)
            sequence.set(nextRevision)
            lastContentFingerprint = incomingFingerprint
            val stamped = snapshot.copy(revision = nextRevision)
            latestSnapshot = stamped

            if (context != null) {
                runCatching {
                    val target = stateFile(context)
                    target.parentFile?.mkdirs()
                    val tmp = File(target.parentFile, "$STATE_FILE_NAME.tmp")
                    tmp.writeText("$nextRevision\n$incomingFingerprint\n", Charsets.UTF_8)
                    if (!tmp.renameTo(target)) {
                        target.writeText("$nextRevision\n$incomingFingerprint\n", Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            }
            stamped
        }

        if (toBroadcast != null) {
            broadcastSinkForTest?.invoke(toBroadcast)
            if (context != null) {
                runCatching {
                    val broadcast = toBroadcast.toIntent().apply {
                        setPackage(context.packageName)
                    }
                    context.applicationContext.sendBroadcast(broadcast)
                }
            }
        }
    }

    fun applyTo(intent: Intent) {
        intent.putExtras(latestSnapshot.toBundle())
    }

    /** 隔离进程判断新收到的快照是否允许覆盖当前快照（拒绝晚到旧 revision 及 0 覆写正 revision）。 */
    fun shouldAcceptRevision(currentRevision: Long?, incomingRevision: Long): Boolean {
        if (currentRevision == null) return true
        if (incomingRevision == 0L && currentRevision == 0L) return true
        return incomingRevision >= currentRevision
    }

    /**
     * 内容指纹感知的跨进程快照准入：
     * - 拒绝旧 revision；
     * - 相同 revision 下若内容指纹相同视为幂等无需重复覆盖，若内容指纹不同则仅允许首次或更高 revision（防同修订脏覆写）。
     */
    fun shouldAcceptSnapshot(
        current: KiyoriCrossProcessAppearanceSnapshot?,
        incoming: KiyoriCrossProcessAppearanceSnapshot,
    ): Boolean {
        if (current == null) return true
        if (!shouldAcceptRevision(current.revision, incoming.revision)) return false
        if (incoming.revision > current.revision) return true
        if (current.revision == 0L && incoming.revision == 0L) return true
        return current.contentFingerprint() != incoming.contentFingerprint() &&
            incoming.themePackFingerprint != null &&
            incoming.themePackFingerprint != current.themePackFingerprint
    }

    /** 仅用于测试模拟主进程重启后从持久化恢复的单调 revision 与内容哈希。 */
    internal fun restorePersistedStateForTest(
        revision: Long,
        contentFingerprint: String?,
    ) {
        synchronized(publishLock) {
            sequence.set(revision.coerceAtLeast(0L))
            lastContentFingerprint = contentFingerprint
            latestSnapshot = KiyoriCrossProcessAppearanceSnapshot(revision = revision.coerceAtLeast(0L))
            hydratedFromDisk = true
        }
    }

    internal fun resetForTest() {
        synchronized(publishLock) {
            sequence.set(0L)
            latestSnapshot = KiyoriCrossProcessAppearanceSnapshot()
            lastContentFingerprint = null
            hydratedFromDisk = false
            broadcastSinkForTest = null
        }
    }
}
