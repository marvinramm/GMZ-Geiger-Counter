// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.util

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

object Format {
    fun number(value: Long, locale: Locale = Locale.getDefault()): String = NumberFormat.getIntegerInstance(locale).format(value)

    fun decimal(value: Double, digits: Int, locale: Locale = Locale.getDefault()): String = String.format(locale, "%.${digits}f", value)

    /** "± 8 %", with one decimal below 1 %. */
    fun percent(fraction: Double, locale: Locale = Locale.getDefault()): String {
        val p = fraction * 100
        return if (p < 0.95) String.format(locale, "%.1f %%", p) else "${p.roundToInt()} %"
    }

    fun size(bytes: Long, locale: Locale = Locale.getDefault()): String = when {
        bytes < 1000 -> "$bytes B"
        bytes < 1_000_000 -> String.format(locale, if (bytes < 10_000) "%.1f kB" else "%.0f kB", bytes / 1e3)
        bytes < 1_000_000_000 -> String.format(locale, "%.1f MB", bytes / 1e6)
        else -> String.format(locale, "%.1f GB", bytes / 1e9)
    }

    /** "4:05" or "1:04:05". */
    fun duration(seconds: Long): String {
        val h = seconds / 3600
        val m = seconds / 60 % 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}
