// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.data.Recorder
import app.gmz.connect.data.Share
import app.gmz.connect.device.Connection
import app.gmz.connect.device.DeviceFiles
import app.gmz.connect.protocol.LogFile
import app.gmz.connect.util.Format

/** A friendly placeholder for empty lists and problems. */
@Composable
fun Empty(icon: ImageVector, title: String, text: String, action: @Composable (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Badge(icon, size = 72.dp)
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

// --- Recordings on the phone ----------------------------------------------------------------------------------------

@Composable
fun RecordingsScreen(graph: AppGraph, onBack: () -> Unit) {
    val running by graph.recorder.running.collectAsStateWithLifecycle()
    val recordings by graph.recorder.recordings.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var deleting by remember { mutableStateOf<Recorder.Recording?>(null) }
    LaunchedEffect(Unit) { graph.recorder.refresh() }

    Page(stringResource(R.string.recordings), onBack) {
        Panel(color = if (running != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
            val r = running
            Text(stringResource(if (r != null) R.string.recording_running else R.string.recording_new), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                if (r != null) pluralStringResource(R.plurals.values_recorded, r.values, r.values) else stringResource(R.string.recording_text),
                style = MaterialTheme.typography.bodyMedium, color = if (r != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                { if (r == null) graph.recorder.start(connection.device?.name.orEmpty()) else graph.recorder.stop() },
                enabled = r != null || connection is Connection.Ready,
            ) {
                Icon(if (r == null) Icons.Record else Icons.Stop, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (r == null) R.string.start_recording else R.string.stop_recording))
            }
        }
        if (recordings.isEmpty()) {
            if (running == null) Empty(Icons.File, stringResource(R.string.no_recordings), stringResource(R.string.no_recordings_text))
        } else {
            RowPanel(stringResource(R.string.saved_recordings)) {
                for (r in recordings) {
                    Entry(
                        DateUtils.formatDateTime(context, r.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR),
                        subtitle = Format.size(r.size, locale()), icon = Icons.File,
                        trailing = {
                            Row {
                                IconButton({ Share.file(context, r.file) }) { Icon(Icons.Share, stringResource(R.string.share)) }
                                IconButton({ deleting = r }) { Icon(Icons.Trash, stringResource(R.string.delete)) }
                            }
                        },
                    )
                }
            }
        }
    }
    deleting?.let { r ->
        ConfirmDialog(stringResource(R.string.delete_recording), stringResource(R.string.delete_text), stringResource(R.string.delete), danger = true, onDismiss = { deleting = null }) { graph.recorder.delete(r) }
    }
}

// --- Logs on the SD card --------------------------------------------------------------------------------------------

@Composable
fun LogsScreen(graph: AppGraph, nav: Navigator) {
    val state by graph.files.state.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    LaunchedEffect(connection is Connection.Ready) { if (connection is Connection.Ready) graph.files.load() }

    Page(
        stringResource(R.string.logs), nav::back,
        actions = { IconButton(graph.files::load, enabled = !state.loading) { Icon(Icons.Reset, stringResource(R.string.reload)) } },
    ) {
        val files = state.files
        when {
            state.failure == DeviceFiles.Failure.CARD -> Empty(Icons.Card, stringResource(R.string.no_card), stringResource(R.string.no_card_text))
            files == null && state.failure != null -> Empty(Icons.Bluetooth, stringResource(R.string.err_connection), stringResource(R.string.try_again_connected))
            files == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp))
            files.isEmpty() -> Empty(Icons.File, stringResource(R.string.no_logs), stringResource(R.string.no_logs_text))
            else -> RowPanel {
                for (file in files) {
                    Entry(file.name, subtitle = Format.size(file.size, locale()), icon = Icons.File, onClick = {
                        graph.files.open(file)
                        nav.open(Route.LOG)
                    })
                }
            }
        }
    }
}

/** Values of a log file of GeigerOS: seconds, CPM, counts, dose rate. The texts around the table depend on the language. */
fun logValues(text: String): List<Float> = text.lineSequence().mapNotNull { line ->
    val cells = line.trim().split('\t')
    if (cells.size < 4 || cells[0].toIntOrNull() == null) null else cells[1].replace(',', '.').toFloatOrNull()
}.toList()

/** Reduces a long series to [count] mean values. */
fun condense(values: List<Float>, count: Int): List<Float> {
    if (values.size <= count) return values
    return List(count) { i ->
        val from = (i.toLong() * values.size / count).toInt()
        val to = ((i + 1L) * values.size / count).toInt().coerceAtLeast(from + 1)
        values.subList(from, to).average().toFloat()
    }
}

/** Aligns the columns of a log, which are separated by tabs. */
fun columns(line: String) = if ('\t' in line) line.split('\t').joinToString("") { it.trim().padEnd(10) }.trimEnd() else line.trimEnd()

@Composable
fun LogScreen(graph: AppGraph, onBack: () -> Unit) {
    val open by graph.files.open.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var deleting by remember { mutableStateOf<LogFile?>(null) }
    val log = open ?: return
    val lines = remember(log.text) { log.text.lines() }
    val locale = locale()
    val values = remember(log.text, log.complete) { if (log.complete) logValues(log.text) else emptyList() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        PageHeader(
            log.file.name, onBack,
            actions = {
                IconButton({ Share.content(context, log.file.name, log.text, "text/plain") }, enabled = log.complete) { Icon(Icons.Share, stringResource(R.string.share)) }
                IconButton({ deleting = log.file }) { Icon(Icons.Trash, stringResource(R.string.delete)) }
            },
        )
        if (!log.complete) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                if (log.failed) {
                    Text(stringResource(R.string.log_failed), color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton({ graph.files.open(log.file) }) { Text(stringResource(R.string.try_again)) }
                } else {
                    LinearProgressIndicator({ log.progress }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Hint(stringResource(R.string.loading_of, Format.size(log.position, locale()), Format.size(log.file.size, locale())))
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            if (values.size > 5) {
                item {
                    Panel {
                        Text("CPM", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        val shown = remember(values) { condense(values, 300) }
                        val step = values.size.toFloat() / shown.size
                        TimeChart(
                            shown, shown.size, MaterialTheme.colorScheme.primary, stringResource(R.string.log_chart, Format.number(values.max().toLong(), locale)),
                            axis = { v, _ -> cpmTick(v, locale) }, least = 10.0,
                            detail = { i, v -> "${v.toInt()} CPM · ${Format.duration(((shown.size - 1 + i) * step).toLong())}" },
                            start = "0:00", end = Format.duration(values.size.toLong()), modifier = Modifier.fillMaxWidth().height(170.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
            items(lines) { line ->
                Text(columns(line), Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), softWrap = false)
            }
        }
    }
    deleting?.let { file ->
        ConfirmDialog(stringResource(R.string.delete_log, file.name), stringResource(R.string.delete_text), stringResource(R.string.delete), danger = true, onDismiss = { deleting = null }) {
            graph.files.delete(file)
            onBack()
        }
    }
}
