// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.data

import java.text.DecimalFormatSymbols
import java.util.Locale

/** CSV that spreadsheets open directly: with a decimal comma the columns are separated by semicolons. */
class Csv(private val locale: Locale = Locale.getDefault()) {
    private val separator = if (DecimalFormatSymbols.getInstance(locale).decimalSeparator == ',') ";" else ","

    fun row(vararg cells: Any): String = cells.joinToString(separator) { cell ->
        when (cell) {
            is Double -> String.format(locale, "%.5f", cell)
            is Float -> String.format(locale, "%.5f", cell)
            else -> cell.toString().let { if (it.contains(separator) || it.contains('"')) "\"" + it.replace("\"", "\"\"") + "\"" else it }
        }
    } + "\r\n"
}
