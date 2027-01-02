package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.career.SalaryStepPoint
import com.fromsukong.everything.career.formatCompactBaht
import com.fromsukong.everything.ui.EverythingThemeTokens

/**
 * Quiet salary progression step line chart with dashed horizontal gridlines.
 * Numeric axis values are hidden until [revealed] is true.
 */
@Composable
fun SalaryStepChart(
    points: List<SalaryStepPoint>,
    revealed: Boolean,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) return
    val colors = EverythingThemeTokens.colors
    val minRaw = points.minOf { it.monthlySatang }
    val maxRaw = points.maxOf { it.monthlySatang }
    val pad = ((maxRaw - minRaw) / 5L).coerceAtLeast(maxRaw / 10L).coerceAtLeast(100_000L)
    val yMin = (minRaw - pad).coerceAtLeast(0L)
    val yMax = maxRaw + pad
    val yMid = yMin + (yMax - yMin) / 2L
    val yRange = (yMax - yMin).coerceAtLeast(1L)

    val topLabel = if (revealed) formatCompactBaht(yMax) else "•••"
    val midLabel = if (revealed) formatCompactBaht(yMid) else "•••"
    val lowLabel = if (revealed) formatCompactBaht(yMin) else "•••"

    val firstYear = points.first().effectiveDate.take(4)
    val lastYear = points.last().effectiveDate.take(4)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(108.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .width(44.dp)
                    .fillMaxHeight()
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = topLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
                Text(
                    text = midLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
                Text(
                    text = lowLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
            }
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()), 0f)
                val gridStroke = 1.dp.toPx()
                val topY = 8.dp.toPx()
                val bottomY = size.height - 8.dp.toPx()
                val plotHeight = (bottomY - topY).coerceAtLeast(1f)
                val midY = topY + plotHeight / 2f

                // Dashed horizontal gridlines.
                for (y in listOf(topY, midY, bottomY)) {
                    drawLine(
                        color = colors.line,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = gridStroke,
                        pathEffect = dashEffect,
                    )
                }

                fun yFor(satang: Long): Float {
                    val norm = (satang - yMin).toFloat() / yRange.toFloat()
                    return bottomY - (norm.coerceIn(0f, 1f) * plotHeight)
                }

                val leftX = 6.dp.toPx()
                val rightX = (size.width - 6.dp.toPx()).coerceAtLeast(leftX + 1f)
                val plotWidth = (rightX - leftX).coerceAtLeast(1f)
                val lineColor = if (revealed) colors.accent else colors.muted.copy(alpha = 0.55f)
                val stepPath = Path()
                val dotCenters = mutableListOf<Offset>()

                if (points.size == 1) {
                    val y = yFor(points[0].monthlySatang)
                    stepPath.moveTo(leftX, y)
                    stepPath.lineTo(rightX, y)
                    dotCenters.add(Offset(leftX + plotWidth / 2f, y))
                } else {
                    val stepX = plotWidth / (points.size - 1).toFloat()
                    points.forEachIndexed { index, point ->
                        val x = leftX + stepX * index.toFloat()
                        val y = yFor(point.monthlySatang)
                        if (index == 0) {
                            stepPath.moveTo(x, y)
                        } else {
                            val prevY = yFor(points[index - 1].monthlySatang)
                            stepPath.lineTo(x, prevY)
                            stepPath.lineTo(x, y)
                        }
                        dotCenters.add(Offset(x, y))
                    }
                }

                drawPath(
                    path = stepPath,
                    color = lineColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                dotCenters.forEachIndexed { index, center ->
                    val radius = if (index == dotCenters.lastIndex) 4.dp.toPx() else 2.5.dp.toPx()
                    drawCircle(color = lineColor, radius = radius, center = center)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 44.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = firstYear,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1,
            )
            if (lastYear != firstYear) {
                Text(
                    text = lastYear,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1,
                )
            }
        }
    }
}
