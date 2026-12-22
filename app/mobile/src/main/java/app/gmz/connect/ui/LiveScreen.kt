// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.device.Connection
import app.gmz.connect.protocol.DeviceSettings
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Live
import app.gmz.connect.util.DoseFormat
import app.gmz.connect.util.Format
import app.gmz.connect.util.Quantity
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

/** Views of the large display, like on the device. */
enum class LiveView(val title: Int) { RATE(R.string.view_rate), CPM(R.string.view_cpm), DOSE(R.string.view_dose) }

@Composable
fun LiveScreen(graph: AppGraph, start: LiveView = LiveView.RATE) {
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val live by graph.device.live.collectAsStateWithLifecycle()
    val settings by graph.device.settings.collectAsStateWithLifecycle()
    val values = live ?: Live()
    val dose = doseFormat(settings)
    val connected = connection is Connection.Ready
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(values.alarm) { if (values.alarm) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        val wide = maxWidth >= 640.dp && maxWidth > maxHeight * 0.95f
        val ringSize = if (wide) minOf(maxHeight - 190.dp, maxWidth * 0.44f).coerceIn(220.dp, 520.dp) else minOf(maxWidth - 32.dp, 400.dp)
        val header = @Composable {
            LiveHeader(connection, values, live != null)
            AlarmBanner(values, settings, dose, graph.device::silence)
        }
        val display = @Composable { Display(graph, values, settings, dose, start, Modifier.width(ringSize).alpha(if (connected) 1f else 0.45f)) }
        val details = @Composable {
            Tiles(graph, values, settings, dose)
            ChartPanel(graph, values, settings, dose)
        }
        val bottom = Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        if (wide) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                Column(
                    Modifier.weight(0.46f).fillMaxHeight().verticalScroll(rememberScrollState()).then(bottom).padding(start = 20.dp, end = 8.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    header()
                    display()
                }
                Column(
                    Modifier.weight(0.54f).fillMaxHeight().verticalScroll(rememberScrollState()).then(bottom).padding(start = 8.dp, end = 20.dp, top = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { details() }
            }
        } else {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).verticalScroll(rememberScrollState()).then(bottom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    header()
                    display()
                    details()
                }
            }
        }
    }
}

@Composable
private fun LiveHeader(connection: Connection, live: Live, hasValues: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                connection.device?.name.orEmpty(), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            ConnectionLine(connection)
        }
        if (hasValues && connection is Connection.Ready) {
            Spacer(Modifier.width(12.dp))
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (live.wifi) StatusIcon(Icons.Wifi, stringResource(R.string.status_wifi))
                    if (live.card) StatusIcon(Icons.Card, stringResource(R.string.status_card))
                    if (live.external) StatusIcon(Icons.Tube, stringResource(R.string.status_external))
                    StatusIcon(if (live.charging) Icons.Bolt else Icons.Battery, stringResource(if (live.charging) R.string.status_charging else R.string.status_battery))
                    Text("${live.battery} %", style = MaterialTheme.typography.labelLarge.digits())
                }
            }
        }
    }
}

@Composable
private fun StatusIcon(icon: ImageVector, description: String) = Icon(icon, description, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun ConnectionLine(connection: Connection) {
    val text = stringResource(
        when (connection) {
            is Connection.Ready -> if (connection.device.isDemo) R.string.connected_demo else R.string.connected
            is Connection.Stopped -> stopText(connection.reason).title
            is Connection.Connecting -> if (connection.again) R.string.connection_searching else R.string.connecting
            is Connection.Pairing -> R.string.pairing
            Connection.None -> R.string.not_connected
        },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        when (connection) {
            is Connection.Connecting, is Connection.Pairing -> CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 2.dp)
            is Connection.Ready -> Box(Modifier.size(8.dp).background(LocalLevels.current.main(Level.NORMAL), CircleShape))
            else -> Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
        }
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AlarmBanner(live: Live, settings: DeviceSettings?, dose: DoseFormat, onSilence: () -> Unit) {
    AnimatedVisibility(live.alarm, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val levels = LocalLevels.current
        val byRate = live.level >= Level.ALARM
        // The word joiner below keeps "µSv/h" on one line
        val limit = if (byRate) dose.rateLimit(settings?.alarmRate ?: 0) else dose.limit(settings?.alarmDose ?: 0)
        Surface(
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
            shape = MaterialTheme.shapes.medium, color = levels.main(Level.ALARM), contentColor = if (levels.isDark) Color(0xFF3A0008) else Color.White,
        ) {
            Row(Modifier.padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Warning, null, Modifier.size(26.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.level_alarm), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (byRate) R.string.alarm_by_rate else R.string.alarm_by_dose, limit.toString().replace("/", "/\u2060")), style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.width(8.dp))
                Button(onSilence, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface), contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(Icons.Mute, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.silence), maxLines = 1)
                }
            }
        }
    }
}

// --- Large display --------------------------------------------------------------------------------------------------

@Composable
private fun Display(graph: AppGraph, live: Live, settings: DeviceSettings?, dose: DoseFormat, start: LiveView, modifier: Modifier) {
    val error by graph.device.error.collectAsStateWithLifecycle()
    val samples by graph.device.samples.collectAsStateWithLifecycle()
    val pager = rememberPagerState(start.ordinal) { LiveView.entries.size }
    val scope = rememberCoroutineScope()
    val levels = LocalLevels.current
    val chamber = rememberCloudChamber(live.cps, samples.lastOrNull()?.time ?: 0)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalPager(pager, modifier, beyondViewportPageCount = 1) { page ->
            when (LiveView.entries[page]) {
                LiveView.RATE -> RateRing(
                    live.rate, live.level, settings?.alarmRate ?: 30, live.cps, samples.lastOrNull()?.time ?: 0, label = { dose.tick(it) }, modifier = Modifier.fillMaxWidth(),
                ) {
                    Tracks(chamber, levels.main(live.level), 0.66f)
                    val value = dose.rate(live.rate)
                    Reading(stringResource(R.string.view_rate), value, stringResource(levelName(live.level))) { compact ->
                        if (!compact) {
                            LevelChip(live.level)
                            Spacer(Modifier.height(4.dp))
                        }
                        SmallLine("${Format.number(live.cpm, locale())} CPM" + (error?.let { "  ± ${Format.percent(it.toDouble(), locale())}" } ?: ""))
                    }
                }
                LiveView.CPM -> CpmRing(samples.takeLast(60).map { it.cpm }, samples.size, MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth()) {
                    Tracks(chamber, MaterialTheme.colorScheme.primary, 0.64f)
                    Reading(stringResource(R.string.count_rate), Quantity(Format.number(live.cpm, locale()), "CPM"), "") {
                        SmallLine(error?.let { "± ${Format.percent(it.toDouble(), locale())}" } ?: stringResource(R.string.no_pulses))
                        Spacer(Modifier.height(2.dp))
                        SmallLine(dose.rate(live.rate).toString())
                    }
                }
                LiveView.DOSE -> {
                    val limit = settings?.alarmDose ?: 35
                    val share = live.dose / limit
                    val color = levels.main(shareLevel(share))
                    ShareRing(share, color, Modifier.fillMaxWidth()) {
                        Tracks(chamber, color, 0.66f)
                        Reading(stringResource(R.string.total_dose), dose.dose(live.dose), "") {
                            SmallLine(stringResource(R.string.share_of_limit, Format.percent(share.toDouble(), locale()), dose.limit(limit).toString()))
                            Spacer(Modifier.height(2.dp))
                            SmallLine(dose.rate(live.rate).toString())
                        }
                    }
                }
            }
        }
        Segments(LiveView.entries[pager.currentPage], LiveView.entries.map { it to stringResource(it.title) }, Modifier.widthIn(max = 380.dp)) {
            scope.launch { pager.animateScrollToPage(it.ordinal) }
        }
    }
}

/** The tracks of the particles behind the value, as far as the ring goes. */
@Composable
private fun Tracks(chamber: CloudChamber, color: Color, size: Float) = CloudChamberView(chamber, color, Modifier.fillMaxSize(size).clip(CircleShape))

/** Colour steps of the dosimeter, the same as on the device. */
fun shareLevel(share: Float) = when {
    share < 0.25f -> Level.NORMAL
    share < 0.5f -> Level.ELEVATED
    share < 1f -> Level.HIGH
    else -> Level.ALARM
}

@Composable
private fun Reading(title: String, value: Quantity, state: String, below: @Composable (compact: Boolean) -> Unit) = BoxWithConstraints(contentAlignment = Alignment.Center) {
    // The text grows and shrinks with the ring
    val compact = maxWidth < COMPACT_RING
    val density = LocalDensity.current
    val scale = (maxWidth / 360.dp).coerceIn(0.75f, 1.3f)
    val spoken = "$title: $value. $state"
    CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale.coerceAtMost(1.3f))) {
        Column(
            Modifier.fillMaxWidth(0.56f).padding(top = 4.dp).clearAndSetSemantics { contentDescription = spoken },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FitText(title, style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
            FitText(value.number, style = MaterialTheme.typography.displayLarge.copy(color = MaterialTheme.colorScheme.onSurface), min = 24f)
            Text(value.unit, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
            below(compact)
        }
    }
}

@Composable
private fun SmallLine(text: String) = FitText(text, style = MaterialTheme.typography.bodyMedium.digits().copy(color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center))

@Composable
fun LevelChip(level: Level) {
    val levels = LocalLevels.current
    Surface(shape = CircleShape, color = levels.container(level), contentColor = levels.text(level)) {
        Text(stringResource(levelName(level)), Modifier.padding(horizontal = 14.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

// --- Values ---------------------------------------------------------------------------------------------------------

@Composable
private fun Tiles(graph: AppGraph, live: Live, settings: DeviceSettings?, dose: DoseFormat) {
    val error by graph.device.error.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = locale()
    TileRow {
        Tile(stringResource(R.string.count_rate), Quantity(Format.number(live.cpm, locale), "CPM"), stringResource(R.string.per_second, live.cps), Modifier.weight(1f))
        Tile(
            stringResource(R.string.uncertainty), Quantity(error?.let { "± " + Format.percent(it.toDouble(), locale).removeSuffix(" %") } ?: "–", if (error == null) "" else "%"),
            stringResource(
                when {
                    error == null -> R.string.no_pulses
                    error!! <= 0.05f -> R.string.quality_high
                    error!! <= 0.15f -> R.string.quality_medium
                    else -> R.string.quality_low
                },
            ),
            Modifier.weight(1f),
        )
    }
    TileRow {
        Tile(
            stringResource(R.string.total_dose), dose.dose(live.dose),
            stringResource(R.string.of_limit, Format.percent(live.dose.toDouble() / (settings?.alarmDose ?: 35), locale)), Modifier.weight(1f),
        ) { asking = "dose" }
        Tile(stringResource(R.string.maximum), dose.rate(live.maxRate), stringResource(R.string.since_reset), Modifier.weight(1f)) { asking = "max" }
    }
    Tile(stringResource(R.string.pulses_counted), Quantity(Format.number(live.counts, locale), ""), null, Modifier.fillMaxWidth()) { asking = "counts" }

    asking?.let { what ->
        ConfirmDialog(
            title = stringResource(
                when (what) {
                    "dose" -> R.string.reset_dose
                    "max" -> R.string.reset_max
                    else -> R.string.reset_counts
                },
            ),
            text = stringResource(R.string.reset_text), confirm = stringResource(R.string.reset), onDismiss = { asking = null },
        ) { graph.device.reset(what) }
    }
}

@Composable
private fun TileRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable
private fun Tile(label: String, value: Quantity, note: String?, modifier: Modifier, onReset: (() -> Unit)? = null) {
    Surface(modifier.fillMaxHeight(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Box {
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 14.dp)) {
                Text(label, Modifier.padding(end = if (onReset == null) 0.dp else 30.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                Row {
                    FitText(value.number, Modifier.weight(1f, fill = false).alignByBaseline(), MaterialTheme.typography.headlineSmall.digits().copy(fontSize = 26.sp), min = 14f)
                    if (value.unit.isNotEmpty()) Text(" " + value.unit, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onReset != null) {
                IconButton(onReset, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Reset, stringResource(R.string.reset_value, label), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

// --- Chart ----------------------------------------------------------------------------------------------------------

@Composable
private fun ChartPanel(graph: AppGraph, live: Live, settings: DeviceSettings?, dose: DoseFormat) {
    val samples by graph.device.samples.collectAsStateWithLifecycle()
    val history by graph.device.history.collectAsStateWithLifecycle()
    val recording by graph.recorder.running.collectAsStateWithLifecycle()
    var minutes by rememberSaveable { mutableIntStateOf(2) }
    val haptics = LocalHapticFeedback.current
    val name = graph.device.connection.collectAsStateWithLifecycle().value.device?.name.orEmpty()

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.course), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            FilledTonalButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    if (recording == null) graph.recorder.start(name) else graph.recorder.stop()
                },
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                Icon(if (recording == null) Icons.Record else Icons.Stop, null, Modifier.size(18.dp), tint = LocalLevels.current.main(Level.ALARM))
                Spacer(Modifier.width(8.dp))
                Text(recording?.let { Format.duration((it.values).toLong()) } ?: stringResource(R.string.record))
            }
        }
        Spacer(Modifier.height(12.dp))
        val factor = if (live.cpm > 0) live.rate / live.cpm else (settings?.factor?.takeIf { live.external } ?: 0.005644).toFloat()
        val values = remember(samples, history, minutes) { if (minutes == 60) history else samples.map { it.cpm } }
        val now = stringResource(R.string.now)
        val locale = locale()
        TimeChart(
            values = values, slots = if (minutes == 60) 60 else minutes * 60, color = MaterialTheme.colorScheme.primary,
            description = stringResource(R.string.course_description, minutes, Format.number((values.maxOrNull() ?: 0f).toLong(), locale) + " CPM"),
            axis = { value, _ -> cpmTick(value, locale) },
            detail = { i, v ->
                val time = if (i == 0) now else if (minutes == 60) "−${-i} min" else "−${Format.duration(-i.toLong())}"
                val rate = if (minutes == 60) v * factor else samples.getOrNull(samples.lastIndex + i)?.rate ?: 0f
                "${Format.number(v.roundToLong(), locale)} CPM · ${dose.rate(rate)} · $time"
            },
            start = "−$minutes min", end = now, limit = settings?.alarmRate?.let { it / factor }, least = 10.0,
            modifier = Modifier.fillMaxWidth().height(170.dp),
        )
        Spacer(Modifier.height(12.dp))
        Segments(minutes, listOf(2 to "2 min", 10 to "10 min", 60 to "60 min")) { minutes = it }
        Spacer(Modifier.height(8.dp))
        Hint(stringResource(if (minutes == 60) R.string.course_hint_hour else R.string.course_hint), style = MaterialTheme.typography.bodySmall)
    }
}
