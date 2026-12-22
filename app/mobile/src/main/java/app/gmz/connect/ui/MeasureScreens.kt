// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.data.Csv
import app.gmz.connect.data.Share
import app.gmz.connect.device.Connection
import app.gmz.connect.protocol.Calibration
import app.gmz.connect.protocol.Key
import app.gmz.connect.protocol.Limits
import app.gmz.connect.protocol.TimedCount
import app.gmz.connect.protocol.Tube
import app.gmz.connect.util.DoseFormat
import app.gmz.connect.util.Format
import kotlin.math.abs
import kotlin.math.sqrt

/** Everything that measures over a longer time. */
@Composable
fun MeasureScreen(graph: AppGraph, nav: Navigator) {
    val count by graph.device.count.collectAsStateWithLifecycle()
    val calibration by graph.device.calibration.collectAsStateWithLifecycle()
    val recording by graph.recorder.running.collectAsStateWithLifecycle()
    val live by graph.device.live.collectAsStateWithLifecycle()

    Page(stringResource(R.string.tab_measure)) {
        Tool(
            Icons.Timer, stringResource(R.string.timed_count), stringResource(R.string.timed_count_text),
            status = when (count.state) {
                TimedCount.State.RUNNING -> stringResource(R.string.running_left, Format.duration(count.minutes * 60L - count.seconds))
                TimedCount.State.DONE -> stringResource(R.string.count_done, Format.decimal(count.cpm, 1, locale()))
                TimedCount.State.IDLE -> null
            },
            progress = if (count.running) count.seconds / (count.minutes * 60f) else null,
        ) { nav.open(Route.COUNT) }
        Tool(
            Icons.Balance, stringResource(R.string.calibration), stringResource(R.string.calibration_text),
            status = when {
                calibration.active -> stringResource(R.string.running_left, Format.duration(calibration.secondsLeft.toLong()))
                calibration.state == Calibration.State.DONE -> stringResource(R.string.calibration_waiting)
                else -> null
            },
            progress = if (calibration.active) calibration.progress / 100f else null,
        ) { nav.open(Route.CALIBRATION) }
        Tool(
            Icons.Record, stringResource(R.string.recordings), stringResource(R.string.recordings_text),
            status = recording?.let { pluralStringResource(R.plurals.values_recorded, it.values, it.values) }, progress = null,
        ) { nav.open(Route.RECORDINGS) }
        Tool(
            Icons.Card, stringResource(R.string.logs), stringResource(R.string.logs_text),
            status = if (live?.card == false) stringResource(R.string.no_card) else null, progress = null,
        ) { nav.open(Route.LOGS) }
    }
}

@Composable
private fun Tool(icon: ImageVector, title: String, text: String, status: String?, progress: Float?, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(icon, size = 52.dp, color = MaterialTheme.colorScheme.primaryContainer, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Hint(text)
            }
        }
        if (status != null) {
            Spacer(Modifier.height(14.dp))
            Text(status, style = MaterialTheme.typography.labelLarge.digits(), color = MaterialTheme.colorScheme.primary)
        }
        if (progress != null) {
            Spacer(Modifier.height(8.dp))
            Bar(progress, MaterialTheme.colorScheme.primary, 6)
        }
    }
}

/** A choice of minutes with a free value. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Minutes(value: Int, presets: List<Int>, range: IntRange, onChange: (Int) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in presets) FilterChip(value == m, onClick = { onChange(m) }, label = { Text("$m min") })
        val own = value !in presets
        FilterChip(own, onClick = { asking = true }, label = { Text(if (own) "$value min" else stringResource(R.string.other)) })
    }
    if (asking) {
        InputDialog(
            stringResource(R.string.duration), value.toString(), stringResource(R.string.range_hint, "${range.first}", "${range.last}"),
            parse = { t -> t.trim().toIntOrNull()?.takeIf { it in range } }, suffix = "min", onDismiss = { asking = false },
        ) {
            asking = false
            onChange(it)
        }
    }
}

@Composable
private fun ProgressDial(progress: Float, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(1000, easing = LinearEasing), label = "progress")
    Box(modifier.size(250.dp), contentAlignment = Alignment.Center) {
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        val color = MaterialTheme.colorScheme.primary
        Canvas(Modifier.size(250.dp)) {
            val stroke = Stroke(15.dp.toPx(), cap = StrokeCap.Round)
            val inset = Offset(stroke.width / 2, stroke.width / 2)
            val area = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(track, 0f, 360f, false, inset, area, style = stroke)
            if (shown > 0) drawArc(color, -90f, 360f * shown, false, inset, area, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

// --- Timed count ----------------------------------------------------------------------------------------------------

@Composable
fun CountScreen(graph: AppGraph, onBack: () -> Unit) {
    val count by graph.device.count.collectAsStateWithLifecycle()
    val settings by graph.device.settings.collectAsStateWithLifecycle()
    val live by graph.device.live.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val dose = doseFormat(settings)
    val haptics = LocalHapticFeedback.current
    var minutes by rememberSaveable { mutableIntStateOf(10) }
    var log by rememberSaveable { mutableStateOf(false) }

    Page(stringResource(R.string.timed_count), onBack) {
        AnimatedContent(count.state, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "count") { state ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state == TimedCount.State.RUNNING) {
                    CountRunning(count, dose) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        graph.device.stopCount()
                    }
                } else {
                    if (state == TimedCount.State.DONE) CountResult(graph, count, dose)
                    Panel {
                        Text(stringResource(if (state == TimedCount.State.DONE) R.string.count_again else R.string.duration), style = MaterialTheme.typography.titleMedium)
                        if (state == TimedCount.State.IDLE) Hint(stringResource(R.string.count_hint))
                        Spacer(Modifier.height(10.dp))
                        Minutes(minutes, listOf(1, 5, 10, 30, 60), Limits.COUNT_MINUTES) { minutes = it }
                        val cpm = live?.cpm ?: 0
                        if (cpm > 0) {
                            Spacer(Modifier.height(6.dp))
                            Hint(stringResource(R.string.expected_uncertainty, Format.percent(1 / sqrt(cpm.toDouble() * minutes), locale())), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (live?.card == true) RowPanel { SwitchEntry(stringResource(R.string.log_to_card), log, stringResource(R.string.log_to_card_text), Icons.Card) { log = it } }
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            graph.device.startCount(minutes, log && live?.card == true)
                        },
                        enabled = connection is Connection.Ready, modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) {
                        Icon(Icons.Play, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.start_count), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun CountRunning(count: TimedCount, dose: DoseFormat, onStop: () -> Unit) {
    val total = count.minutes * 60
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ProgressDial(count.seconds.toFloat() / total) {
                Text(stringResource(R.string.time_left), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Format.duration((total - count.seconds).coerceAtLeast(0).toLong()), style = MaterialTheme.typography.displayMedium)
                Text(stringResource(R.string.of_minutes, count.minutes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(20.dp))
            Values(count, dose)
        }
    }
    OutlinedButton(onStop, Modifier.fillMaxWidth().height(56.dp)) {
        Icon(Icons.Stop, null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.finish_now))
    }
}

@Composable
private fun Values(count: TimedCount, dose: DoseFormat) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Value(stringResource(R.string.pulses), Format.number(count.counts, locale()))
        Value("CPM", Format.decimal(count.cpm, 1, locale()))
        Value(stringResource(R.string.uncertainty), "± " + Format.percent(count.error, locale()))
    }
    Spacer(Modifier.height(10.dp))
    Text(dose.rate(count.rate).toString(), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium.digits(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun Value(label: String, value: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleLarge.digits())
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CountResult(graph: AppGraph, count: TimedCount, dose: DoseFormat) {
    val context = LocalContext.current
    val locale = locale()
    val rate = dose.rate(count.rate)
    Panel(color = MaterialTheme.colorScheme.primaryContainer) {
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        Text(stringResource(R.string.result), style = MaterialTheme.typography.titleMedium, color = ink)
        Row {
            Text(rate.number, Modifier.alignByBaseline(), style = MaterialTheme.typography.displayMedium, color = ink)
            Text(" " + rate.unit, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge, color = ink)
        }
        Text("± ${dose.rate(count.rate * count.error)} (${Format.percent(count.error, locale)})", style = MaterialTheme.typography.titleMedium.digits(), color = ink)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.sigma_hint), style = MaterialTheme.typography.bodySmall, color = ink)
    }
    RowPanel {
        Fact(stringResource(R.string.count_rate), "${Format.decimal(count.cpm, 2, locale)} ± ${Format.decimal(count.cpm * count.error, 2, locale)} CPM")
        Fact(stringResource(R.string.pulses), Format.number(count.counts, locale))
        Fact(stringResource(R.string.duration), Format.duration(count.seconds.toLong()))
        if (count.file.isNotEmpty()) Fact(stringResource(R.string.log_file), count.file)
        val identity by graph.device.identity.collectAsStateWithLifecycle()
        val summary = stringResource(
            R.string.count_share, identity?.name.orEmpty(), Format.duration(count.seconds.toLong()), Format.number(count.counts, locale),
            Format.decimal(count.cpm, 2, locale), Format.decimal(count.cpm * count.error, 2, locale), rate.toString(), Format.percent(count.error, locale),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton({ Share.text(context, summary) }, Modifier.weight(1f)) {
                Icon(Icons.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.text))
            }
            FilledTonalButton(
                {
                    val csv = Csv(locale)
                    Share.content(
                        context, "GMZ_count.csv",
                        csv.row("seconds", "pulses", "cpm", "relative_error", "dose_rate_uSv_h") + csv.row(count.seconds, count.counts, count.cpm, count.error, count.rate),
                    )
                },
                Modifier.weight(1f),
            ) {
                Icon(Icons.File, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("CSV")
            }
        }
    }
}

// --- Calibration ----------------------------------------------------------------------------------------------------

@Composable
fun CalibrationScreen(graph: AppGraph, onBack: () -> Unit) {
    val calibration by graph.device.calibration.collectAsStateWithLifecycle()
    val settings by graph.device.settings.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val connected = connection is Connection.Ready
    val dose = doseFormat(settings)
    val haptics = LocalHapticFeedback.current
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    val s = settings

    Page(stringResource(R.string.calibration), onBack) {
        AnimatedContent(calibration.state.let { if (it == Calibration.State.SETTLING) Calibration.State.RUNNING else it }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "calibration") { state ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state) {
                    Calibration.State.RUNNING, Calibration.State.SETTLING -> CalibrationRunning(calibration, graph.device::stopCalibration)
                    Calibration.State.DONE -> CalibrationResult(
                        calibration, s?.dataSheetFactor ?: 0.0, s?.tube ?: Tube.CUSTOM, dose, connected,
                        onApply = {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            graph.device.applyCalibration()
                        },
                        onDiscard = graph.device::stopCalibration,
                    )
                    else -> {
                        if (state == Calibration.State.FAILED) CalibrationFailed(calibration)
                        Panel {
                            Text(stringResource(R.string.calibration_how), style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Hint(stringResource(R.string.calibration_intro))
                            Spacer(Modifier.height(16.dp))
                            TubesPicture(Modifier.fillMaxWidth().height(130.dp))
                            Spacer(Modifier.height(16.dp))
                            Step(1, stringResource(R.string.calibration_step1))
                            Step(2, stringResource(R.string.calibration_step2))
                            Step(3, stringResource(R.string.calibration_step3))
                        }
                        RowPanel {
                            ChoiceEntry(stringResource(R.string.external_tube), s?.tubeIndex ?: 0, Tube.entries.map { it.ordinal to tubeName(it) }) {
                                graph.device.set(Key.TUBE, it)
                            }
                            Fact(stringResource(if (s?.calibrated == true) R.string.factor_calibrated else R.string.factor_data_sheet), dose.factor(s?.factor ?: 0.0))
                            if (s?.calibrated == true) {
                                RowDivider()
                                Entry(stringResource(R.string.factor_reset), subtitle = stringResource(R.string.factor_reset_text, dose.factor(s.dataSheetFactor)), enabled = connected, onClick = { resetting = true })
                            }
                        }
                        Panel {
                            Text(stringResource(R.string.duration_per_tube), style = MaterialTheme.typography.titleMedium)
                            Hint(stringResource(R.string.calibration_duration_text))
                            Spacer(Modifier.height(10.dp))
                            Minutes(minutes, listOf(10, 30, 60, 120), Limits.CALIBRATION_MINUTES) { minutes = it }
                        }
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                graph.device.startCalibration(minutes)
                            },
                            enabled = connected, modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) { Text(stringResource(R.string.start_calibration), style = MaterialTheme.typography.titleMedium) }
                    }
                }
            }
        }
    }
    if (resetting) {
        ConfirmDialog(stringResource(R.string.factor_reset), stringResource(R.string.factor_reset_question), stringResource(R.string.reset), onDismiss = { resetting = false }, onConfirm = graph.device::resetFactor)
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Surface(Modifier.size(28.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
            Box(contentAlignment = Alignment.Center) { Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary) }
        }
        Spacer(Modifier.width(14.dp))
        Text(text, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun CalibrationRunning(c: Calibration, onStop: () -> Unit) {
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ProgressDial(c.progress / 100f) {
                Text(stringResource(R.string.time_left), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Format.duration(c.secondsLeft.toLong()), style = MaterialTheme.typography.displayMedium)
                Text(
                    stringResource(if (c.state == Calibration.State.SETTLING) R.string.settling else R.string.measuring),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Value(stringResource(R.string.internal_tube), Format.decimal(c.internalCpm, 1, locale()) + " CPM")
                Value(stringResource(R.string.external_tube), Format.decimal(c.externalCpm, 1, locale()) + " CPM")
            }
        }
    }
    Hint(stringResource(R.string.calibration_dont_move), Modifier.padding(horizontal = 6.dp))
    OutlinedButton(onStop, Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun CalibrationResult(c: Calibration, dataSheet: Double, tube: Tube, dose: DoseFormat, connected: Boolean, onApply: () -> Unit, onDiscard: () -> Unit) {
    val difference = if (dataSheet > 0) c.factor / dataSheet - 1 else 0.0
    Panel(color = MaterialTheme.colorScheme.primaryContainer) {
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        Text(stringResource(R.string.calibration_result, tubeName(tube)), style = MaterialTheme.typography.titleMedium, color = ink)
        Spacer(Modifier.height(4.dp))
        FitText(dose.factor(c.factor), style = MaterialTheme.typography.headlineMedium.digits().copy(color = ink))
        Text(stringResource(R.string.per_cpm_uncertainty, Format.percent(c.error, locale())), style = MaterialTheme.typography.bodyMedium, color = ink)
    }
    RowPanel {
        Fact(stringResource(R.string.factor_data_sheet), dose.factor(dataSheet))
        Fact(stringResource(R.string.difference), (if (difference >= 0) "+" else "−") + Format.percent(abs(difference), locale()))
        Fact(stringResource(R.string.internal_tube), Format.decimal(c.internalCpm, 1, locale()) + " CPM")
        Fact(stringResource(R.string.external_tube), Format.decimal(c.externalCpm, 1, locale()) + " CPM")
    }
    Hint(
        stringResource(
            when {
                abs(difference) > 0.5 -> R.string.calibration_far
                abs(difference) < c.error -> R.string.calibration_same
                else -> R.string.calibration_better
            },
        ),
        Modifier.padding(horizontal = 6.dp),
    )
    Button(onApply, Modifier.fillMaxWidth().height(56.dp), enabled = connected) { Text(stringResource(R.string.apply_factor), style = MaterialTheme.typography.titleMedium) }
    OutlinedButton(onDiscard, Modifier.fillMaxWidth().height(56.dp), enabled = connected) { Text(stringResource(R.string.discard)) }
}

@Composable
private fun CalibrationFailed(c: Calibration) {
    Panel(color = MaterialTheme.colorScheme.errorContainer) {
        val ink = MaterialTheme.colorScheme.onErrorContainer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Warning, null, tint = ink)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stringResource(R.string.calibration_failed), style = MaterialTheme.typography.titleMedium, color = ink)
                Text(
                    stringResource(
                        when (c.why) {
                            "internal" -> R.string.calibration_why_internal
                            "external" -> R.string.calibration_why_external
                            "counts" -> R.string.calibration_why_counts
                            else -> R.string.calibration_why_range
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = ink,
                )
            }
        }
    }
}

/** Both tubes next to each other, at the same distance from the source. */
@Composable
private fun TubesPicture(modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Canvas(modifier) {
        val unit = size.height / 130f
        val cx = center.x
        val stroke = Stroke(5f * unit, cap = StrokeCap.Round)
        fun at(x: Float, y: Float) = Offset(cx + x * unit, y * unit)
        for (r in listOf(24f, 42f)) {
            drawArc(scheme.primary.copy(alpha = if (r < 30) 0.9f else 0.45f), 40f, 100f, false, at(-r, 22f - r), Size(2 * r * unit, 2 * r * unit), style = stroke)
        }
        drawCircle(Color(0xFFE0A100), 9f * unit, at(0f, 22f))
        for ((side, color) in listOf(-1f to scheme.primary, 1f to scheme.tertiary)) {
            val left = if (side < 0) -112f else 12f
            drawRoundRect(color.copy(alpha = 0.16f), at(left, 84f), Size(100 * unit, 30 * unit), CornerRadius(15 * unit))
            drawRoundRect(color, at(left, 84f), Size(100 * unit, 30 * unit), CornerRadius(15 * unit), style = stroke)
            drawLine(color, at(left + 20, 99f), at(left + 80, 99f), 3f * unit, StrokeCap.Round)
        }
    }
}
