// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Statistical uncertainty of the displayed count rate. The live packet doesn't contain it, so this follows the
 * averaging of the firmware (RateMeter.cpp): a fixed window, or an automatic one of up to 60 s that becomes short
 * when the rate changes suddenly.
 */
class Quality {
    private val seconds = ArrayDeque<Int>()
    private var window = 0

    /** Relative standard deviation (1 sigma) of the count rate, null without any pulse. */
    var error: Float? = null
        private set

    fun reset() {
        seconds.clear()
        window = 0
        error = null
    }

    /**
     * Until enough seconds have been received, the device has already averaged over a longer time than the app
     * knows about. [cpm] then tells how many pulses are in its window.
     */
    fun add(cps: Int, cpm: Long, averaging: Int) {
        seconds.addLast(cps)
        if (seconds.size > SLOW) seconds.removeFirst()
        val wanted = when (averaging) {
            1 -> FAST
            2 -> NORMAL
            3 -> SLOW
            else -> automatic()
        }
        window = wanted
        val pulses = if (seconds.size >= wanted) sum(wanted).toFloat() else cpm * wanted / 60f
        error = if (pulses >= 1f) 1f / sqrt(pulses) else null
    }

    private fun automatic(): Int {
        if (seconds.size <= 2 * FAST) return NORMAL
        val grown = if (window in FAST until NORMAL) window + 1 else NORMAL
        val base = minOf(grown, seconds.size)
        if (base <= 2 * FAST) return grown
        val recent = sum(FAST)
        val expected = (sum(base) - recent).toFloat() * FAST / (base - FAST)
        return if (abs(recent - expected) > 4 * sqrt(expected + 1) + 1) FAST else grown
    }

    private fun sum(count: Int): Int {
        var total = 0
        for (i in seconds.size - minOf(count, seconds.size) until seconds.size) total += seconds[i]
        return total
    }

    private companion object {
        const val FAST = 5
        const val NORMAL = 60
        const val SLOW = 180
    }
}
