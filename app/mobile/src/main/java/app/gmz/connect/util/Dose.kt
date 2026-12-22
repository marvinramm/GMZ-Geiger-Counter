// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.util

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/** A formatted number and its unit, so both can be drawn in different sizes. */
data class Quantity(val number: String, val unit: String) {
    /** With a space that never breaks, so the unit stays with its number. */
    override fun toString() = "$number\u00a0$unit"
}

/** Converts µSv to the unit the user has chosen and picks a suitable prefix. 1 µSv = 0.1 mRem. */
class DoseFormat(val rem: Boolean, private val locale: Locale = Locale.getDefault()) {

    fun dose(microSievert: Double): Quantity {
        val (value, unit) = scale(microSievert)
        return Quantity(number(value, if (rem) 3 else 2), unit)
    }

    fun rate(microSievertPerHour: Double): Quantity = dose(microSievertPerHour).let { it.copy(unit = it.unit + "/h") }

    fun dose(microSievert: Float) = dose(microSievert.toDouble())
    fun rate(microSievertPerHour: Float) = rate(microSievertPerHour.toDouble())

    /** Limits are round numbers: "30" and not "30.0". */
    fun limit(microSievert: Int): Quantity {
        val (value, unit) = scale(microSievert.toDouble())
        val format = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 4 }
        return Quantity(format.format(value), unit)
    }

    fun rateLimit(microSievertPerHour: Int): Quantity = limit(microSievertPerHour).let { it.copy(unit = it.unit + "/h") }

    /** Labels of the gauge in µSv/h or mRem/h: no more digits than necessary. */
    fun tick(microSievertPerHour: Double): String {
        val value = if (rem) microSievertPerHour / 10 else microSievertPerHour
        val digits = when {
            value == 0.0 || value >= 10 -> 0
            value >= 1 -> if (value % 1.0 < 0.001) 0 else 1
            else -> (1..5).firstOrNull { d -> abs(value * TENS[d] - Math.round(value * TENS[d])) < 0.001 * TENS[d] * value } ?: 3
        }
        return if (value >= 10_000) "${Math.round(value / 1000)}k" else String.format(locale, "%.${digits}f", value)
    }

    /** Conversion factor of a tube, e.g. "0.00573 µSv/h/CPM". */
    fun factor(value: Double): String {
        val shown = if (rem) value / 10 else value
        return String.format(locale, "%.${if (shown < 0.001) 6 else 5}f", shown) + "\u00a0" + (if (rem) "mRem/h/CPM" else "µSv/h/CPM")
    }

    private fun scale(microSievert: Double): Pair<Double, String> = if (rem) {
        val milli = microSievert / 10
        if (milli < 1000) milli to "mRem" else milli / 1000 to "Rem"
    } else when {
        microSievert < 1000 -> microSievert to "µSv"
        microSievert < 1_000_000 -> microSievert / 1000 to "mSv"
        else -> microSievert / 1_000_000 to "Sv"
    }

    private fun number(value: Double, small: Int): String {
        // Decided after rounding, so 9.996 becomes "10.0" and not "10.00"
        val digits = when {
            value < 9.995 -> small
            value < 99.95 -> 1
            else -> 0
        }
        return String.format(locale, "%.${digits}f", value)
    }

    private companion object {
        val TENS = doubleArrayOf(1.0, 10.0, 100.0, 1_000.0, 10_000.0, 100_000.0)
    }
}
