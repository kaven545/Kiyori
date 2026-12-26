package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtLeast
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
import kotlin.math.max

private const val CANVAS_SINGLE_LINE_TEXT_LIMIT = 160

@Composable
internal fun CanvasToolSummaryRow(
    toolName: String,
    summary: String,
    semanticDescription: String,
    leadingIcon: ImageVector,
    titleColor: Color,
    summaryColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val iconPainter = rememberVectorPainter(leadingIcon)
    val chevronPainter = rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight)
    val surfaceFill = com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill
    val surfaceBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
    val chevronTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val titleStyle = MaterialTheme.typography.labelMedium.copy(
        color = titleColor,
        fontWeight = FontWeight.SemiBold,
    )
    val summaryStyle = MaterialTheme.typography.bodySmall.copy(color = summaryColor)
    val measuredSummary = remember(summary) { summary.toCanvasSingleLineText() }
    val interactionSource = remember { MutableInteractionSource() }
    val clickableModifier =
        if (onClick != null) {
            Modifier
                .semantics {
                    contentDescription = semanticDescription
                    role = Role.Button
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onClick,
                )
        } else {
            Modifier.semantics { contentDescription = semanticDescription }
        }

    BoxWithConstraints(modifier = modifier.fillMaxWidth().then(clickableModifier)) {
        val widthPx = with(density) { maxWidth.roundToPx() }.fastCoerceAtLeast(1)
        val outerVerticalPx = with(density) { 2.dp.roundToPx() }
        val horizontalPadPx = with(density) { 10.dp.roundToPx() }
        val innerVerticalPadPx = with(density) { 7.dp.roundToPx() }
        val cornerRadiusPx = with(density) { 10.dp.toPx() }
        val borderWidthPx = with(density) { 0.8.dp.toPx() }
        val iconSizePx = with(density) { 16.dp.roundToPx().toFloat() }
        val chevronSizePx = if (onClick != null) with(density) { 15.dp.roundToPx().toFloat() } else 0f
        val gap1Px = with(density) { 8.dp.roundToPx().toFloat() }
        val gap2Px = with(density) { 8.dp.roundToPx().toFloat() }
        val titleMinWidthPx = with(density) { 64.dp.roundToPx() }
        val titleMaxWidthPx = (widthPx - with(density) { 76.dp.roundToPx() }).coerceAtLeast(1)

        val unconstrainedTitleLayout =
            remember(toolName, titleStyle, textMeasurer) {
                textMeasurer.measure(
                    text = AnnotatedString(toolName),
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        val titleWidthPx =
            unconstrainedTitleLayout.size.width
                .coerceAtLeast(titleMinWidthPx)
                .coerceAtMost(titleMaxWidthPx)
        val titleLayout =
            remember(toolName, titleStyle, textMeasurer, titleWidthPx) {
                textMeasurer.measure(
                    text = AnnotatedString(toolName),
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = titleWidthPx),
                )
            }

        val trailingReservePx = if (onClick != null) (chevronSizePx + gap1Px).toInt() else 0
        val summaryMaxWidth =
            (widthPx - horizontalPadPx * 2 - iconSizePx.toInt() - gap1Px.toInt() - titleWidthPx - gap2Px.toInt() - trailingReservePx)
                .fastCoerceAtLeast(0)
        val summaryLayout =
            remember(measuredSummary, summaryStyle, textMeasurer, summaryMaxWidth) {
                textMeasurer.measure(
                    text = AnnotatedString(measuredSummary),
                    style = summaryStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = summaryMaxWidth),
                )
            }

        val contentHeightPx =
            max(
                with(density) { 30.dp.roundToPx() },
                max(titleLayout.size.height, summaryLayout.size.height),
            )
        val cardHeightPx = contentHeightPx + innerVerticalPadPx * 2
        val totalHeightPx = cardHeightPx + outerVerticalPx * 2

        Canvas(
            modifier = Modifier.fillMaxWidth().height(with(density) { totalHeightPx.toDp() })
        ) {
            val cardTop = outerVerticalPx.toFloat()
            val cardSize = Size(size.width, cardHeightPx.toFloat())
            val radius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            drawRoundRect(
                color = surfaceFill,
                topLeft = Offset(0f, cardTop),
                size = cardSize,
                cornerRadius = radius,
            )
            drawRoundRect(
                color = surfaceBorder,
                topLeft = Offset(0f, cardTop),
                size = cardSize,
                cornerRadius = radius,
                style = Stroke(width = borderWidthPx),
            )

            val contentTop = cardTop + innerVerticalPadPx.toFloat()
            val iconLeft = horizontalPadPx.toFloat()
            val iconTop = contentTop + (contentHeightPx - iconSizePx) / 2f
            translate(left = iconLeft, top = iconTop) {
                with(iconPainter) {
                    draw(
                        size = Size(iconSizePx, iconSizePx),
                        colorFilter = ColorFilter.tint(titleColor),
                    )
                }
            }

            val titleX = iconLeft + iconSizePx + gap1Px
            val titleY = contentTop + (contentHeightPx - titleLayout.size.height) / 2f
            drawText(titleLayout, topLeft = Offset(titleX, titleY))

            val summaryX = titleX + titleWidthPx + gap2Px
            val summaryY = contentTop + (contentHeightPx - summaryLayout.size.height) / 2f
            drawText(summaryLayout, topLeft = Offset(summaryX, summaryY))

            if (onClick != null) {
                val chevronLeft = size.width - horizontalPadPx - chevronSizePx
                val chevronTop = contentTop + (contentHeightPx - chevronSizePx) / 2f
                translate(left = chevronLeft, top = chevronTop) {
                    with(chevronPainter) {
                        draw(
                            size = Size(chevronSizePx, chevronSizePx),
                            colorFilter = ColorFilter.tint(chevronTint),
                        )
                    }
                }
            }
        }
    }
}

private fun String.toCanvasSingleLineText(): String {
    val normalized = replace('\r', ' ').replace('\n', ' ').trim()
    return if (normalized.length <= CANVAS_SINGLE_LINE_TEXT_LIMIT) {
        normalized
    } else {
        normalized.take(CANVAS_SINGLE_LINE_TEXT_LIMIT) + "..."
    }
}

@Composable
internal fun CanvasToolResultRow(
    summary: String,
    isSuccess: Boolean,
    semanticDescription: String,
    modifier: Modifier = Modifier,
    emphasizeSummary: Boolean = false,
    onClick: (() -> Unit)? = null,
    onCopyClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val arrowPainter = rememberVectorPainter(Icons.Default.SubdirectoryArrowRight)
    val statusPainter =
        rememberVectorPainter(
            if (isSuccess) {
                Icons.Default.Check
            } else {
                Icons.Outlined.Close
            }
        )
    val copyPainter = rememberVectorPainter(Icons.Outlined.ContentCopy)
    val summaryColor =
        if (isSuccess) {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
        }
    val summaryStyle =
        MaterialTheme.typography.bodySmall.copy(
            color = summaryColor,
        )
    val leadingTint =
        if (isSuccess) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
        }
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val statusBadgeBg =
        if (isSuccess) greenColors.container else MaterialTheme.colorScheme.errorContainer
    val statusTint =
        if (isSuccess) greenColors.icon else MaterialTheme.colorScheme.onErrorContainer
    val connectorColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val copyTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val rowInteractionSource = remember { MutableInteractionSource() }
    val copyInteractionSource = remember { MutableInteractionSource() }
    val rowModifier =
        if (onClick != null) {
            Modifier
                .semantics {
                    contentDescription = semanticDescription
                    role = Role.Button
                }
                .indication(rowInteractionSource, ripple())
                .clickable(
                    interactionSource = rowInteractionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                )
        } else {
            Modifier.semantics { contentDescription = semanticDescription }
        }

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxWidth()
                .then(rowModifier)
    ) {
        val widthPx = with(density) { maxWidth.roundToPx() }.fastCoerceAtLeast(1)
        val startPaddingPx = with(density) { 24.dp.roundToPx() }
        val endPaddingPx = with(density) { 16.dp.roundToPx() }
        val verticalPaddingPx = with(density) { 2.dp.roundToPx() }
        val arrowSizePx = with(density) { 18.dp.roundToPx().toFloat() }
        val statusSizePx = with(density) { 14.dp.roundToPx().toFloat() }
        val gapPx = with(density) { 8.dp.roundToPx().toFloat() }
        val trailingSlotPx = if (onCopyClick != null) with(density) { 24.dp.roundToPx() } else 0
        val trailingIconPx = with(density) { 14.dp.roundToPx().toFloat() }

        val summaryWidthPx =
            (widthPx - startPaddingPx - endPaddingPx - arrowSizePx.toInt() - gapPx.toInt() -
                statusSizePx.toInt() - gapPx.toInt() - trailingSlotPx)
                .fastCoerceAtLeast(0)
        val summaryLayout =
            remember(summary, summaryStyle, textMeasurer, summaryWidthPx) {
                textMeasurer.measure(
                    text = AnnotatedString(summary),
                    style = summaryStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = summaryWidthPx),
                )
            }

        val contentHeightPx =
            max(
                max(arrowSizePx.toInt(), statusSizePx.toInt()),
                max(summaryLayout.size.height, trailingSlotPx),
            )
        val totalHeightPx = verticalPaddingPx * 2 + contentHeightPx
        val trailingStartPx = widthPx - endPaddingPx - trailingSlotPx

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(with(density) { totalHeightPx.toDp() })
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                val contentTop = verticalPaddingPx.toFloat()
                val railX = startPaddingPx.toFloat() + arrowSizePx / 2f
                drawLine(
                    color = connectorColor,
                    start = Offset(railX, 0f),
                    end = Offset(railX, size.height),
                    strokeWidth = 1.5.dp.toPx()
                )

                val badgeCenterX = startPaddingPx + arrowSizePx + gapPx + statusSizePx / 2f
                val badgeCenterY = contentTop + contentHeightPx / 2f
                drawCircle(
                    color = statusBadgeBg,
                    radius = statusSizePx * 0.68f,
                    center = Offset(badgeCenterX, badgeCenterY)
                )

                val statusLeft = badgeCenterX - statusSizePx * 0.42f
                val statusTop = badgeCenterY - statusSizePx * 0.42f
                translate(left = statusLeft, top = statusTop) {
                    with(statusPainter) {
                        draw(
                            size = Size(statusSizePx * 0.84f, statusSizePx * 0.84f),
                            colorFilter = ColorFilter.tint(statusTint),
                        )
                    }
                }

                val textX = badgeCenterX + statusSizePx * 0.68f + gapPx
                val textY = contentTop + (contentHeightPx - summaryLayout.size.height) / 2f
                drawText(summaryLayout, topLeft = Offset(textX, textY))

                if (onCopyClick != null) {
                    val copyLeft = widthPx - endPaddingPx - trailingSlotPx + (trailingSlotPx - trailingIconPx) / 2f
                    val copyTop = contentTop + (contentHeightPx - trailingIconPx) / 2f
                    translate(left = copyLeft, top = copyTop) {
                        with(copyPainter) {
                            draw(
                                size = Size(trailingIconPx, trailingIconPx),
                                colorFilter = ColorFilter.tint(copyTint),
                            )
                        }
                    }
                }
            }

            if (onCopyClick != null && trailingSlotPx > 0) {
                Box(
                    modifier =
                        Modifier
                            .offset(x = with(density) { trailingStartPx.toDp() })
                            .width(with(density) { trailingSlotPx.toDp() })
                            .fillMaxHeight()
                            .semantics {
                                contentDescription = "$semanticDescription, copy"
                                role = Role.Button
                            }
                            .indication(copyInteractionSource, ripple(bounded = false))
                            .clickable(
                                interactionSource = copyInteractionSource,
                                indication = null,
                                role = Role.Button,
                                onClick = onCopyClick,
                            )
                )
            }
        }
    }
}

@Composable
internal fun CanvasStatusCard(
    text: String,
    textColor: Color,
    backgroundColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.bodySmall.copy(color = textColor)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthPx = with(density) { maxWidth.roundToPx() }.fastCoerceAtLeast(1)
        val horizontalPaddingPx = with(density) { 12.dp.roundToPx() }
        val verticalPaddingPx = with(density) { 12.dp.roundToPx() }
        val outerVerticalPx = with(density) { 4.dp.roundToPx() }
        val cornerRadiusPx = with(density) { 8.dp.toPx() }
        val borderWidthPx = with(density) { 1.dp.toPx() }

        val textLayout =
            remember(text, textStyle, textMeasurer, widthPx, horizontalPaddingPx) {
                textMeasurer.measure(
                    text = AnnotatedString(text),
                    style = textStyle,
                    constraints = Constraints(maxWidth = (widthPx - horizontalPaddingPx * 2).fastCoerceAtLeast(0)),
                )
            }
        val cardHeightPx = textLayout.size.height + verticalPaddingPx * 2
        val totalHeightPx = cardHeightPx + outerVerticalPx * 2

        Canvas(modifier = Modifier.fillMaxWidth().height(with(density) { totalHeightPx.toDp() })) {
            val cardTop = outerVerticalPx.toFloat()
            drawRoundRect(
                color = backgroundColor,
                topLeft = Offset(0f, cardTop),
                size = Size(size.width, cardHeightPx.toFloat()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
            )
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(0f, cardTop),
                size = Size(size.width, cardHeightPx.toFloat()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
                style = Stroke(width = borderWidthPx),
            )

            drawText(
                textLayout,
                topLeft = Offset(horizontalPaddingPx.toFloat(), cardTop + verticalPaddingPx),
            )
        }
    }
}

@Composable
internal fun CanvasWarningStatusRow(
    summaryText: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val barColor = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    val textColor = MaterialTheme.colorScheme.error.copy(alpha = 0.9f)
    val textStyle = MaterialTheme.typography.bodySmall.copy(color = textColor)
    val interactionSource = remember { MutableInteractionSource() }
    val clickableModifier =
        if (onClick != null) {
            Modifier
                .semantics { role = Role.Button }
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onClick,
                )
        } else {
            Modifier
        }

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxWidth()
                .then(clickableModifier)
    ) {
        val widthPx = with(density) { maxWidth.roundToPx() }.fastCoerceAtLeast(1)
        val barWidthPx = with(density) { 2.dp.toPx() }
        val barHeightPx = with(density) { 16.dp.toPx() }
        val gapPx = with(density) { 8.dp.roundToPx().toFloat() }
        val verticalPaddingPx = with(density) { 6.dp.roundToPx() }
        val cornerRadiusPx = with(density) { 999.dp.toPx() }

        val textLayout =
            remember(summaryText, textStyle, textMeasurer, widthPx, gapPx, barWidthPx) {
                textMeasurer.measure(
                    text = AnnotatedString(summaryText),
                    style = textStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints =
                        Constraints(
                            maxWidth =
                                (widthPx - barWidthPx.toInt() - gapPx.toInt()).fastCoerceAtLeast(0)
                        ),
                )
            }

        val contentHeightPx = max(barHeightPx.toInt(), textLayout.size.height)
        val totalHeightPx = verticalPaddingPx * 2 + contentHeightPx

        Canvas(modifier = Modifier.fillMaxWidth().height(with(density) { totalHeightPx.toDp() })) {
            val top = verticalPaddingPx.toFloat()
            val barTop = top + (contentHeightPx - barHeightPx) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(0f, barTop),
                size = Size(barWidthPx, barHeightPx),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
            )

            drawText(
                textLayout,
                topLeft = Offset(barWidthPx + gapPx, top + (contentHeightPx - textLayout.size.height) / 2f),
            )
        }
    }
}
