// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.data

import app.gmz.connect.device.Sample
import app.gmz.connect.protocol.Live
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Writes the live values to a CSV file in the app's own storage. */
class Recorder(private val folder: () -> File, private val now: () -> Long = System::currentTimeMillis) {
    data class Running(val file: File, val since: Long, val values: Int)
    data class Recording(val file: File, val name: String, val modified: Long, val size: Long)

    private val _running = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = _running.asStateFlow()

    private val _recordings = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> = _recordings.asStateFlow()

    private var writer: Writer? = null
    private var csv = Csv()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    @Synchronized
    fun start(deviceName: String) {
        if (writer != null) return
        try {
            val time = now()
            val safe = deviceName.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifEmpty { "GMZ" }
            val file = File(folder().apply { mkdirs() }, "${safe}_${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date(time))}.csv")
            csv = Csv()
            writer = file.bufferedWriter().apply { write(csv.row("time", "dose_rate_uSv_h", "cpm", "cps", "dose_uSv", "counts")) }
            _running.value = Running(file, time, 0)
        } catch (_: IOException) {
            stop()
        }
    }

    @Synchronized
    fun add(sample: Sample, live: Live) {
        val w = writer ?: return
        try {
            w.write(csv.row(stamp.format(Date(sample.time)), live.rate, live.cpm, live.cps, live.dose, live.counts))
            w.flush() // nothing is lost if Android ends the app
            _running.update { it?.copy(values = it.values + 1) }
        } catch (_: IOException) { // storage full
            stop()
        }
    }

    @Synchronized
    fun stop() {
        runCatching { writer?.close() }
        writer = null
        _running.value = null
        refresh()
    }

    fun refresh() {
        _recordings.value = folder().listFiles { f -> f.extension == "csv" && f != _running.value?.file }.orEmpty()
            .map { Recording(it, it.nameWithoutExtension, it.lastModified(), it.length()) }
            .sortedByDescending { it.modified }
    }

    fun delete(recording: Recording) {
        recording.file.delete()
        refresh()
    }
}
