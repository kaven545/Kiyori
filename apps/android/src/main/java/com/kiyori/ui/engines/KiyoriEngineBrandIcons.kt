package com.kiyori.ui.engines

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.EngineId
import com.kiyori.design.theme.KiyoriSurfaceTokens

/**
 * Source provenance classification for engine brand icons so UI and tests stay honest about
 * which engines have dedicated official product assets vs. vendor marks vs. monogram placeholders.
 */
internal enum class KiyoriEngineBrandIconKind {
    /** Dedicated official product asset shipped in `res/drawable*`. */
    OFFICIAL_PRODUCT_ICON,

    /** Verified upstream vendor mark representing the engine's provider (not a separate sub-product vector). */
    VERIFIED_VENDOR_MARK,

    /** Geometric typographic monogram placeholder when no verified official brand asset is bundled yet. */
    MONOGRAM_PLACEHOLDER,
}

/**
 * Canonical product identity metadata for a single [EngineId], shared across Engine Management,
 * Runtime Switcher, and the Model Picker Drawer.
 */
@Immutable
internal data class KiyoriEngineBrandSpec(
    val engineId: EngineId,
    val displayName: String,
    val providerName: String,
    val iconKind: KiyoriEngineBrandIconKind,
    val attributionNote: String,
    @DrawableRes val drawableRes: Int? = null,
    val monogramText: String? = null,
) {
    /** True strictly when a dedicated, verified official product asset exists in `res/drawable*`. */
    val isOfficialProductAsset: Boolean
        get() = iconKind == KiyoriEngineBrandIconKind.OFFICIAL_PRODUCT_ICON

    /** True when backed by a verified brand/vendor drawable rather than a monogram placeholder. */
    val hasVerifiedBrandDrawable: Boolean
        get() = drawableRes != null && iconKind != KiyoriEngineBrandIconKind.MONOGRAM_PLACEHOLDER
}

internal val allCanonicalEngineIds: List<EngineId> = listOf(
    EngineId.KIYORI,
    EngineId.CODEX,
    EngineId.ANTIGRAVITY,
    EngineId.DEEPSEEK_HARNESS,
)

private val kiyoriBrandSpec = KiyoriEngineBrandSpec(
    engineId = EngineId.KIYORI,
    displayName = "Kiyori",
    providerName = "Kiyori",
    iconKind = KiyoriEngineBrandIconKind.OFFICIAL_PRODUCT_ICON,
    attributionNote =
        "Official Kiyori app icon (res/drawable-nodpi/ic_kiyori_app_icon.png), rendered in original colors without tinting.",
    drawableRes = R.drawable.ic_kiyori_app_icon,
)

/**
 * Codex currently renders OpenAI's verified vendor mark (`res/drawable/ic_account_openai.xml`,
 * Simple Icons CC0) in clean adaptive monochrome foreground to represent Codex's provider until
 * a standalone official Codex product vector is sourced and bundled.
 */
private val codexBrandSpec = KiyoriEngineBrandSpec(
    engineId = EngineId.CODEX,
    displayName = "Codex",
    providerName = "OpenAI",
    iconKind = KiyoriEngineBrandIconKind.VERIFIED_VENDOR_MARK,
    attributionNote =
        "Verified OpenAI vendor mark (res/drawable/ic_account_openai.xml, Simple Icons CC0) representing Codex's provider until a standalone Codex product vector is sourced.",
    drawableRes = R.drawable.ic_account_openai,
)

/**
 * DeepSeek Harness renders DeepSeek's verified vendor mark (`res/drawable/ic_account_deepseek.xml`,
 * Simple Icons CC0) preserving its authentic brand blue (`#4D6BFE`) on a soft adaptive squircle.
 */
private val deepSeekHarnessBrandSpec = KiyoriEngineBrandSpec(
    engineId = EngineId.DEEPSEEK_HARNESS,
    displayName = "DeepSeek Harness",
    providerName = "DeepSeek",
    iconKind = KiyoriEngineBrandIconKind.VERIFIED_VENDOR_MARK,
    attributionNote =
        "Verified DeepSeek vendor mark (res/drawable/ic_account_deepseek.xml, Simple Icons CC0) representing DeepSeek Harness's provider in original brand color.",
    drawableRes = R.drawable.ic_account_deepseek,
)

/**
 * No verified official Antigravity brand vector exists in `res/drawable*` yet.
 * Rather than presenting a generic rocket icon (`Icons.Outlined.RocketLaunch`) as an official logo,
 * Antigravity explicitly uses a crisp geometric `AG` monogram placeholder until an official
 * vector asset is added to `res/drawable*`.
 */
private val antigravityBrandSpec = KiyoriEngineBrandSpec(
    engineId = EngineId.ANTIGRAVITY,
    displayName = "Antigravity",
    providerName = "Google",
    iconKind = KiyoriEngineBrandIconKind.MONOGRAM_PLACEHOLDER,
    attributionNote =
        "No verified official Antigravity brand vector is bundled in res/drawable* yet; renders an explicit geometric 'AG' monogram placeholder instead of a generic rocket icon.",
    drawableRes = null,
    monogramText = "AG",
)

internal val allKiyoriEngineBrandSpecs: List<KiyoriEngineBrandSpec> = listOf(
    kiyoriBrandSpec,
    codexBrandSpec,
    antigravityBrandSpec,
    deepSeekHarnessBrandSpec,
)

internal fun resolveKiyoriEngineBrandSpec(engineId: EngineId): KiyoriEngineBrandSpec =
    when (engineId) {
        EngineId.KIYORI -> kiyoriBrandSpec
        EngineId.CODEX -> codexBrandSpec
        EngineId.ANTIGRAVITY -> antigravityBrandSpec
        EngineId.DEEPSEEK_HARNESS -> deepSeekHarnessBrandSpec
        else -> {
            val monogram = engineId.value
                .filter(Char::isLetterOrDigit)
                .take(2)
                .uppercase()
                .ifBlank { "AI" }
            KiyoriEngineBrandSpec(
                engineId = engineId,
                displayName = engineId.value,
                providerName = engineId.value,
                iconKind = KiyoriEngineBrandIconKind.MONOGRAM_PLACEHOLDER,
                attributionNote = "Fallback geometric monogram placeholder for unmapped engine '${engineId.value}'.",
                drawableRes = null,
                monogramText = monogram,
            )
        }
    }

private val DeepSeekBrandBlue = Color(0xFF4D6BFE)

/**
 * Single canonical brand badge Composable for all Kiyori AI engines.
 *
 * - [EngineId.KIYORI]: original-color app icon (`R.drawable.ic_kiyori_app_icon`), un-tinted.
 * - [EngineId.CODEX]: verified OpenAI vendor mark in monochrome adaptive foreground (`onSurface`).
 * - [EngineId.DEEPSEEK_HARNESS]: verified DeepSeek vendor mark preserving brand color (`#4D6BFE`).
 * - [EngineId.ANTIGRAVITY]: honest geometric `AG` monogram badge until an official asset is bundled.
 */
@Composable
internal fun KiyoriEngineBrandIcon(
    engineId: EngineId,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    val spec = resolveKiyoriEngineBrandSpec(engineId)
    val cornerRadius = (size * 0.25f).coerceAtLeast(5.dp)
    val squircleShape = RoundedCornerShape(cornerRadius)

    when (engineId) {
        EngineId.KIYORI -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(squircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_kiyori_app_icon),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        EngineId.CODEX -> {
            val scheme = MaterialTheme.colorScheme
            Box(
                modifier = modifier
                    .size(size)
                    .clip(squircleShape)
                    .background(scheme.onSurface.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_account_openai),
                    contentDescription = null,
                    tint = scheme.onSurface,
                    modifier = Modifier.size(size * 0.68f),
                )
            }
        }

        EngineId.DEEPSEEK_HARNESS -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(squircleShape)
                    .background(DeepSeekBrandBlue.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_account_deepseek),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(size * 0.72f),
                )
            }
        }

        else -> {
            val scheme = MaterialTheme.colorScheme
            val density = LocalDensity.current
            // Convert directly from Dp so the geometric monogram never overflows the badge at high fontScale.
            val glyphFontSize = with(density) { (size * 0.42f).toSp() }
            Surface(
                modifier = modifier.size(size),
                shape = squircleShape,
                color = scheme.primaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(
                    width = KiyoriSurfaceTokens.outlineWidth,
                    color = scheme.primary.copy(alpha = 0.30f),
                ),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = spec.monogramText ?: "AG",
                        color = scheme.onPrimaryContainer,
                        fontSize = glyphFontSize,
                        lineHeight = glyphFontSize,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = (-0.4).sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
