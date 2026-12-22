// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import app.gmz.connect.data.Csv
import app.gmz.connect.ui.columns
import app.gmz.connect.ui.condense
import app.gmz.connect.ui.cpmTick
import app.gmz.connect.ui.logValues
import app.gmz.connect.ui.niceCeiling
import app.gmz.connect.ui.plainNotes
import app.gmz.connect.util.DoseFormat
import app.gmz.connect.util.Format
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormatTest {
    private val sievert = DoseFormat(rem = false, Locale.ENGLISH)
    private val rem = DoseFormat(rem = true, Locale.ENGLISH)

    @Test
    fun `sievert values get a suitable prefix`() {
        assertEquals("0.00\u00a0µSv", sievert.dose(0.0).toString())
        assertEquals("0.12\u00a0µSv/h", sievert.rate(0.1234).toString())
        assertEquals("10.0\u00a0µSv/h", sievert.rate(9.996).toString())
        assertEquals("99.9\u00a0µSv/h", sievert.rate(99.94).toString())
        assertEquals("100\u00a0µSv/h", sievert.rate(99.96).toString())
        assertEquals("1.50\u00a0mSv", sievert.dose(1_500.0).toString())
        assertEquals("2.00\u00a0Sv/h", sievert.rate(2_000_000.0).toString())
        assertEquals("30\u00a0µSv/h", sievert.rateLimit(30).toString())
        assertEquals("1,5\u00a0mSv", DoseFormat(false, Locale.GERMANY).limit(1_500).toString())
        assertEquals("0.1\u00a0mRem", rem.limit(1).toString())
        assertEquals("0,12\u00a0µSv/h", DoseFormat(false, Locale.GERMANY).rate(0.1234).toString())
    }

    @Test
    fun `1 µSv is 0,1 mRem`() {
        assertEquals("0.012\u00a0mRem/h", rem.rate(0.12).toString())
        assertEquals("1.000\u00a0mRem", rem.dose(10.0).toString())
        assertEquals("150\u00a0mRem", rem.dose(1_500.0).toString())
        assertEquals("1.000\u00a0Rem", rem.dose(10_000.0).toString())
        assertEquals("0.00573\u00a0µSv/h/CPM", sievert.factor(0.005732))
        assertEquals("0.000573\u00a0mRem/h/CPM", rem.factor(0.005732))
    }

    @Test
    fun `labels have no more digits than necessary`() {
        assertEquals(listOf("0.01", "0.1", "1", "1000"), listOf(0.01, 0.1, 1.0, 1000.0).map(sievert::tick))
        assertEquals(listOf("0.001", "0.1"), listOf(0.01, 1.0).map(rem::tick))
        assertEquals(listOf("0", "12.5", "25", "1,000"), listOf(0.0, 12.5, 25.0, 1000.0).map { cpmTick(it, Locale.ENGLISH) })
    }

    @Test
    fun `log columns are aligned`() {
        assertEquals("Time      CPM       Dose", columns("Time\t CPM\tDose\t"))
        assertEquals("10        24        0,135", columns("10\t24\t 0,135\r"))
        assertEquals("Time unit: s", columns("Time unit: s\r"))
    }

    @Test
    fun `chart limits are round and above the values`() {
        for (v in listOf(0.0, 0.07, 0.13, 0.2, 0.9, 3.0, 31.0, 99.0, 1234.0)) {
            val top = niceCeiling(v)
            assert(top > 0 && top >= v) { "$v -> $top" }
            assert(v < 0.2 || top <= v * 2.6) { "$v -> $top" }
        }
    }

    @Test
    fun `durations, sizes and percent`() {
        assertEquals("0:05", Format.duration(5))
        assertEquals("1:04:05", Format.duration(3845))
        assertEquals("999 B", Format.size(999, Locale.ENGLISH))
        assertEquals("1.5 kB", Format.size(1_500, Locale.ENGLISH))
        assertEquals("1.2 MB", Format.size(1_234_567, Locale.ENGLISH))
        assertEquals("30.4 GB", Format.size(30_436_000_000, Locale.ENGLISH))
        assertEquals("8 %", Format.percent(0.081, Locale.ENGLISH))
        assertEquals("0,5 %", Format.percent(0.005, Locale.GERMANY))
    }

    @Test
    fun `csv follows the decimal separator`() {
        assertEquals("a,1.50000,3\r\n", Csv(Locale.ENGLISH).row("a", 1.5, 3))
        assertEquals("a;1,50000;3\r\n", Csv(Locale.GERMANY).row("a", 1.5, 3))
        assertEquals("\"a,\"\"b\"\"\"\r\n", Csv(Locale.ENGLISH).row("a,\"b\""))
    }

    @Test
    fun `log files are read in every language`() {
        val log = "Allgemein:\r\nZeiteinheit: s\r\n\r\nZeit\tCPM\tImpulse\tDosis\r\n1\t24\t1\t0,135\r\n2\t30\t2\t0,169\r\nEnde\r\n"
        assertEquals(listOf(24f, 30f), logValues(log))
        assertEquals(emptyList<Float>(), logValues(""))
        assertEquals(listOf(1.5f, 3.5f), condense(listOf(1f, 2f, 3f, 4f), 2))
        assertEquals(300, condense(List(301) { 1f }, 300).size)
    }

    @Test
    fun `release notes lose their markdown`() {
        assertEquals("News\n•  Fast and good\n•  See here", plainNotes("## News\n- **Fast** and `good`\n* See [here](https://example.org)"))
    }
}
