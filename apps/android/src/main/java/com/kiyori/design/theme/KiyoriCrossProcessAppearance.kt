package com.kiyori.design.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.annotation.MainThread
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/**
 * 隔离工具进程的外观快照准入守卫：
 * - 拒绝负数 revision 与旧 revision；
 * - 接受 0→0 内容变更、更高 revision 以及同 revision 下的任意内容变化（含仅换字体或同 ID 主题包替换）；
 * - 相同内容去重，避免重复触发解析与刷新。
 */
internal fun acceptToolSnapshot(
    old: KiyoriCrossProcessAppearanceSnapshot?,
    next: KiyoriCrossProcessAppearanceSnapshot,
): Boolean =
    next.revision >= 0L &&
        KiyoriCrossProcessAppearance.shouldAcceptRevision(old?.revision, next.revision) &&
        old != next

internal data class ToolAppearanceKey(
    val snapshot: KiyoriCrossProcessAppearanceSnapshot,
    val dark: Boolean,
    val resourcesEpoch: Long = 0L,
)

internal data class ToolAppearanceFrame(
    val key: ToolAppearanceKey,
    val resolved: KiyoriResolvedAppearance,
    val typography: Typography,
    val resolvedPackFingerprint: String? = null,
)

internal sealed interface ToolAppearanceState {
    data object Idle : ToolAppearanceState
    data class Loading(
        val key: ToolAppearanceKey,
        val previous: ToolAppearanceFrame? = null,
    ) : ToolAppearanceState

    data class Ready(val frame: ToolAppearanceFrame) : ToolAppearanceState
    data class Failed(
        val key: ToolAppearanceKey,
        val code: String,
        val previous: ToolAppearanceFrame? = null,
    ) : ToolAppearanceState
}

/** 最外层宿主主题提供的当前整帧外观，供嵌套 Theme 复用同一 frame 与广播接收器。 */
internal val LocalToolAppearanceFrame = compositionLocalOf<ToolAppearanceFrame?> { null }

/**
 * 进程级唯一的工具外观修订仲裁与异步整帧发布器（服务 `:reader` / `:webtoapp` / `:nightmare`）：
 * - 所有 Intent 与广播准入收口到单一 Main owner，避免多个 LaunchedEffect 竞争；
 * - 无选包或内置包且无文件字体走纯内存快速路径，组合线程磁盘 IO 次数恒为零；
 * - 用户主题包或外部文件字体在单一 IO 窗口内持共享锁校验并构建完整 [ToolAppearanceFrame]，
 *   经 `serial` + `key` 双重门控防 A→B→A 乱序晚发布；
 * - 进程级引用计数广播接收器保证多窗口/嵌套 Theme 仅注册一个接收器，销毁归零时配对注销。
 */
internal class ToolAppearanceCoordinator(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val frameAssembler: (suspend (ToolAppearanceKey) -> Result<ToolAppearanceFrame>)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private var serial: Long = 0L
    private var currentKey: ToolAppearanceKey? = null
    private var work: Job? = null
    private var lastReadyFrame: ToolAppearanceFrame? = null
    private var lastConsumedLaunchIdentity: Int? = null
    private val frameCache = LinkedHashMap<ToolAppearanceKey, ToolAppearanceFrame>(4, 0.75f, true)

    private val _snapshot = MutableStateFlow<KiyoriCrossProcessAppearanceSnapshot?>(null)
    val snapshot: StateFlow<KiyoriCrossProcessAppearanceSnapshot?> = _snapshot.asStateFlow()

    private val _state = MutableStateFlow<ToolAppearanceState>(ToolAppearanceState.Idle)
    val state: StateFlow<ToolAppearanceState> = _state.asStateFlow()

    private var receiverRefCount = 0
    private var activeReceiver: BroadcastReceiver? = null
    private var registeredAppContext: Context? = null
    private val broadcastListeners = LinkedHashSet<(Intent, KiyoriCrossProcessAppearanceSnapshot) -> Unit>()

    @Volatile
    private var packReaderProvider: (() -> KiyoriReadOnlyThemePackReader?)? = null

    @Volatile
    private var appContextRef: Context? = null

    fun installHostPackReader(
        appContext: Context,
        readerProvider: () -> KiyoriReadOnlyThemePackReader?,
    ) {
        this.appContextRef = appContext.applicationContext ?: appContext
        this.packReaderProvider = readerProvider
    }

    /** 记录或仲裁来自 Activity 启动 Intent / onNewIntent 的快照；重复重组不会用旧初始 Intent 覆盖更新后的广播。 */
    @MainThread
    fun acceptIntent(intent: Intent?, launchIdentity: Int? = null): Boolean {
        if (launchIdentity != null && launchIdentity == lastConsumedLaunchIdentity) {
            return false
        }
        val incoming = KiyoriCrossProcessAppearanceSnapshot.fromIntent(intent) ?: return false
        if (launchIdentity != null) {
            lastConsumedLaunchIdentity = launchIdentity
        }
        return acceptSnapshot(incoming)
    }

    @MainThread
    fun acceptSnapshot(incoming: KiyoriCrossProcessAppearanceSnapshot): Boolean {
        val current = _snapshot.value
        if (!acceptToolSnapshot(current, incoming)) {
            return false
        }
        _snapshot.value = incoming
        return true
    }

    @MainThread
    fun acquireBroadcastReceiver(
        context: Context,
        onAdmittedBroadcast: ((Intent, KiyoriCrossProcessAppearanceSnapshot) -> Unit)? = null,
    ) {
        if (onAdmittedBroadcast != null) {
            broadcastListeners.add(onAdmittedBroadcast)
        }
        receiverRefCount += 1
        if (receiverRefCount == 1) {
            val appCtx = context.applicationContext ?: context
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, broadcast: Intent?) {
                    if (broadcast?.action != KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED) return
                    val incoming = KiyoriCrossProcessAppearanceSnapshot.fromIntent(broadcast) ?: return
                    if (acceptSnapshot(incoming)) {
                        broadcastListeners.toList().forEach { listener ->
                            runCatching { listener(broadcast, incoming) }
                        }
                    }
                }
            }
            val registered = runCatching {
                ContextCompat.registerReceiver(
                    appCtx,
                    receiver,
                    IntentFilter(KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                true
            }.getOrDefault(false)
            if (registered) {
                activeReceiver = receiver
                registeredAppContext = appCtx
            }
        }
    }

    @MainThread
    fun releaseBroadcastReceiver(
        onAdmittedBroadcast: ((Intent, KiyoriCrossProcessAppearanceSnapshot) -> Unit)? = null,
    ) {
        if (onAdmittedBroadcast != null) {
            broadcastListeners.remove(onAdmittedBroadcast)
        }
        if (receiverRefCount <= 0) return
        receiverRefCount -= 1
        if (receiverRefCount == 0) {
            val receiver = activeReceiver
            val appCtx = registeredAppContext
            activeReceiver = null
            registeredAppContext = null
            if (receiver != null && appCtx != null) {
                runCatching { appCtx.unregisterReceiver(receiver) }
            }
        }
    }

    fun currentReadyFrame(): ToolAppearanceFrame? =
        (_state.value as? ToolAppearanceState.Ready)?.frame ?: lastReadyFrame

    /** 仅用于同步只读查询已发布的外观结果；绝不触发磁盘 IO。 */
    fun currentPublishedAppearanceOrDefault(dark: Boolean): KiyoriResolvedAppearance {
        val ready = currentReadyFrame()
        if (ready != null && ready.key.dark == dark) {
            return ready.resolved
        }
        val snap = _snapshot.value
        val cfg = snap?.toGlobalAppearanceConfig() ?: KiyoriGlobalAppearanceConfig(darkTheme = dark)
        val builtIn = cfg.activeThemePackId?.let(KiyoriThemePack::builtInById)
        return resolveKiyoriAppearance(cfg, dark, builtIn)
    }

    fun isPureMemoryKey(key: ToolAppearanceKey): Boolean {
        val packId = key.snapshot.activeThemePackId
        val needsDiskPack = !packId.isNullOrBlank() && KiyoriThemePack.builtInById(packId) == null
        val needsDiskFont = key.snapshot.useCustomFont &&
            key.snapshot.fontType == "file" &&
            !key.snapshot.customFontPath.isNullOrBlank()
        return !needsDiskPack && !needsDiskFont
    }

    @MainThread
    fun request(key: ToolAppearanceKey, revalidate: Boolean = false) {
        if (!revalidate && currentKey == key && _state.value is ToolAppearanceState.Ready) {
            return
        }
        if (!revalidate && currentKey == key && _state.value is ToolAppearanceState.Loading) {
            return
        }
        currentKey = key
        val ticket = ++serial
        work?.cancel()
        work = null

        if (frameAssembler == null && isPureMemoryKey(key)) {
            val frame = assemblePureMemoryFrame(key)
            publishReady(ticket, key, frame)
            return
        }

        if (!revalidate && frameAssembler == null) {
            val cached = frameCache[key]
            if (cached != null) {
                val packId = key.snapshot.activeThemePackId
                val stillValid = packId.isNullOrBlank() || KiyoriThemePack.builtInById(packId) != null
                if (stillValid) {
                    publishReady(ticket, key, cached)
                    return
                }
            }
        }

        _state.value = ToolAppearanceState.Loading(key = key, previous = lastReadyFrame)
        work = scope.launch {
            try {
                val result = if (frameAssembler != null) {
                    withContext(ioDispatcher) { frameAssembler.invoke(key) }
                } else {
                    assembleFromDisk(key)
                }
                ensureActive()
                if (ticket == serial && key == currentKey) {
                    result.onSuccess { frame ->
                        publishReady(ticket, key, frame)
                    }.onFailure { err ->
                        val code = safeErrorCode(err)
                        _state.value = ToolAppearanceState.Failed(
                            key = key,
                            code = code,
                            previous = lastReadyFrame,
                        )
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                if (ticket == serial && key == currentKey) {
                    _state.value = ToolAppearanceState.Failed(
                        key = key,
                        code = safeErrorCode(e),
                        previous = lastReadyFrame,
                    )
                }
            }
        }
    }

    private fun publishReady(ticket: Long, key: ToolAppearanceKey, frame: ToolAppearanceFrame) {
        if (ticket != serial || key != currentKey) return
        lastReadyFrame = frame
        frameCache[key] = frame
        while (frameCache.size > 4) {
            val oldest = frameCache.keys.firstOrNull() ?: break
            frameCache.remove(oldest)
        }
        _state.value = ToolAppearanceState.Ready(frame)
    }

    private fun assemblePureMemoryFrame(key: ToolAppearanceKey): ToolAppearanceFrame {
        val cfg = key.snapshot.toGlobalAppearanceConfig()
        val builtIn = cfg.activeThemePackId?.let(KiyoriThemePack::builtInById)
        val resolved = resolveKiyoriAppearance(cfg, key.dark, builtIn)
        val fontSpec = resolveEffectiveFontSpec(
            useCustomFont = key.snapshot.useCustomFont,
            fontType = key.snapshot.fontType,
            systemFontName = key.snapshot.systemFontName,
            customFontPath = null,
            activePack = builtIn,
        )
        val typography = createTypographyMemoryOnly(fontSpec, key.snapshot.fontScale)
        return ToolAppearanceFrame(
            key = key,
            resolved = resolved,
            typography = typography,
            resolvedPackFingerprint = builtIn?.let { "builtin:${it.id}" },
        )
    }

    private suspend fun assembleFromDisk(key: ToolAppearanceKey): Result<ToolAppearanceFrame> {
        val snap = key.snapshot
        val cfg = snap.toGlobalAppearanceConfig()
        val packId = cfg.activeThemePackId
        val appCtx = appContextRef

        val loadedPackAndTypography = withContext(ioDispatcher) {
            var pack: KiyoriThemePack? = null
            var verifiedFingerprint: String? = null
            var lockedTypography: Typography? = null

            if (!packId.isNullOrBlank()) {
                val builtIn = KiyoriThemePack.builtInById(packId)
                if (builtIn != null) {
                    pack = builtIn
                    verifiedFingerprint = "builtin:${builtIn.id}"
                } else {
                    val reader = packReaderProvider?.invoke()
                        ?: return@withContext Result.failure<Triple<KiyoriThemePack?, String?, Typography?>>(
                            IllegalStateException("theme-root-unavailable"),
                        )
                    val readResult = reader.readVerifiedWithLock(
                        id = packId,
                        expectedFingerprint = snap.themePackFingerprint,
                    ) { verifiedPack, _ ->
                        // 在共享锁窗口内构建主题包附带字体，防止解锁后再碰文件产生替换竞态。
                        val spec = resolveEffectiveFontSpec(
                            useCustomFont = snap.useCustomFont,
                            fontType = snap.fontType,
                            systemFontName = snap.systemFontName,
                            customFontPath = snap.customFontPath,
                            activePack = verifiedPack,
                        )
                        if (appCtx != null && spec.useCustomFont && spec.fontType == "file" &&
                            !spec.customFontPath.isNullOrBlank() &&
                            spec.customFontPath != snap.customFontPath
                        ) {
                            lockedTypography = createCustomTypography(
                                context = appCtx,
                                useCustomFont = spec.useCustomFont,
                                fontType = spec.fontType,
                                systemFontName = spec.systemFontName,
                                customFontPath = spec.customFontPath,
                                fontScale = snap.fontScale,
                            )
                        }
                    }
                    when (readResult) {
                        is ToolThemePackReadResult.Verified -> {
                            pack = readResult.pack
                            verifiedFingerprint = readResult.contentFingerprint
                        }
                        is ToolThemePackReadResult.Missing ->
                            return@withContext Result.failure(IllegalStateException("pack-missing"))
                        is ToolThemePackReadResult.Busy ->
                            return@withContext Result.failure(IllegalStateException("pack-busy"))
                        is ToolThemePackReadResult.Invalid ->
                            return@withContext Result.failure(IllegalStateException(readResult.code))
                    }
                }
            }

            if (lockedTypography == null) {
                val fontSpec = resolveEffectiveFontSpec(
                    useCustomFont = snap.useCustomFont,
                    fontType = snap.fontType,
                    systemFontName = snap.systemFontName,
                    customFontPath = snap.customFontPath,
                    activePack = pack,
                )
                if (fontSpec.useCustomFont && fontSpec.fontType == "file" && !fontSpec.customFontPath.isNullOrBlank()) {
                    val rawPath = fontSpec.customFontPath
                    val fontFile = if (rawPath.startsWith("file://")) {
                        runCatching { File(java.net.URI(rawPath)) }.getOrNull()
                    } else {
                        File(rawPath)
                    }
                    if (fontFile == null || !fontFile.isFile) {
                        return@withContext Result.failure(IllegalStateException("font-missing"))
                    }
                    val expectedMeta = snap.customFontFingerprint
                    if (!expectedMeta.isNullOrBlank() && fontSpec.customFontPath == snap.customFontPath) {
                        val actualMeta = "${fontFile.length()}:${fontFile.lastModified()}"
                        if (actualMeta != expectedMeta) {
                            return@withContext Result.failure(IllegalStateException("font-changed"))
                        }
                    }
                    lockedTypography = if (appCtx != null) {
                        createCustomTypography(
                            context = appCtx,
                            useCustomFont = true,
                            fontType = fontSpec.fontType,
                            systemFontName = fontSpec.systemFontName,
                            customFontPath = rawPath,
                            fontScale = snap.fontScale,
                        )
                    } else {
                        createTypographyMemoryOnly(fontSpec, snap.fontScale)
                    }
                } else {
                    lockedTypography = createTypographyMemoryOnly(fontSpec, snap.fontScale)
                }
            }
            Result.success(Triple(pack, verifiedFingerprint, lockedTypography))
        }

        val (pack, fingerprint, typography) = loadedPackAndTypography.getOrElse { return Result.failure(it) }
        val resolved = withContext(defaultDispatcher) {
            resolveKiyoriAppearance(cfg, key.dark, pack)
        }
        return Result.success(
            ToolAppearanceFrame(
                key = key,
                resolved = resolved,
                typography = typography ?: KiyoriTypography,
                resolvedPackFingerprint = fingerprint,
            ),
        )
    }

    private fun createTypographyMemoryOnly(
        fontSpec: KiyoriEffectiveFontSpec,
        fontScale: Float,
    ): Typography {
        if (!fontSpec.useCustomFont && fontScale == 1.0f) return KiyoriTypography
        val family = if (fontSpec.useCustomFont && fontSpec.fontType == "system") {
            getSystemFontFamily(fontSpec.systemFontName)
        } else {
            androidx.compose.ui.text.font.FontFamily.Default
        }
        val base = applyFontFamilyToTypography(KiyoriTypography, family)
        if (fontScale == 1.0f) return base
        fun androidx.compose.ui.text.TextStyle.scale() =
            copy(fontSize = fontSize * fontScale, lineHeight = lineHeight * fontScale)
        return Typography(
            displayLarge = base.displayLarge.scale(),
            displayMedium = base.displayMedium.scale(),
            displaySmall = base.displaySmall.scale(),
            headlineLarge = base.headlineLarge.scale(),
            headlineMedium = base.headlineMedium.scale(),
            headlineSmall = base.headlineSmall.scale(),
            titleLarge = base.titleLarge.scale(),
            titleMedium = base.titleMedium.scale(),
            titleSmall = base.titleSmall.scale(),
            bodyLarge = base.bodyLarge.scale(),
            bodyMedium = base.bodyMedium.scale(),
            bodySmall = base.bodySmall.scale(),
            labelLarge = base.labelLarge.scale(),
            labelMedium = base.labelMedium.scale(),
            labelSmall = base.labelSmall.scale(),
        )
    }

    private fun safeErrorCode(err: Throwable): String {
        val msg = err.message.orEmpty()
        return when {
            msg in setOf(
                "pack-missing",
                "pack-busy",
                "fingerprint-mismatch",
                "font-missing",
                "font-changed",
                "theme-root-unavailable",
                "invalid-id",
            ) -> msg
            err is KiyoriThemePackValidationException -> err.code
            else -> err.javaClass.simpleName.ifBlank { "appearance-error" }
        }
    }

    internal fun resetForTest() {
        work?.cancel()
        work = null
        serial = 0L
        currentKey = null
        lastReadyFrame = null
        lastConsumedLaunchIdentity = null
        frameCache.clear()
        _snapshot.value = null
        _state.value = ToolAppearanceState.Idle
        broadcastListeners.clear()
        val receiver = activeReceiver
        val appCtx = registeredAppContext
        activeReceiver = null
        registeredAppContext = null
        receiverRefCount = 0
        if (receiver != null && appCtx != null) {
            runCatching { appCtx.unregisterReceiver(receiver) }
        }
    }

    internal fun close() {
        resetForTest()
        scope.cancel()
    }

    companion object {
        val ProcessInstance: ToolAppearanceCoordinator = ToolAppearanceCoordinator()
    }
}

/**
 * 纯 `com.kiyori.design.theme` 侧跨进程外观组合桥接门面：
 * 供隔离进程 Chrome 统一消费 [ToolAppearanceCoordinator] 与 [LocalLiquidGlassBackdrop]，
 * 无需在接线层散落引入大量 `design.theme` 内部符号，亦不向设计层引入任何业务/子模块依赖。
 */
internal object ToolAppearanceBridge {
    fun createDefaultSnapshot(darkTheme: Boolean): KiyoriCrossProcessAppearanceSnapshot =
        KiyoriCrossProcessAppearanceSnapshot(darkTheme = darkTheme)

    fun createSnapshot(
        revision: Long,
        useSystemTheme: Boolean,
        darkTheme: Boolean,
        amoledPureBlack: Boolean,
        useCustomFont: Boolean,
        fontType: String,
        systemFontName: String,
        customFontPath: String?,
        fontScale: Float,
        statusBarHidden: Boolean,
        languageCode: String,
        accentSource: String,
        accentPresetId: String,
        customAccentArgb: Int,
        wallpaperAccentArgb: Int,
        activeThemePackId: String?,
        surfacePreset: String,
        cornerScale: Float,
        reduceTransparency: Boolean,
        reduceMotion: Boolean,
        hapticsEnabled: Boolean,
        featureIconStyle: String,
        featureIconColorMode: String,
        topBarIconTintMode: String,
        liquidGlassEnabled: Boolean,
        liquidGlassPresetId: String,
        liquidGlassOpacityPercent: Int,
        liquidGlassBlurDp: Float,
        liquidGlassRefractionHeightDp: Float,
        liquidGlassRefractionAmountDp: Float,
        liquidGlassDepthEffect: Boolean,
        liquidGlassChromaticAberration: Boolean,
        liquidGlassReduceInPowerSave: Boolean,
        compactDensity: Boolean,
        themePackFingerprint: String?,
        customFontFingerprint: String?,
    ): KiyoriCrossProcessAppearanceSnapshot =
        KiyoriCrossProcessAppearanceSnapshot(
            revision = revision,
            useSystemTheme = useSystemTheme,
            darkTheme = darkTheme,
            amoledPureBlack = amoledPureBlack,
            useCustomFont = useCustomFont,
            fontType = fontType,
            systemFontName = systemFontName,
            customFontPath = customFontPath,
            fontScale = fontScale,
            statusBarHidden = statusBarHidden,
            languageCode = languageCode,
            accentSource = accentSource,
            accentPresetId = accentPresetId,
            customAccentArgb = customAccentArgb,
            wallpaperAccentArgb = wallpaperAccentArgb,
            activeThemePackId = activeThemePackId,
            surfacePreset = surfacePreset,
            cornerScale = cornerScale,
            reduceTransparency = reduceTransparency,
            reduceMotion = reduceMotion,
            hapticsEnabled = hapticsEnabled,
            featureIconStyle = featureIconStyle,
            featureIconColorMode = featureIconColorMode,
            topBarIconTintMode = topBarIconTintMode,
            liquidGlassEnabled = liquidGlassEnabled,
            liquidGlassPresetId = liquidGlassPresetId,
            liquidGlassOpacityPercent = liquidGlassOpacityPercent,
            liquidGlassBlurDp = liquidGlassBlurDp,
            liquidGlassRefractionHeightDp = liquidGlassRefractionHeightDp,
            liquidGlassRefractionAmountDp = liquidGlassRefractionAmountDp,
            liquidGlassDepthEffect = liquidGlassDepthEffect,
            liquidGlassChromaticAberration = liquidGlassChromaticAberration,
            liquidGlassReduceInPowerSave = liquidGlassReduceInPowerSave,
            compactDensity = compactDensity,
            themePackFingerprint = themePackFingerprint,
            customFontFingerprint = customFontFingerprint,
        )

    fun currentReadyMist(): Pair<Boolean, KiyoriMistBackdropColors>? {
        val ready = ToolAppearanceCoordinator.ProcessInstance.currentReadyFrame() ?: return null
        return ready.key.dark to ready.resolved.mistBackdropColors
    }

    fun resolveDefaultMist(isDark: Boolean): KiyoriMistBackdropColors =
        resolveKiyoriMistBackdropColors(isDark)

    @Composable
    fun ProvideResolvedAppearance(
        resolved: KiyoriResolvedAppearance,
        content: @Composable () -> Unit,
    ) {
        CompositionLocalProvider(
            LocalKiyoriResolvedAppearance provides resolved,
            content = content,
        )
    }

    @Composable
    fun ProvideBackdrop(
        backdrop: Backdrop?,
        content: @Composable () -> Unit,
    ) {
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides backdrop,
            content = content,
        )
    }

    @Composable
    fun ProvideFrame(
        snapshot: KiyoriCrossProcessAppearanceSnapshot,
        dark: Boolean,
        allowInherited: Boolean,
        onActivePalette: (Boolean, KiyoriMistBackdropColors) -> Unit,
        onFailed: @Composable (code: String, retry: () -> Unit) -> Unit,
        onLoading: @Composable (previous: (@Composable () -> Unit)?) -> Unit,
        content: @Composable (frame: ToolAppearanceFrame, realtimeLiquidGlass: Boolean) -> Unit,
    ) {
        val inherited = LocalToolAppearanceFrame.current
        if (allowInherited && inherited != null && inherited.key.dark == dark) {
            RenderProvidedFrame(inherited, onActivePalette, content)
            return
        }
        val coordinator = ToolAppearanceCoordinator.ProcessInstance
        val requestKey = remember(snapshot, dark) {
            ToolAppearanceKey(snapshot = snapshot, dark = dark, resourcesEpoch = 0L)
        }
        LaunchedEffect(requestKey) {
            coordinator.acceptSnapshot(snapshot)
            coordinator.request(requestKey)
        }
        val state by coordinator.state.collectAsState()
        val readyFrame = (state as? ToolAppearanceState.Ready)
            ?.frame
            ?.takeIf { it.key == requestKey }
        when {
            readyFrame != null -> {
                RenderProvidedFrame(readyFrame, onActivePalette, content)
            }
            coordinator.isPureMemoryKey(requestKey) -> {
                SideEffect {
                    coordinator.acceptSnapshot(snapshot)
                    coordinator.request(requestKey)
                }
                val fastFrame = remember(requestKey) {
                    val cfg = snapshot.toGlobalAppearanceConfig()
                    val builtIn = cfg.activeThemePackId?.let(KiyoriThemePack::builtInById)
                    ToolAppearanceFrame(
                        key = requestKey,
                        resolved = resolveKiyoriAppearance(cfg, dark, builtIn),
                        typography = KiyoriTypography,
                    )
                }
                RenderProvidedFrame(fastFrame, onActivePalette, content)
            }
            state is ToolAppearanceState.Failed && (state as ToolAppearanceState.Failed).key == requestKey -> {
                val failed = state as ToolAppearanceState.Failed
                onFailed(failed.code) { coordinator.request(requestKey, revalidate = true) }
            }
            else -> {
                val previous = (state as? ToolAppearanceState.Loading)?.previous
                    ?: coordinator.currentReadyFrame()
                if (previous != null) {
                    onLoading {
                        RenderProvidedFrame(previous, onActivePalette, content)
                    }
                } else {
                    onLoading(null)
                }
            }
        }
    }

    @Composable
    private fun RenderProvidedFrame(
        frame: ToolAppearanceFrame,
        onActivePalette: (Boolean, KiyoriMistBackdropColors) -> Unit,
        content: @Composable (frame: ToolAppearanceFrame, realtimeLiquidGlass: Boolean) -> Unit,
    ) {
        val resolved = frame.resolved
        SideEffect {
            onActivePalette(frame.key.dark, resolved.mistBackdropColors)
        }
        CompositionLocalProvider(
            LocalToolAppearanceFrame provides frame,
            LocalKiyoriResolvedAppearance provides resolved,
        ) {
            val realtime = rememberShouldRenderRealtimeLiquidGlass(resolved.config.liquidGlass)
            content(frame, realtime)
        }
    }
}
