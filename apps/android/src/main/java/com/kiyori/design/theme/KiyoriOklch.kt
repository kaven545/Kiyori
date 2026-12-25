package com.kiyori.design.theme

// Color math ported from OKLab (Björn Ottosson, 2020, public domain) and
// dsh-Go palette/accent derivations (MIT, 2026 CikeSeven).

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 感知均匀的 OKLCH 色彩表示：明度 [l]（0..1）、彩度 [c]（>=0）、色相 [h]（度，0..360）。
 *
 * 旋转色相时明度保持不变，使所有内置配色、自定义色相与壁纸取色拥有同一对比度阶梯。
 */
@Immutable
data class KiyoriOklch(
    val l: Double,
    val c: Double,
    val h: Double,
) {
    /** 转回 sRGB；超出 sRGB 色域时仅沿彩度二分回落，不改动明度与色相。 */
    fun toColor(alpha: Float = 1f): Color {
        val clampedL = l.coerceIn(0.0, 1.0)
        var chroma = max(0.0, c)
        var rgb = toLinearRgb(clampedL, chroma, h)
        if (!inGamut(rgb)) {
            var lo = 0.0
            var hi = chroma
            repeat(24) {
                val mid = (lo + hi) * 0.5
                if (inGamut(toLinearRgb(clampedL, mid, h))) {
                    lo = mid
                } else {
                    hi = mid
                }
            }
            chroma = lo
            rgb = toLinearRgb(clampedL, chroma, h)
        }
        val r = (toGamma(rgb.r.coerceIn(0.0, 1.0)) * 255.0).roundToInt().coerceIn(0, 255)
        val g = (toGamma(rgb.g.coerceIn(0.0, 1.0)) * 255.0).roundToInt().coerceIn(0, 255)
        val b = (toGamma(rgb.b.coerceIn(0.0, 1.0)) * 255.0).roundToInt().coerceIn(0, 255)
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return Color(red = r, green = g, blue = b, alpha = a)
    }

    private data class LinearRgb(val r: Double, val g: Double, val b: Double)

    companion object {
        fun fromColor(color: Color): KiyoriOklch {
            val r = toLinear(color.red.toDouble())
            val g = toLinear(color.green.toDouble())
            val b = toLinear(color.blue.toDouble())
            val lp = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val mp = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val sp = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val l = 0.2104542553 * lp + 0.7936177850 * mp - 0.0040720468 * sp
            val a = 1.9779984951 * lp - 2.4285922050 * mp + 0.4505937099 * sp
            val bb = 0.0259040371 * lp + 0.7827717662 * mp - 0.8086757660 * sp
            val c = sqrt(a * a + bb * bb)
            var h = atan2(bb, a) * 180.0 / PI
            if (h < 0.0) h += 360.0
            return KiyoriOklch(l = l, c = c, h = h)
        }

        private fun toLinearRgb(l: Double, c: Double, h: Double): LinearRgb {
            val rad = h * PI / 180.0
            val a = c * cos(rad)
            val b = c * sin(rad)
            val lp = l + 0.3963377774 * a + 0.2158037573 * b
            val mp = l - 0.1055613458 * a - 0.0638541728 * b
            val sp = l - 0.0894841775 * a - 1.2914855480 * b
            val l3 = lp * lp * lp
            val m3 = mp * mp * mp
            val s3 = sp * sp * sp
            return LinearRgb(
                r = 4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
                g = -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
                b = -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3,
            )
        }

        private fun inGamut(rgb: LinearRgb): Boolean {
            val eps = 1e-4
            return rgb.r in -eps..(1.0 + eps) &&
                rgb.g in -eps..(1.0 + eps) &&
                rgb.b in -eps..(1.0 + eps)
        }

        private fun toLinear(v: Double): Double =
            if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

        private fun toGamma(v: Double): Double =
            if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055
    }
}

/** WCAG 2.1 相对亮度对比度。 */
fun kiyoriWcagContrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val hi = max(la, lb)
    val lo = min(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

/** 将中性色沿 OKLCH 旋转色相 [hueShift] 并缩放彩度 [chromaScale]，明度与透明度完全保留。 */
fun kiyoriRetintColor(color: Color, hueShift: Double, chromaScale: Double): Color {
    if (hueShift == 0.0 && chromaScale == 1.0) return color
    val o = KiyoriOklch.fromColor(color)
    var nextHue = (o.h + hueShift) % 360.0
    if (nextHue < 0.0) nextHue += 360.0
    return o.copy(c = o.c * chromaScale, h = nextHue).toColor(alpha = color.alpha)
}

/**
 * 整套配色对应的中性色阶（同明度、换色相），使任意强调色下文字对比度与玻璃层次保持一致。
 */
@Immutable
data class KiyoriNeutralTones(
    val mistTop: Color,
    val mistBottom: Color,
    val mist: Color,
    val mistLowest: Color,
    val mistLow: Color,
    val mistContainer: Color,
    val mistHigh: Color,
    val mistHighest: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val outlineLight: Color,
    val ruleLight: Color,
    val shadowInk: Color,
    val slate: Color,
    val slateContainer: Color,
    val inverseSurface: Color,
    val onInverseSurface: Color,
    val scrim: Color,
    val nightTop: Color,
    val nightBottom: Color,
    val night: Color,
    val nightLowest: Color,
    val nightLow: Color,
    val nightContainer: Color,
    val nightHigh: Color,
    val nightHighest: Color,
    val paper: Color,
    val paperMuted: Color,
    val paperFaint: Color,
    val outlineDark: Color,
    val ruleDark: Color,
    val shadowNight: Color,
    val slateLift: Color,
    val onSlateLift: Color,
    val smoke: Color,
    val sheetDark: Color,
) {
    companion object {
        const val BASE_HUE: Double = 266.0

        val defaults = KiyoriNeutralTones(
            mistTop = Color(0xFFEBF1FE),
            mistBottom = Color(0xFFF6F7FC),
            mist = Color(0xFFF0F4FD),
            mistLowest = Color(0xFFFBFCFF),
            mistLow = Color(0xFFF6F9FE),
            mistContainer = Color(0xFFEEF1F9),
            mistHigh = Color(0xFFE7EBF4),
            mistHighest = Color(0xFFDFE4EE),
            ink = Color(0xFF1E232E),
            inkMuted = Color(0xFF4F5562),
            inkFaint = Color(0xFF646974),
            outlineLight = Color(0xFF7E838D),
            ruleLight = Color(0xFFDCE0E8),
            shadowInk = Color(0xFF0B152D),
            slate = Color(0xFF545E6F),
            slateContainer = Color(0xFFE2E6F0),
            inverseSurface = Color(0xFF252A35),
            onInverseSurface = Color(0xFFECEEF4),
            scrim = Color(0xFF0B111F),
            nightTop = Color(0xFF1D222C),
            nightBottom = Color(0xFF1B1C23),
            night = Color(0xFF1C1F28),
            nightLowest = Color(0xFF14171E),
            nightLow = Color(0xFF232730),
            nightContainer = Color(0xFF272C36),
            nightHigh = Color(0xFF2D323C),
            nightHighest = Color(0xFF343944),
            paper = Color(0xFFE6E9F0),
            paperMuted = Color(0xFFB6BBC5),
            paperFaint = Color(0xFF9A9EA9),
            outlineDark = Color(0xFF737781),
            ruleDark = Color(0xFF343841),
            shadowNight = Color(0xFF03060D),
            slateLift = Color(0xFFB3BED2),
            onSlateLift = Color(0xFF1A2230),
            smoke = Color(0xFF292E39),
            sheetDark = Color(0xFF232730),
        )

        private val cache = LinkedHashMap<Pair<Int, Int>, KiyoriNeutralTones>(32, 0.75f, true)

        fun forAccent(accent: KiyoriAppAccent): KiyoriNeutralTones =
            of(tintHue = accent.tintHue, tintChroma = accent.tintChroma)

        fun of(tintHue: Double, tintChroma: Double): KiyoriNeutralTones {
            if (tintHue == BASE_HUE && tintChroma == 1.0) return defaults
            val key = (tintHue * 10.0).roundToInt() to (tintChroma * 100.0).roundToInt()
            synchronized(cache) {
                cache[key]?.let { return it }
            }
            val shift = tintHue - BASE_HUE
            fun t(c: Color): Color = kiyoriRetintColor(c, hueShift = shift, chromaScale = tintChroma)
            val m = defaults
            val computed = KiyoriNeutralTones(
                mistTop = t(m.mistTop),
                mistBottom = t(m.mistBottom),
                mist = t(m.mist),
                mistLowest = t(m.mistLowest),
                mistLow = t(m.mistLow),
                mistContainer = t(m.mistContainer),
                mistHigh = t(m.mistHigh),
                mistHighest = t(m.mistHighest),
                ink = t(m.ink),
                inkMuted = t(m.inkMuted),
                inkFaint = t(m.inkFaint),
                outlineLight = t(m.outlineLight),
                ruleLight = t(m.ruleLight),
                shadowInk = t(m.shadowInk),
                slate = t(m.slate),
                slateContainer = t(m.slateContainer),
                inverseSurface = t(m.inverseSurface),
                onInverseSurface = t(m.onInverseSurface),
                scrim = t(m.scrim),
                nightTop = t(m.nightTop),
                nightBottom = t(m.nightBottom),
                night = t(m.night),
                nightLowest = t(m.nightLowest),
                nightLow = t(m.nightLow),
                nightContainer = t(m.nightContainer),
                nightHigh = t(m.nightHigh),
                nightHighest = t(m.nightHighest),
                paper = t(m.paper),
                paperMuted = t(m.paperMuted),
                paperFaint = t(m.paperFaint),
                outlineDark = t(m.outlineDark),
                ruleDark = t(m.ruleDark),
                shadowNight = t(m.shadowNight),
                slateLift = t(m.slateLift),
                onSlateLift = t(m.onSlateLift),
                smoke = t(m.smoke),
                sheetDark = t(m.sheetDark),
            )
            synchronized(cache) {
                if (cache.size >= 32) {
                    cache.entries.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
                }
                cache[key] = computed
            }
            return computed
        }
    }
}

/**
 * 强调色与中性色染色方案（对齐 dsh-Go `AppAccent`）：
 * 涵盖 6 套手工定标预设（晨雾蓝、黛青、暮紫、松石、琥珀、石墨），以及任意自定义色相/壁纸取色的
 * OKLCH 实时推导与 WCAG 对比度守卫。
 */
@Immutable
data class KiyoriAppAccent(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val seed: Color,
    val pressed: Color,
    val container: Color,
    val onContainer: Color,
    val bubble: Color,
    val glow: Color,
    val seedDark: Color,
    val pressedDark: Color,
    val onSeedDark: Color,
    val containerDark: Color,
    val onContainerDark: Color,
    val bubbleDark: Color,
    val glowDark: Color,
    val tintHue: Double,
    val tintChroma: Double,
    val haze: Color,
    val hazeDark: Color,
    val onSeed: Color = Color.White,
) {
    fun seedFor(isDark: Boolean): Color = if (isDark) seedDark else seed

    fun displayLabel(isChinese: Boolean): String = if (isChinese) labelZh else labelEn

    companion object {
        const val ID_MIST = "mist"
        const val ID_DAIQING = "daiqing"
        const val ID_DUSK = "dusk"
        const val ID_TURQUOISE = "turquoise"
        const val ID_AMBER = "amber"
        const val ID_GRAPHITE = "graphite"
        const val ID_CUSTOM = "custom"
        const val ID_WALLPAPER = "wallpaper"

        private const val MAX_CHROMA = 0.13
        private const val LIGHT_SEED_L = 0.53
        private const val DARK_LIFT = 0.234
        private const val MIN_ON_SURFACE = 3.0f
        private const val MIN_TEXT = 4.5f

        /** Kiyori 默认：晨雾蓝（保留品牌蓝强调与晨雾玻璃中性阶）。 */
        val Mist = KiyoriAppAccent(
            id = ID_MIST,
            labelZh = "雾蓝",
            labelEn = "Mist",
            seed = Color(0xFF256DB0),
            pressed = Color(0xFF1D5A94),
            container = Color(0xFFDFECFA),
            onContainer = Color(0xFF133352),
            bubble = Color(0xFFD9E4FD),
            glow = Color(0xFFABC3FC),
            seedDark = Color(0xFF90CAF9),
            pressedDark = Color(0xFF79B7EB),
            onSeedDark = Color(0xFF0A2638),
            containerDark = Color(0xFF194B75),
            onContainerDark = Color(0xFFE1F0FF),
            bubbleDark = Color(0xFF293144),
            glowDark = Color(0xFF51679D),
            tintHue = KiyoriNeutralTones.BASE_HUE,
            tintChroma = 1.0,
            haze = Color(0xFFD5CBEB),
            hazeDark = Color(0xFF514765),
        )

        val Daiqing = KiyoriAppAccent(
            id = ID_DAIQING,
            labelZh = "黛青",
            labelEn = "Indigo",
            seed = Color(0xFF236185),
            pressed = Color(0xFF145071),
            container = Color(0xFFDBEAF5),
            onContainer = Color(0xFF123950),
            bubble = Color(0xFFD6E7F3),
            glow = Color(0xFFA2CAE5),
            seedDark = Color(0xFF8CB9D7),
            pressedDark = Color(0xFF79A6C4),
            onSeedDark = Color(0xFF0D1F2B),
            containerDark = Color(0xFF274152),
            onContainerDark = Color(0xFFD5E3ED),
            bubbleDark = Color(0xFF26333C),
            glowDark = Color(0xFF466E88),
            tintHue = 238.0,
            tintChroma = 0.9,
            haze = Color(0xFFC7D0EC),
            hazeDark = Color(0xFF444C66),
        )

        val Dusk = KiyoriAppAccent(
            id = ID_DUSK,
            labelZh = "暮紫",
            labelEn = "Dusk",
            seed = Color(0xFF726291),
            pressed = Color(0xFF61517D),
            container = Color(0xFFEAE5F4),
            onContainer = Color(0xFF392F4C),
            bubble = Color(0xFFE6E1F1),
            glow = Color(0xFFC8BDE1),
            seedDark = Color(0xFFB8ABD2),
            pressedDark = Color(0xFFA598BF),
            onSeedDark = Color(0xFF1F1A29),
            containerDark = Color(0xFF40394F),
            onContainerDark = Color(0xFFE2DEEC),
            bubbleDark = Color(0xFF332F3B),
            glowDark = Color(0xFF6D6284),
            tintHue = 295.0,
            tintChroma = 0.85,
            haze = Color(0xFFE6C7D7),
            hazeDark = Color(0xFF5F4353),
        )

        val Turquoise = KiyoriAppAccent(
            id = ID_TURQUOISE,
            labelZh = "松石",
            labelEn = "Turquoise",
            seed = Color(0xFF34766F),
            pressed = Color(0xFF296760),
            container = Color(0xFFDBECE9),
            onContainer = Color(0xFF123D39),
            bubble = Color(0xFFD6E8E6),
            glow = Color(0xFFA3CEC8),
            seedDark = Color(0xFF8DBEB7),
            pressedDark = Color(0xFF7BABA4),
            onSeedDark = Color(0xFF0D211F),
            containerDark = Color(0xFF274340),
            onContainerDark = Color(0xFFD6E5E2),
            bubbleDark = Color(0xFF263533),
            glowDark = Color(0xFF47726D),
            tintHue = 190.0,
            tintChroma = 0.7,
            haze = Color(0xFFB9D7E3),
            hazeDark = Color(0xFF34525E),
        )

        val Amber = KiyoriAppAccent(
            id = ID_AMBER,
            labelZh = "琥珀",
            labelEn = "Amber",
            seed = Color(0xFF8D6636),
            pressed = Color(0xFF7A5528),
            container = Color(0xFFF2E6D9),
            onContainer = Color(0xFF483011),
            bubble = Color(0xFFEEE2D3),
            glow = Color(0xFFDCBE9D),
            seedDark = Color(0xFFCCAC87),
            pressedDark = Color(0xFFB99975),
            onSeedDark = Color(0xFF271A0C),
            containerDark = Color(0xFF4C3A25),
            onContainerDark = Color(0xFFEADFD3),
            bubbleDark = Color(0xFF392F24),
            glowDark = Color(0xFF7F6343),
            tintHue = 75.0,
            tintChroma = 0.75,
            haze = Color(0xFFEAC8C1),
            hazeDark = Color(0xFF64443D),
        )

        val Graphite = KiyoriAppAccent(
            id = ID_GRAPHITE,
            labelZh = "石墨",
            labelEn = "Graphite",
            seed = Color(0xFF2C2E32),
            pressed = Color(0xFF1D1F23),
            container = Color(0xFFE3E6EC),
            onContainer = Color(0xFF2C2E32),
            bubble = Color(0xFFE0E3E8),
            glow = Color(0xFFBBBEC3),
            seedDark = Color(0xFFE5E8ED),
            pressedDark = Color(0xFFCED1D6),
            onSeedDark = Color(0xFF191B1E),
            containerDark = Color(0xFF3B3D41),
            onContainerDark = Color(0xFFDEE1E7),
            bubbleDark = Color(0xFF2E3034),
            glowDark = Color(0xFF616368),
            tintHue = 262.0,
            tintChroma = 0.25,
            haze = Color(0xFFCED1D6),
            hazeDark = Color(0xFF4A4D52),
        )

        val presets: List<KiyoriAppAccent> = listOf(Mist, Daiqing, Dusk, Turquoise, Amber, Graphite)

        fun preset(id: String?): KiyoriAppAccent =
            presets.firstOrNull { it.id == id } ?: Mist

        fun hueColor(hue: Double, chroma: Double = 0.11): Color =
            KiyoriOklch(LIGHT_SEED_L, chroma, hue).toColor()

        private val derivedCache = LinkedHashMap<Pair<Int, String>, KiyoriAppAccent>(64, 0.75f, true)

        /** 由任意颜色实时推导整套深浅配色，并逐项通过 WCAG 对比度守卫。 */
        fun derive(
            pick: Color,
            id: String = ID_CUSTOM,
            labelZh: String = "自定义",
            labelEn: String = "Custom",
        ): KiyoriAppAccent {
            val key = pick.toArgb() to id
            synchronized(derivedCache) {
                derivedCache[key]?.let { return it }
            }
            val o = KiyoriOklch.fromColor(pick)
            val c = min(o.c, MAX_CHROMA)
            val h = o.h
            val k = min(1.0, c / 0.1255)
            val tintChroma = 0.8 * k
            val neutrals = KiyoriNeutralTones.of(tintHue = h, tintChroma = tintChroma)
            fun tone(l: Double, ratio: Double): Color = KiyoriOklch(l, c * ratio, h).toColor()

            val onSeedDark = tone(0.231, 0.39)
            val lightL = o.l.coerceIn(0.30, 0.60)
            val seed = guardContrast(
                start = KiyoriOklch(lightL, c, h),
                isDark = false,
                surface = neutrals.mistHighest,
                onAccent = Color.White,
            )
            val seedDark = guardContrast(
                start = KiyoriOklch(min(0.93, lightL + DARK_LIFT), c * 0.76, h),
                isDark = true,
                surface = neutrals.nightHighest,
                onAccent = onSeedDark,
            )
            val sl = KiyoriOklch.fromColor(seed).l
            val sdl = KiyoriOklch.fromColor(seedDark).l
            val accent = KiyoriAppAccent(
                id = id,
                labelZh = labelZh,
                labelEn = labelEn,
                seed = seed,
                pressed = tone((sl - 0.06).coerceAtLeast(0.1), 0.95),
                container = tone(0.93, 0.26),
                onContainer = tone(0.33, 0.70),
                bubble = tone(0.918, 0.29),
                glow = tone(0.819, 0.68),
                seedDark = seedDark,
                pressedDark = tone((sdl - 0.06).coerceAtLeast(0.2), 0.76),
                onSeedDark = onSeedDark,
                containerDark = tone(0.361, 0.51),
                onContainerDark = tone(0.909, 0.24),
                bubbleDark = tone(0.314, 0.29),
                glowDark = tone(0.52, 0.72),
                tintHue = h,
                tintChroma = tintChroma,
                haze = KiyoriOklch(0.86, 0.045 * k, (h + 33.0) % 360.0).toColor(),
                hazeDark = KiyoriOklch(0.42, 0.05 * k, (h + 33.0) % 360.0).toColor(),
            )
            synchronized(derivedCache) {
                if (derivedCache.size >= 64) {
                    derivedCache.entries.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
                }
                derivedCache[key] = accent
            }
            return accent
        }

        fun guardContrast(
            start: KiyoriOklch,
            isDark: Boolean,
            surface: Color,
            onAccent: Color,
        ): Color {
            fun ok(c: Color): Boolean =
                kiyoriWcagContrastRatio(c, surface) >= MIN_ON_SURFACE &&
                    kiyoriWcagContrastRatio(onAccent, c) >= MIN_TEXT
            val first = start.toColor()
            if (ok(first)) return first
            var pass = if (isDark) 1.0 else 0.0
            var fail = start.l
            repeat(24) {
                val mid = (pass + fail) * 0.5
                if (ok(start.copy(l = mid).toColor())) {
                    pass = mid
                } else {
                    fail = mid
                }
            }
            return start.copy(l = pass).toColor()
        }
    }
}
