package com.fitpulse.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import kotlin.math.ceil

/**
 * Гистограмма. values: подпись -> значение.
 * labelEvery — показывать каждую N-ю подпись (при плотных подписях задай больше 1).
 */
@Composable
fun BarChart(
    values: List<Pair<String, Float>>,
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.primary,
    labelEvery: Int = 1,
    heightDp: Int = 170
) {
    if (values.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.fillMaxWidth().height(heightDp.dp)) {
        val padBottom = 20.dp.toPx()
        val padTop = 16.dp.toPx()
        val chartH = size.height - padBottom - padTop
        if (chartH <= 0f) return@Canvas
        val maxV = values.maxOf { it.second }.coerceAtLeast(0.0001f)
        val slot = size.width / values.size
        val barW = (slot * 0.55f).coerceAtMost(40.dp.toPx())

        values.forEachIndexed { i, item ->
            val x = slot * i + (slot - barW) / 2f
            val bh = chartH * (item.second / maxV)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, size.height - padBottom - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW * 0.18f)
            )
            if (labelEvery <= 1 || i % labelEvery == 0) {
                val layout = measurer.measure(item.first, TextStyle(fontSize = 10.sp, color = labelColor))
                drawText(
                    layout,
                    topLeft = Offset(x + barW / 2f - layout.size.width / 2f, size.height - padBottom + 4.dp.toPx())
                )
            }
        }
        val maxLayout = measurer.measure(ceil(maxV).toInt().toString(), TextStyle(fontSize = 10.sp, color = labelColor))
        drawText(maxLayout, topLeft = Offset(2f, 0f))
    }
}

/** Линейный график с градиентной заливкой и последним значением. */
@Composable
fun LineChart(
    points: List<Pair<String, Float>>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.tertiary,
    heightDp: Int = 170
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    if (points.size < 2) {
        Text("Недостаточно данных для графика", color = labelColor, fontSize = 13.sp)
        return
    }
    val measurer = rememberTextMeasurer()
    Canvas(modifier.fillMaxWidth().height(heightDp.dp)) {
        val padBottom = 20.dp.toPx()
        val padTop = 16.dp.toPx()
        val padL = 6.dp.toPx()
        val padR = 6.dp.toPx()
        val chartH = size.height - padBottom - padTop
        val chartW = size.width - padL - padR
        val maxV = points.maxOf { it.second }
        val minV = points.minOf { it.second }
        val span = (maxV - minV).coerceAtLeast(0.0001f)
        val stepX = chartW / (points.size - 1)

        fun py(v: Float) = padTop + chartH * (1f - (v - minV) / span)

        val line = Path()
        val fill = Path()
        points.forEachIndexed { i, p ->
            val x = padL + stepX * i
            val y = py(p.second)
            if (i == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, size.height - padBottom)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(padL + stepX * (points.size - 1), size.height - padBottom)
        fill.close()

        drawPath(
            fill,
            Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.0f)),
                startY = padTop,
                endY = size.height - padBottom
            )
        )
        drawPath(line, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

        points.forEachIndexed { i, p ->
            drawCircle(lineColor, radius = 3.dp.toPx(), center = Offset(padL + stepX * i, py(p.second)))
        }

        val firstL = measurer.measure(points.first().first, TextStyle(fontSize = 10.sp, color = labelColor))
        val lastL = measurer.measure(points.last().first, TextStyle(fontSize = 10.sp, color = labelColor))
        drawText(firstL, topLeft = Offset(padL, size.height - padBottom + 4.dp.toPx()))
        drawText(lastL, topLeft = Offset(size.width - padR - lastL.size.width, size.height - padBottom + 4.dp.toPx()))

        val lastVal = measurer.measure(Fmt.kg(points.last().second.toDouble()), TextStyle(fontSize = 11.sp, color = lineColor))
        drawText(lastVal, topLeft = Offset(size.width - padR - lastVal.size.width, 0f))
    }
}
