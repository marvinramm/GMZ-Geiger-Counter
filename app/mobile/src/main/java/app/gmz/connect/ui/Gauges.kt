// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.gmz.connect.protocol.Level
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

private const val START = 135f
private const val SWEEP = 270f

/** Smaller rings show no scale. */
val COMPACT_RING = 260.dp

private fun DrawScope.on(angle: Float, radius: Float): Offset {
    val a = angle * PI / 180
    return Offset(center.x + radius * cos(a).toFloat(), center.y + radius * sin(a).toFloat())
}

private fun DrawScope.arc(color: Color, radius: Float, from: Float, sweep: Float, width: Float, cap: StrokeCap = StrokeCap.Round) = drawArc(
    color, START + from * SWEEP, sweep * SWEEP, false, center - Offset(radius, radius), Size(2 * radius, 2 * radius), style = Stroke(width, cap = cap),
)

/** Position on a logarithmic scale from 0.01 µSv/h, so background radiation and an alarm are both readable. */
class RateScale(peak: Float) {
    val decades = max(5, ceil(log10(max(peak, 0.01f)) + 2.0).toInt())
    fun fraction(rate: Float): Float = if (rate <= MIN) 0f else ((log10(rate) - log10(MIN)) / decades).coerceIn(0f, 1f)
    val marks: List<Double> = List(decades + 1) { i -> var v = 0.01; repeat(i) { v *= 10 }; v }

    private companion object {
        const val MIN = 0.01f
    }
}

/** Dose rate as a ring with a logarithmic scale, the levels as a thin outer band, and a spark for every pulse. */
@Composable
fun RateRing(rate: Float, level: Level, alarmRate: Int, pulses: Int, tick: Long, label: (Double) -> String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scale = remember(rate > 1000, alarmRate) { RateScale(max(rate, 1000f)) }
    val fraction by animateFloatAsState(scale.fraction(rate), spring(Spring.DampingRatioLowBouncy, Spring.StiffnessLow), label = "rate")
    val levels = LocalLevels.current
    val color by animateColorAsState(levels.main(level), tween(500), label = "level")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.digits()
    val sparks = rememberSparks(pulses, tick)

    // Borders between the levels, the same as in the firmware
    val alarm = alarmRate.toFloat()
    val zones = listOf(Level.NORMAL to 0f, Level.ELEVATED to 0.3f, Level.HIGH to 3f, Level.ALARM to alarm, Level.DANGER to max(alarm, 100f))
        .filterIndexed { i, (_, from) -> i < 2 || from <= alarm || i == 4 }

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = size.minDimension * 0.062f
            val outer = size.minDimension / 2 - 14.dp.toPx()
            val radius = outer - 9.dp.toPx() - width / 2
            glow(color, radius)
            zones.forEachIndexed { i, (zone, from) ->
                val a = scale.fraction(from)
                val b = if (i == zones.lastIndex) 1f else scale.fraction(zones[i + 1].second)
                val gap = 0.004f
                if (b - a > 2 * gap) arc(levels.main(zone).copy(alpha = if (zone == level) 1f else 0.38f), outer, a + gap, b - a - 2 * gap, 3.5.dp.toPx(), StrokeCap.Butt)
            }
            progress(color, track, surface, radius, width, fraction)
            if (size.width >= COMPACT_RING.toPx()) for (mark in scale.marks) dialLabel(measurer, label(mark), style.copy(color = ink), radius - width / 2 - 15.dp.toPx(), scale.fraction(mark.toFloat()))
            for (s in sparks) drawSpark(s, color, outer)
        }
        content()
    }
}

/** A share of a limit as a ring. */
@Composable
fun ShareRing(share: Float, color: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val fraction by animateFloatAsState(share.coerceIn(0f, 1f), spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow), label = "share")
    val shown by animateColorAsState(color, tween(500), label = "color")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val surface = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.digits()
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = size.minDimension * 0.062f
            val radius = size.minDimension / 2 - 23.dp.toPx() - width / 2
            glow(shown, radius)
            progress(shown, track, surface, radius, width, fraction)
            if (size.width >= COMPACT_RING.toPx()) for (mark in listOf(0, 25, 50, 75, 100)) dialLabel(measurer, "$mark", style.copy(color = ink), radius - width / 2 - 15.dp.toPx(), mark / 100f)
        }
        content()
    }
}

/** The count rate of the last 60 seconds around a circle, like a clock: the newest second is the brightest bar. */
@Composable
fun CpmRing(cpm: List<Float>, second: Int, color: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val highest = max(10f, cpm.maxOrNull() ?: 0f)
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val outer = size.minDimension / 2 - 16.dp.toPx()
            val inner = outer * 0.76f
            glow(color, inner)
            val width = (2 * PI * inner / 60 * 0.5).toFloat()
            for (i in 0 until 60) {
                val age = Math.floorMod(second - i, 60)
                val angle = i * 6f - 90
                drawLine(track, on(angle, inner), on(angle, inner + width * 0.2f), width, StrokeCap.Round)
                val n = cpm.getOrNull(cpm.size - 1 - age) ?: continue
                if (n <= 0f) continue
                drawLine(color.copy(alpha = 1f - 0.72f * age / 60), on(angle, inner), on(angle, inner + (outer - inner) * n / highest), width, StrokeCap.Round)
            }
        }
        content()
    }
}

private fun DrawScope.glow(color: Color, radius: Float) = drawCircle(
    Brush.radialGradient(0f to color.copy(alpha = 0.16f), 0.7f to color.copy(alpha = 0.06f), 1f to Color.Transparent, center = center, radius = radius * 1.08f),
    radius * 1.08f,
)

private fun DrawScope.progress(color: Color, track: Color, surface: Color, radius: Float, width: Float, fraction: Float) {
    arc(track, radius, 0f, 1f, width)
    if (fraction > 0.002f) {
        // Brightens towards the end. The gradient starts at the right, so it is turned to the start of the ring.
        val soft = lerp(color, surface, 0.45f)
        rotate(START) {
            drawArc(
                Brush.sweepGradient(0f to soft, fraction * SWEEP / 360 to color, 0.93f to color, 0.94f to soft, 1f to soft, center = center),
                0f, fraction * SWEEP, false, center - Offset(radius, radius), Size(2 * radius, 2 * radius), style = Stroke(width, cap = StrokeCap.Round),
            )
        }
    }
    // The particle of the logo
    val end = on(START + fraction * SWEEP, radius)
    drawCircle(surface, width * 0.78f, end)
    drawCircle(color, width * 0.78f, end, style = Stroke(width * 0.24f))
    drawCircle(PARTICLE, width * 0.38f, end)
}

private fun DrawScope.dialLabel(measurer: TextMeasurer, text: String, style: TextStyle, radius: Float, fraction: Float) {
    val layout = measurer.measure(text, style)
    val at = on(START + fraction * SWEEP, radius)
    drawText(layout, topLeft = at - Offset(layout.size.width / 2f, layout.size.height / 2f))
}

internal val PARTICLE = Color(0xFFFDE68A)

private class Spark(val angle: Float, val born: Long, val speed: Float) {
    var age by mutableLongStateOf(-1)
}

private fun DrawScope.drawSpark(spark: Spark, color: Color, outer: Float) {
    if (spark.age < 0) return
    val t = spark.age / SPARK_MS.toFloat()
    val distance = outer - 6.dp.toPx() + (20.dp.toPx() * spark.speed) * (1 - (1 - t) * (1 - t))
    drawCircle(color.copy(alpha = (1 - t).coerceIn(0f, 1f) * 0.9f), 2.2.dp.toPx() * (1 - t * 0.5f), on(spark.angle, distance))
}

private const val SPARK_MS = 750L

/** False if animations are switched off in Android. */
@Composable
internal fun rememberAnimated(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0 }
}

/** One spark per pulse, spread over the second. */
@Composable
private fun rememberSparks(pulses: Int, tick: Long): List<Spark> {
    val animated = rememberAnimated()
    val sparks = remember { mutableStateListOf<Spark>() }
    LaunchedEffect(tick) {
        if (!animated || pulses == 0) return@LaunchedEffect
        val start = withFrameMillis { it }
        repeat(minOf(pulses, 40)) { sparks.add(Spark(Random.nextFloat() * 360, start + Random.nextLong(900), 0.5f + Random.nextFloat() * 0.5f)) }
        while (sparks.isNotEmpty()) {
            withFrameMillis { now ->
                for (s in sparks) s.age = now - s.born
                sparks.removeAll { it.age > SPARK_MS }
            }
        }
    }
    return sparks
}
