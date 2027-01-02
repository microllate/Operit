package com.ai.assistance.operit.ui.features.chat.components.style.input.agent

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun Modifier.outerDiffuseShadow(
    shape: Shape,
    spread: Dp,
    color: Color = Color.Black.copy(alpha = 0.025f),
    layers: Int = 5,
): Modifier =
    this.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val innerPath = outlineToPath(outline)
        val layerCount = layers.coerceAtLeast(1)
        val spreadPx = spread.toPx().coerceAtLeast(0f)

        onDrawWithContent {
            drawContent()
            if (spreadPx <= 0f || color.alpha <= 0f) return@onDrawWithContent

            clipPath(innerPath, clipOp = ClipOp.Difference) {
                when (outline) {
                    is Outline.Generic -> {
                        repeat(layerCount) { index ->
                            val ratio = (index + 1) / layerCount.toFloat()
                            val strokeWidth = spreadPx * ratio * 2f
                            val alpha = color.alpha * (1f - ratio).coerceAtLeast(0f)
                            if (strokeWidth > 0f && alpha > 0f) {
                                drawPath(
                                    path = outline.path,
                                    color = color.copy(alpha = alpha),
                                    style = Stroke(width = strokeWidth),
                                )
                            }
                        }
                    }

                    else -> {
                        repeat(layerCount) { index ->
                            val ratio = (index + 1) / layerCount.toFloat()
                            val expansion = spreadPx * ratio
                            val alpha = color.alpha * (1f - ratio).coerceAtLeast(0f)
                            if (alpha > 0f) {
                                drawPath(
                                    path = expandedOutlinePath(outline, expansion),
                                    color = color.copy(alpha = alpha),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

internal fun Modifier.topEdgeHighlight(
    shape: Shape,
    lineColor: Color,
    glowColor: Color,
    lineWidth: Dp = 1.dp,
    glowHeight: Dp = 12.dp,
): Modifier =
    this.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val innerPath = outlineToPath(outline)
        val lineWidthPx = lineWidth.toPx().coerceAtLeast(0f)
        val glowHeightPx = glowHeight.toPx().coerceAtLeast(0f)

        onDrawWithContent {
            drawContent()
            if ((lineColor.alpha <= 0f && glowColor.alpha <= 0f) || size.width <= 0f || size.height <= 0f) {
                return@onDrawWithContent
            }

            clipPath(innerPath) {
                if (glowColor.alpha > 0f && glowHeightPx > 0f) {
                    val glowLayers = 4
                    repeat(glowLayers) { index ->
                        val ratio = (index + 1) / glowLayers.toFloat()
                        val strokeWidth = lineWidthPx + glowHeightPx * ratio * 2f
                        val alpha = glowColor.alpha * (1f - ratio).coerceAtLeast(0f)
                        if (alpha <= 0f || strokeWidth <= 0f) return@repeat

                        when (outline) {
                            is Outline.Rounded -> {
                                drawRoundedTopEdge(
                                    roundRect = outline.roundRect,
                                    color = glowColor.copy(alpha = alpha),
                                    strokeWidth = strokeWidth,
                                )
                            }

                            else -> {
                                drawLine(
                                    color = glowColor.copy(alpha = alpha),
                                    start = Offset(0f, 0f),
                                    end = Offset(size.width, 0f),
                                    strokeWidth = strokeWidth,
                                )
                            }
                        }
                    }
                }
                if (lineColor.alpha > 0f && lineWidthPx > 0f) {
                    when (outline) {
                        is Outline.Rounded -> {
                            drawRoundedTopEdge(
                                roundRect = outline.roundRect,
                                color = lineColor,
                                strokeWidth = lineWidthPx,
                            )
                        }

                        else -> {
                            drawLine(
                                color = lineColor,
                                start = Offset(0f, 0f),
                                end = Offset(size.width, 0f),
                                strokeWidth = lineWidthPx,
                            )
                        }
                    }
                }
            }
        }
    }

private fun DrawScope.drawRoundedTopEdge(
    roundRect: RoundRect,
    color: Color,
    strokeWidth: Float,
) {
    val leftRadius = roundRect.topLeftCornerRadius.x.coerceAtLeast(0f)
    val rightRadius = roundRect.topRightCornerRadius.x.coerceAtLeast(0f)
    val y = roundRect.top
    val startX = roundRect.left + leftRadius
    val endX = roundRect.right - rightRadius

    if (endX > startX) {
        drawLine(
            color = color,
            start = Offset(startX, y),
            end = Offset(endX, y),
            strokeWidth = strokeWidth,
        )
    }

    if (leftRadius > 0f) {
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(roundRect.left, roundRect.top),
            size = Size(leftRadius * 2f, leftRadius * 2f),
            style = Stroke(width = strokeWidth),
        )
    }

    if (rightRadius > 0f) {
        drawArc(
            color = color,
            startAngle = 270f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(roundRect.right - rightRadius * 2f, roundRect.top),
            size = Size(rightRadius * 2f, rightRadius * 2f),
            style = Stroke(width = strokeWidth),
        )
    }
}

private fun outlineToPath(outline: Outline): Path =
    Path().apply {
        when (outline) {
            is Outline.Rectangle -> addRect(outline.rect)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Generic -> addPath(outline.path)
        }
    }

private fun expandedOutlinePath(outline: Outline, expansion: Float): Path =
    Path().apply {
        when (outline) {
            is Outline.Rectangle -> {
                addRect(
                    Rect(
                        left = outline.rect.left - expansion,
                        top = outline.rect.top - expansion,
                        right = outline.rect.right + expansion,
                        bottom = outline.rect.bottom + expansion,
                    ),
                )
            }

            is Outline.Rounded -> {
                val rounded = outline.roundRect
                addRoundRect(
                    RoundRect(
                        left = rounded.left - expansion,
                        top = rounded.top - expansion,
                        right = rounded.right + expansion,
                        bottom = rounded.bottom + expansion,
                        topLeftCornerRadius = expandCornerRadius(rounded.topLeftCornerRadius, expansion),
                        topRightCornerRadius = expandCornerRadius(rounded.topRightCornerRadius, expansion),
                        bottomRightCornerRadius = expandCornerRadius(rounded.bottomRightCornerRadius, expansion),
                        bottomLeftCornerRadius = expandCornerRadius(rounded.bottomLeftCornerRadius, expansion),
                    ),
                )
            }

            is Outline.Generic -> addPath(outline.path)
        }
    }

private fun expandCornerRadius(base: CornerRadius, expansion: Float): CornerRadius =
    CornerRadius(
        x = (base.x + expansion).coerceAtLeast(0f),
        y = (base.y + expansion).coerceAtLeast(0f),
    )
