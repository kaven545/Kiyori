package com.kiyori.feature.toolbox.music

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 从专辑封面提取的动态三色氛围色板，用于沉浸流光背景与封面辉光。 */
internal data class MusicCoverPalette(
    val primary: Color,
    val secondary: Color,
    val accent: Color,
)

private object MusicCoverPaletteCache {
    private val cache = LruCache<String, MusicCoverPalette>(36)
    fun get(key: String): MusicCoverPalette? = synchronized(cache) { cache.get(key) }
    fun put(key: String, palette: MusicCoverPalette) = synchronized(cache) { cache.put(key, palette) }
}

/**
 * 纯 Kotlin 轻量封面色彩量化器：
 * 将缩放后的像素按 12 色相桶加权统计（优先高饱和度、适中亮度像素），提取主色、辅色与点缀色，
 * 确保零额外依赖、毫秒级完成、且在灰度/纯黑/纯白封面下平滑回落至主题色。
 */
internal fun extractMusicCoverPalette(
    pixels: IntArray,
    fallbackPrimary: Color,
    fallbackSecondary: Color,
    fallbackAccent: Color,
): MusicCoverPalette {
    if (pixels.isEmpty()) return MusicCoverPalette(fallbackPrimary, fallbackSecondary, fallbackAccent)
    val bucketWeight = FloatArray(12)
    val bucketR = FloatArray(12)
    val bucketG = FloatArray(12)
    val bucketB = FloatArray(12)

    for (argb in pixels) {
        val a = (argb ushr 24) and 0xFF
        if (a < 128) continue
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val delta = mx - mn
        val l = (mx + mn) * 0.5f
        if (l < 0.08f || l > 0.94f) continue
        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
        if (s < 0.14f) continue
        val hueDeg = when {
            delta == 0f -> 0f
            mx == r -> 60f * (((g - b) / delta) % 6f)
            mx == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val idx = ((hueDeg / 30f).toInt()).coerceIn(0, 11)
        val lumaWeight = 1f - abs(l - 0.5f) * 1.4f
        val w = (0.35f + s * 1.65f) * lumaWeight.coerceAtLeast(0.2f)
        bucketWeight[idx] += w
        bucketR[idx] += r * w
        bucketG[idx] += g * w
        bucketB[idx] += b * w
    }

    val ranked = (0 until 12)
        .filter { bucketWeight[it] > 0.01f }
        .sortedByDescending { bucketWeight[it] }

    if (ranked.isEmpty()) return MusicCoverPalette(fallbackPrimary, fallbackSecondary, fallbackAccent)

    fun colorOf(idx: Int): Color {
        val w = bucketWeight[idx]
        return Color(
            red = (bucketR[idx] / w).coerceIn(0f, 1f),
            green = (bucketG[idx] / w).coerceIn(0f, 1f),
            blue = (bucketB[idx] / w).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }

    val primaryIdx = ranked.first()
    val primary = colorOf(primaryIdx)
    val secondaryIdx = ranked.firstOrNull { circularHueDistance(it, primaryIdx) >= 2 } ?: ranked.getOrNull(1)
    val secondary = secondaryIdx?.let(::colorOf) ?: fallbackSecondary
    val accentIdx = ranked.firstOrNull {
        it != primaryIdx && it != secondaryIdx && circularHueDistance(it, primaryIdx) >= 2
    } ?: ranked.getOrNull(2)
    val accent = accentIdx?.let(::colorOf) ?: fallbackAccent

    return MusicCoverPalette(primary, secondary, accent)
}

private fun circularHueDistance(a: Int, b: Int): Int {
    val diff = abs(a - b)
    return min(diff, 12 - diff)
}

/** 异步提取并缓存专辑封面动态色板，并受全局「界面定制 → 音乐封面动态取色策略」统一约束。 */
@Composable
internal fun rememberMusicCoverPalette(coverUrl: String, localUri: String = ""): MusicCoverPalette {
    val dynamicPolicy = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current?.config?.dynamicMediaAccent
        ?: com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT
    val fallbackPrimary = MaterialTheme.colorScheme.primary
    val fallbackSecondary = MaterialTheme.colorScheme.tertiary
    val fallbackAccent = MaterialTheme.colorScheme.secondary
    val fallback = remember(fallbackPrimary, fallbackSecondary, fallbackAccent) {
        MusicCoverPalette(fallbackPrimary, fallbackSecondary, fallbackAccent)
    }
    val context = LocalContext.current
    val cacheKey = coverUrl.ifBlank { localUri }
    var target by remember(cacheKey, dynamicPolicy) {
        mutableStateOf(
            if (dynamicPolicy == com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT && cacheKey.isNotBlank()) {
                MusicCoverPaletteCache.get(cacheKey) ?: fallback
            } else {
                fallback
            },
        )
    }

    LaunchedEffect(coverUrl, localUri, fallback, dynamicPolicy) {
        if (dynamicPolicy != com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT) {
            target = fallback
            return@LaunchedEffect
        }
        val resolvedUrl = coverUrl.ifBlank {
            if (localUri.startsWith("file:") || localUri.startsWith("content:")) {
                com.kiyori.runtime.player.resolveLocalMusicArtworkUri(context, localUri)
            } else {
                ""
            }
        }
        if (resolvedUrl.isBlank()) {
            target = fallback
            return@LaunchedEffect
        }
        MusicCoverPaletteCache.get(resolvedUrl)?.let {
            MusicCoverPaletteCache.put(cacheKey, it)
            target = it
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(resolvedUrl)
                    .size(48, 48)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request)
                val drawable = (result as? SuccessResult)?.drawable ?: return@runCatching null
                val bitmap = drawable.toBitmap(width = 32, height = 32, config = Bitmap.Config.ARGB_8888)
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                withContext(Dispatchers.Default) {
                    extractMusicCoverPalette(pixels, fallbackPrimary, fallbackSecondary, fallbackAccent)
                }
            }.getOrNull()
        }
        if (extracted != null) {
            MusicCoverPaletteCache.put(resolvedUrl, extracted)
            if (cacheKey.isNotBlank()) MusicCoverPaletteCache.put(cacheKey, extracted)
            target = extracted
        } else {
            target = fallback
        }
    }

    val p by animateColorAsState(target.primary, tween(780, easing = FastOutSlowInEasing), label = "palettePrimary")
    val s by animateColorAsState(target.secondary, tween(880, easing = FastOutSlowInEasing), label = "paletteSecondary")
    val a by animateColorAsState(target.accent, tween(980, easing = FastOutSlowInEasing), label = "paletteAccent")
    return MusicCoverPalette(p, s, a)
}

/**
 * 沉浸流体氛围渐变背景（受 AMLL / kunyin 启发，纯 Compose GPU 合成）：
 * 根据专辑封面动态三色生成 3 枚缓动流光球，播放时轻柔呼吸漂移，暂停/减动效时静止低耗电；
 * 明暗主题自动调节透明度，始终确保前景文字与歌词清晰可读。
 */
@Composable
internal fun MusicAuroraMeshBackdrop(
    palette: MusicCoverPalette,
    seed: String,
    enabled: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val dynamicPolicy = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current?.config?.dynamicMediaAccent
        ?: com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT
    if (!enabled || dynamicPolicy == com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy.OFF) return
    val reducedMotion = rememberKiyoriReducedMotion()
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val baseAlpha = if (isDark) 0.24f else 0.16f
    val hash = remember(seed) { abs(seed.hashCode()) }
    val phaseOffset = remember(hash) { (hash % 360) * (PI / 180.0).toFloat() }

    val phase = if (playing && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "musicAuroraMesh")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(22_000, easing = LinearEasing), RepeatMode.Restart),
            label = "auroraPhase",
        )
        animated + phaseOffset
    } else {
        phaseOffset
    }

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val radiusBase = size.minDimension

        val c1 = Offset(
            x = w * (0.24f + 0.12f * cos(phase)),
            y = h * (0.18f + 0.08f * sin(phase * 0.8f)),
        )
        val c2 = Offset(
            x = w * (0.78f + 0.11f * sin(phase * 0.7f + 1.3f)),
            y = h * (0.58f + 0.12f * cos(phase * 0.6f + 0.8f)),
        )
        val c3 = Offset(
            x = w * (0.36f + 0.14f * cos(phase * 0.5f + 2.6f)),
            y = h * (0.82f + 0.09f * sin(phase * 0.9f + 2.0f)),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.primary.copy(alpha = baseAlpha), Color.Transparent),
                center = c1,
                radius = radiusBase * 0.92f,
            ),
            radius = radiusBase * 0.92f,
            center = c1,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.secondary.copy(alpha = baseAlpha * 0.85f), Color.Transparent),
                center = c2,
                radius = radiusBase * 0.96f,
            ),
            radius = radiusBase * 0.96f,
            center = c2,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.accent.copy(alpha = baseAlpha * 0.68f), Color.Transparent),
                center = c3,
                radius = radiusBase * 0.82f,
            ),
            radius = radiusBase * 0.82f,
            center = c3,
        )
    }
}
