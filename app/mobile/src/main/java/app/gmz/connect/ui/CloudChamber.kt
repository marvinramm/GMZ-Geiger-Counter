// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Particle tracks as in a cloud chamber: droplets along the path of a particle, which spread and fade. The web
 * interface of the device shows the same.
 */
@Stable
class CloudChamber internal constructor(private val random: Random = Random.Default) {
    private enum class Tint { ACCENT, INK, DENSE }

    /** Droplets: x, y from 0 to 1, and how far they drift apart, in dp. */
    private class Track(val x: FloatArray, val y: FloatArray, val dx: FloatArray, val dy: FloatArray, val thick: Float, val alpha: Float, val tint: Tint, val born: Long, val life: Long)

    private val tracks = ArrayList<Track>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val points = FloatArray(2 * MAX_DROPLETS)

    /** Time of the picture. Reading it while drawing draws again with every step. */
    private var now by mutableLongStateOf(0)

    val isEmpty get() = tracks.isEmpty()

    fun spawn(born: Long) {
        if (tracks.size >= MAX_TRACKS) return
        // Mostly electrons with winding paths, some short dense tracks of alpha particles, a few straight ones of muons
        val kind = random.nextFloat()
        val alpha = kind >= 0.72f && kind < 0.88f
        val muon = kind >= 0.88f
        val n = if (alpha) 34 else if (muon) MAX_DROPLETS else 60 + random.nextInt(60)
        val step = if (alpha) 0.0032f else if (muon) 0.009f else 0.0075f
        val curl = if (alpha) 0.004f else if (muon) 0f else 0.05f
        val thick = if (alpha) 2.2f else if (muon) 1.2f else 1.1f
        var angle = random.nextFloat() * 2 * PI.toFloat()
        var x = random.nextFloat()
        var y = random.nextFloat()
        if (muon) {
            x = 0.5f - cos(angle) * 0.6f
            y = 0.5f - sin(angle) * 0.6f
            angle += spread(0.5f)
        }
        var bend = 0f
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            bend = bend * 0.94f + spread(curl)
            angle += bend
            x += cos(angle) * step
            y += sin(angle) * step
            xs[i] = x + spread(0.004f * thick)
            ys[i] = y + spread(0.004f * thick)
        }
        val tint = if (alpha) Tint.DENSE else if (random.nextBoolean()) Tint.ACCENT else Tint.INK
        tracks += Track(xs, ys, FloatArray(n) { spread(9f) }, FloatArray(n) { spread(9f) }, thick, if (alpha) 0.95f else if (muon) 0.6f else 0.75f, tint, born, 1900 + random.nextLong(900))
    }

    /** Moves on to [time] and removes what has faded. */
    fun advance(time: Long) {
        tracks.removeAll { time - it.born >= it.life }
        now = time
    }

    fun DrawScope.drawTracks(accent: Color, ink: Color, dense: Color) {
        val time = now
        val dp = density
        drawIntoCanvas { canvas ->
            for (t in tracks) {
                val since = time - t.born
                if (since <= 0) continue
                val age = since / t.life.toFloat()
                val n = min(t.x.size, (since / GROW_MS * t.x.size).toInt())
                paint.color = (if (t.tint == Tint.ACCENT) accent else if (t.tint == Tint.INK) ink else dense).copy(alpha = t.alpha * (1 - age) * (1 - age)).toArgb()
                // Droplets of two sizes
                for (group in 0..1) {
                    var k = 0
                    for (i in group until n step 2) {
                        points[k++] = t.x[i] * size.width + t.dx[i] * age * dp
                        points[k++] = t.y[i] * size.height + t.dy[i] * age * dp
                    }
                    paint.strokeWidth = t.thick * (0.9f + 0.5f * group) * (1 + age * 1.5f) * dp
                    canvas.nativeCanvas.drawPoints(points, 0, k, paint)
                }
            }
        }
    }

    private fun spread(width: Float) = (random.nextFloat() - 0.5f) * width

    companion object {
        private const val MAX_TRACKS = 17
        private const val MAX_DROPLETS = 130
        private const val GROW_MS = 130f
    }
}

/** One track per pulse, spread over the second. [tick] changes with every new value of the device. */
@Composable
fun rememberCloudChamber(pulses: Int, tick: Long): CloudChamber {
    val chamber = remember { CloudChamber() }
    val animated = rememberAnimated()
    LaunchedEffect(tick) {
        if (!animated) return@LaunchedEffect
        val start = withFrameMillis { it }
        repeat(minOf(pulses, 14)) { chamber.spawn(start + Random.nextLong(900)) }
        while (!chamber.isEmpty) withFrameMillis(chamber::advance)
    }
    return chamber
}

/** Tracks from time to time, without a device. */
@Composable
fun rememberDriftingChamber(active: Boolean): CloudChamber {
    val chamber = remember { CloudChamber() }
    val animated = rememberAnimated()
    if (active && animated) {
        LaunchedEffect(Unit) {
            while (true) {
                chamber.spawn(withFrameMillis { it })
                delay(250 + Random.nextLong(900))
            }
        }
        LaunchedEffect(Unit) { while (true) withFrameMillis(chamber::advance) }
    }
    return chamber
}

@Composable
fun CloudChamberView(chamber: CloudChamber, accent: Color, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val ink = MaterialTheme.colorScheme.onSurface
    val dense = if (dark) PARTICLE else Color(0xFFD97706)
    Canvas(modifier) { with(chamber) { drawTracks(accent, ink, dense) } }
}
