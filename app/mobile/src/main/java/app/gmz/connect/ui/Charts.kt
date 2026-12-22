// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.gmz.connect.protocol.Level
import app.gmz.connect.util.Format
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 12.5 between 0 and 25, otherwise whole numbers. */
fun cpmTick(value: Double, locale: Locale) = if (value < 100 && value % 1.0 != 0.0) Format.decimal(value, 1, locale) else Format.number(value.roundToLong(), locale)

/** The next round number above a value: 1, 2, 2.5, 5 or 10 times a power of ten. */
fun niceCeiling(value: Double): Double {
    if (value <= 0) return 1.0
    val power = 10.0.pow(floor(log10(value)))
    return listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * power >= value * 0.9999 } * power
}

/**
 * One series over time. [slots] is the number of values that fill the width; the newest value is at the right.
 * Touching the chart shows a single value.
 */
@Composable
fun TimeChart(
    values: List<Float>,
    slots: Int,
    color: Color,
    description: String,
    axis: (value: Double, top: Double) -> String,
    detail: (index: Int, value: Float) -> String,
    start: String,
    end: String,
    modifier: Modifier = Modifier,
    limit: Float? = null,
    least: Double = 0.0,
) {
    val shown = if (values.size > slots) values.takeLast(slots) else values
    val top = niceCeiling(maxOf((shown.maxOrNull() ?: 0f).toDouble() * 1.12, least))
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val inverse = MaterialTheme.colorScheme.inverseSurface
    val onInverse = MaterialTheme.colorScheme.inverseOnSurface
    val danger = LocalLevels.current.main(Level.ALARM)
    val measurer = rememberTextMeasurer()
    val small = MaterialTheme.typography.labelSmall.digits()
    val strong = MaterialTheme.typography.labelLarge.digits()
    var touch by remember { mutableStateOf<Float?>(null) }

    Canvas(
        modifier.semantics { contentDescription = description }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                touch = down.position.x
                horizontalDrag(down.id) { touch = it.position.x }
                touch = null
            }
        },
    ) {
        val labels = listOf(0.0, 0.5, 1.0).map { measurer.measure(axis(top * it, top), small.copy(color = ink)) }
        val left = labels.maxOf { it.size.width } + 8.dp.toPx()
        val textHeight = labels[0].size.height
        val area = Size(size.width - left - 6.dp.toPx(), size.height - textHeight * 1.5f - 6.dp.toPx())
        val bottom = 6.dp.toPx() + area.height
        fun x(i: Int) = left + area.width * (slots - shown.size + i) / (slots - 1).coerceAtLeast(1)
        fun y(v: Double) = bottom - area.height * (v / top).toFloat()

        listOf(0.0, 0.5, 1.0).forEachIndexed { i, share ->
            val at = y(top * share)
            drawLine(grid, Offset(left, at), Offset(size.width, at), 1.dp.toPx())
            drawText(labels[i], topLeft = Offset(left - 8.dp.toPx() - labels[i].size.width, (at - textHeight / 2f).coerceAtLeast(0f)))
        }
        val from = measurer.measure(start, small.copy(color = ink))
        val to = measurer.measure(end, small.copy(color = ink))
        drawText(from, topLeft = Offset(left, size.height - textHeight))
        drawText(to, topLeft = Offset(size.width - to.size.width, size.height - textHeight))

        if (limit != null && limit <= top) {
            val at = y(limit.toDouble())
            drawLine(danger, Offset(left, at), Offset(size.width, at), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
        }
        if (shown.size < 2) return@Canvas

        val line = Path()
        shown.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(0), y(v.toDouble())) else line.lineTo(x(i), y(v.toDouble())) }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(shown.lastIndex), bottom)
            lineTo(x(0), bottom)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0.02f)), y(top), bottom))
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        val picked = touch?.let { t -> ((t - left) / area.width * (slots - 1) - (slots - shown.size)).roundToInt().coerceIn(0, shown.lastIndex) }
        val i = picked ?: shown.lastIndex
        val at = Offset(x(i), y(shown[i].toDouble()))
        if (picked != null) drawLine(ink, Offset(at.x, y(top)), Offset(at.x, bottom), 1.dp.toPx())
        drawCircle(surface, 6.dp.toPx(), at)
        drawCircle(color, 4.dp.toPx(), at)
        if (picked != null) {
            val text = measurer.measure(detail(i - shown.size + 1, shown[i]), strong.copy(color = onInverse))
            val pad = 10.dp.toPx()
            val box = Size(text.size.width + 2 * pad, text.size.height + pad)
            val corner = Offset((at.x - box.width / 2).coerceIn(left, size.width - box.width), 0f)
            drawRoundRect(inverse, corner, box, CornerRadius(10.dp.toPx()))
            drawText(text, topLeft = corner + Offset(pad, pad / 2))
        }
    }
}
