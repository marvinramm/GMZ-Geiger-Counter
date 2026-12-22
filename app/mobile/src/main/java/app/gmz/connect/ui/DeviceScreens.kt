// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.device.Connection
import app.gmz.connect.protocol.DeviceInfo
import app.gmz.connect.protocol.DeviceSettings
import app.gmz.connect.protocol.Key
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Limits
import app.gmz.connect.protocol.Protocol
import app.gmz.connect.protocol.Tube
import app.gmz.connect.update.FirmwareChoice
import app.gmz.connect.util.Format
import app.gmz.connect.util.Language
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

@Composable
fun DeviceScreen(graph: AppGraph, nav: Navigator) {
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val identity by graph.device.identity.collectAsStateWithLifecycle()
    val updates by graph.updates.state.collectAsStateWithLifecycle()
    val connected = connection is Connection.Ready
    val haptics = LocalHapticFeedback.current
    var asking by rememberSaveable { mutableStateOf<String?>(null) }

    Page(stringResource(R.string.tab_device)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DevicePicture(Modifier.width(76.dp).height(112.dp))
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(connection.device?.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
                    ConnectionLine(connection)
                    Spacer(Modifier.height(8.dp))
                    identity?.let { Hint("${it.hardware} · GeigerOS ${it.firmware}") }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        graph.device.beep()
                    },
                    Modifier.weight(1f), enabled = connected,
                ) {
                    Icon(Icons.Sound, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    FitText(stringResource(R.string.find_device))
                }
                FilledTonalButton({ asking = "disconnect" }, Modifier.weight(1f)) {
                    Icon(Icons.Bluetooth, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    FitText(stringResource(R.string.disconnect))
                }
            }
        }

        RowPanel {
            val choice = identity?.let(updates::firmwareFor)
            Entry(
                stringResource(R.string.firmware),
                subtitle = when (choice) {
                    is FirmwareChoice.Newer -> stringResource(R.string.firmware_available, choice.offer.version)
                    is FirmwareChoice.Current -> stringResource(R.string.firmware_current)
                    FirmwareChoice.NoneForModel -> stringResource(R.string.firmware_none_short, identity?.hardware.orEmpty())
                    else -> stringResource(R.string.firmware_installed, identity?.firmware.orEmpty())
                },
                icon = Icons.Chip, onClick = { nav.open(Route.FIRMWARE) },
                trailing = if (choice is FirmwareChoice.Newer) ({ Dot() }) else null,
            )
        }

        RowPanel(stringResource(R.string.settings)) {
            Entry(stringResource(R.string.settings_measure), subtitle = stringResource(R.string.settings_measure_text), icon = Icons.Tube, enabled = connected) { nav.open(Route.SET_MEASURE) }
            Entry(stringResource(R.string.settings_alarm), subtitle = stringResource(R.string.settings_alarm_text), icon = Icons.Bell, enabled = connected) { nav.open(Route.SET_ALARM) }
            Entry(stringResource(R.string.settings_display), subtitle = stringResource(R.string.settings_display_text), icon = Icons.Sun, enabled = connected) { nav.open(Route.SET_DISPLAY) }
            Entry(stringResource(R.string.settings_general), subtitle = stringResource(R.string.settings_general_text), icon = Icons.Sliders, enabled = connected) { nav.open(Route.SET_GENERAL) }
            Entry(stringResource(R.string.wifi), subtitle = stringResource(R.string.wifi_text), icon = Icons.Wifi, enabled = connected) { nav.open(Route.WIFI) }
        }
        RowPanel(stringResource(R.string.device)) {
            Entry(stringResource(R.string.device_info), subtitle = stringResource(R.string.device_info_text), icon = Icons.Info) { nav.open(Route.INFO) }
            Entry(stringResource(R.string.restart), icon = Icons.Reset, enabled = connected) { asking = "restart" }
            Entry(stringResource(R.string.switch_off), icon = Icons.Power, enabled = connected) { asking = "off" }
            Entry(stringResource(R.string.factory_reset), subtitle = stringResource(R.string.factory_reset_text), icon = Icons.Warning, enabled = connected, danger = true) { asking = "factory" }
        }
        RowPanel(stringResource(R.string.app)) {
            Entry(stringResource(R.string.app_settings), subtitle = stringResource(R.string.app_settings_text), icon = Icons.Phone) { nav.open(Route.APP) }
        }
    }

    val close = { asking = null }
    when (asking) {
        "disconnect" -> ConfirmDialog(stringResource(R.string.disconnect_question), stringResource(R.string.disconnect_text), stringResource(R.string.disconnect), onDismiss = close) {
            graph.recorder.stop()
            graph.device.disconnect()
        }
        "restart" -> ConfirmDialog(stringResource(R.string.restart_question), stringResource(R.string.restart_text), stringResource(R.string.restart), onDismiss = close, onConfirm = graph.device::restart)
        "off" -> ConfirmDialog(stringResource(R.string.off_question), stringResource(R.string.off_text), stringResource(R.string.switch_off), onDismiss = close, onConfirm = graph.device::switchOff)
        "factory" -> ConfirmDialog(
            stringResource(R.string.factory_question), stringResource(R.string.factory_text), stringResource(R.string.factory_confirm), danger = true, onDismiss = close,
            onConfirm = graph.device::factoryReset,
        )
    }
}

@Composable
fun Dot() = Box(Modifier.size(12.dp).background(LocalLevels.current.main(Level.HIGH), CircleShape))

/** The GMZ-06: a display above, the tube behind the lower half. */
@Composable
fun DevicePicture(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val level = LocalLevels.current.main(Level.NORMAL)
    Canvas(modifier) {
        val u = size.width / 76f
        fun at(x: Float, y: Float) = Offset(x * u, y * u)
        drawRoundRect(scheme.primaryContainer, at(4f, 2f), Size(68 * u, 108 * u), CornerRadius(15 * u))
        drawRoundRect(scheme.primary, at(4f, 2f), Size(68 * u, 108 * u), CornerRadius(15 * u), style = Stroke(3 * u))
        drawRoundRect(Color(0xFF15151E), at(13f, 12f), Size(50 * u, 74 * u), CornerRadius(8 * u))
        drawArc(Color(0xFF3A3A48), 135f, 270f, false, at(21f, 21f), Size(34 * u, 34 * u), style = Stroke(5 * u, cap = StrokeCap.Round))
        drawArc(level, 135f, 110f, false, at(21f, 21f), Size(34 * u, 34 * u), style = Stroke(5 * u, cap = StrokeCap.Round))
        drawCircle(Color(0xFFFDE68A), 3.4f * u, at(38f, 38f))
        for ((i, w) in listOf(34f, 24f).withIndex()) drawLine(Color(0xFF55556A), at(21f, 66f + i * 9), at(21f + w, 66f + i * 9), 4 * u, StrokeCap.Round)
        drawLine(scheme.primary, at(30f, 98f), at(46f, 98f), 4 * u, StrokeCap.Round)
    }
}

// --- Settings of the device -----------------------------------------------------------------------------------------

/** Loads the settings and leaves the page if the device has none (disconnected before they were read). */
@Composable
private fun SettingsPage(graph: AppGraph, title: String, onBack: () -> Unit, content: @Composable (DeviceSettings, (String, Any?) -> Unit) -> Unit) {
    val settings by graph.device.settings.collectAsStateWithLifecycle()
    Page(title, onBack) { settings?.let { content(it, graph.device::set) } ?: Hint(stringResource(R.string.connection_searching)) }
}

private fun parseInt(range: IntRange): (String) -> Int? = { it.trim().toIntOrNull()?.takeIf { v -> v in range } }

@Composable
fun MeasureSettings(graph: AppGraph, nav: Navigator) = SettingsPage(graph, stringResource(R.string.settings_measure), nav::back) { s, set ->
    val dose = doseFormat(s)
    val locale = locale()
    RowPanel {
        ChoiceEntry(
            stringResource(R.string.averaging), s.averaging,
            listOf(0 to stringResource(R.string.averaging_auto), 1 to stringResource(R.string.averaging_fast), 2 to stringResource(R.string.averaging_normal), 3 to stringResource(R.string.averaging_slow)),
        ) { set(Key.AVERAGING, it) }
    }
    Hint(stringResource(R.string.averaging_text), Modifier.padding(horizontal = 6.dp), MaterialTheme.typography.bodySmall)
    RowPanel(stringResource(R.string.tube)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Segments(s.input, listOf(0 to stringResource(R.string.internal), 1 to stringResource(R.string.external))) { set(Key.INPUT, it) }
        }
        ChoiceEntry(stringResource(R.string.external_tube), s.tubeIndex, Tube.entries.map { it.ordinal to tubeName(it) }) { set(Key.TUBE, it) }
        Fact(stringResource(if (s.calibrated) R.string.factor_calibrated else R.string.factor_data_sheet), dose.factor(s.factor))
        Entry(stringResource(R.string.calibration), subtitle = stringResource(R.string.calibration_text), onClick = { nav.open(Route.CALIBRATION) })
    }
    if (s.tube == Tube.CUSTOM) {
        RowPanel(stringResource(R.string.custom_tube)) {
            InputEntry(
                stringResource(R.string.dead_time), "${s.customDeadTime} µs", "${s.customDeadTime}", stringResource(R.string.range_hint, "10", "5000"),
                parseInt(Limits.DEAD_TIME), "µs",
            ) { set(Key.CUSTOM_DEAD_TIME, it) }
            ChoiceEntry(stringResource(R.string.tube_voltage), s.customVolts, Limits.VOLTS.map { it to "$it V" }) { set(Key.CUSTOM_VOLTS, it) }
            InputEntry(
                stringResource(R.string.factor), dose.factor(s.customFactor), Format.decimal(s.customFactor, 5, locale),
                stringResource(R.string.range_hint, Format.decimal(Limits.FACTOR.start, 5, locale), Format.decimal(Limits.FACTOR.endInclusive, 1, locale)),
                parse = { it.trim().replace(',', '.').toDoubleOrNull()?.takeIf { v -> v in Limits.FACTOR } }, suffix = "µSv/h/CPM", keyboard = KeyboardType.Decimal,
            ) { set(Key.CUSTOM_FACTOR, it) }
        }
    }
}

@Composable
fun AlarmSettings(graph: AppGraph, onBack: () -> Unit) = SettingsPage(graph, stringResource(R.string.settings_alarm), onBack) { s, set ->
    val dose = doseFormat(s)
    RowPanel(stringResource(R.string.limits)) {
        InputEntry(
            stringResource(R.string.alarm_rate), dose.rateLimit(s.alarmRate).toString(), "${s.alarmRate}", stringResource(R.string.range_hint, "1", "1000"),
            parseInt(Limits.ALARM_RATE), "µSv/h",
        ) { set(Key.ALARM_RATE, it) }
        InputEntry(
            stringResource(R.string.alarm_dose), dose.limit(s.alarmDose).toString(), "${s.alarmDose}", stringResource(R.string.range_hint, "1", "10000"),
            parseInt(Limits.ALARM_DOSE), "µSv",
        ) { set(Key.ALARM_DOSE, it) }
    }
    RowPanel(stringResource(R.string.signals)) {
        SwitchEntry(stringResource(R.string.sound), s.sound, stringResource(R.string.sound_text), Icons.Sound) { set(Key.SOUND, it) }
        SwitchEntry(stringResource(R.string.led), s.led, stringResource(R.string.led_text), Icons.Sun) { set(Key.LED, it) }
    }
}

private val ACCENTS = listOf(
    Color(0xFF8B5CF6) to R.string.accent_violet, Color(0xFF3B82F6) to R.string.accent_blue, Color(0xFF06B6D4) to R.string.accent_cyan, Color(0xFF22C55E) to R.string.accent_green,
    Color(0xFFEAB308) to R.string.accent_yellow, Color(0xFFF97316) to R.string.accent_orange, Color(0xFFEF4444) to R.string.accent_red, Color(0xFFEC4899) to R.string.accent_pink,
)

@Composable
fun DisplaySettings(graph: AppGraph, onBack: () -> Unit) = SettingsPage(graph, stringResource(R.string.settings_display), onBack) { s, set ->
    val never = stringResource(R.string.never)
    RowPanel {
        SliderEntry(stringResource(R.string.brightness), s.brightness, Limits.BRIGHTNESS, { "$it %" }) { set(Key.BRIGHTNESS, it) }
        SliderEntry(stringResource(R.string.display_off), s.timeout, Limits.TIMEOUT, { if (it == 0) never else "$it min" }) { set(Key.TIMEOUT, it) }
    }
    RowPanel {
        ChoiceEntry(
            stringResource(R.string.main_view), s.view,
            listOf(0 to stringResource(R.string.main_view_ring), 1 to stringResource(R.string.main_view_needle), 2 to stringResource(R.string.main_view_cpm), 3 to stringResource(R.string.main_view_dose)),
        ) { set(Key.VIEW, it) }
        ChoiceEntry(
            stringResource(R.string.accent), s.accent, ACCENTS.mapIndexed { i, (_, name) -> i to stringResource(name) },
            leading = { Box(Modifier.size(26.dp).background(ACCENTS.getOrElse(it) { ACCENTS[0] }.first, CircleShape)) },
        ) { set(Key.ACCENT, it) }
        SwitchEntry(stringResource(R.string.flip), s.flip, stringResource(R.string.flip_text)) { set(Key.FLIP, it) }
    }
}

@Composable
fun GeneralSettings(graph: AppGraph, onBack: () -> Unit) {
    var askBle by rememberSaveable { mutableStateOf(false) }
    val identity by graph.device.identity.collectAsStateWithLifecycle()
    SettingsPage(graph, stringResource(R.string.settings_general), onBack) { s, set ->
        RowPanel {
            InputEntry(
                stringResource(R.string.name), s.name, s.name, stringResource(R.string.name_hint, identity?.bluetoothName.orEmpty()),
                // The firmware counts bytes and doesn't allow these two characters
                parse = { it.trim().takeIf { t -> t.isNotEmpty() && t.encodeToByteArray().size <= Protocol.MAX_NAME && '"' !in t && '\\' !in t } },
                keyboard = KeyboardType.Text,
            ) { graph.device.rename(it) }
            ChoiceEntry(stringResource(R.string.device_language), s.language, Language.ALL.drop(1).mapIndexed { i, (_, name) -> i to name }) { set(Key.LANGUAGE, it) }
            ChoiceEntry(stringResource(R.string.unit), if (s.rem) 1 else 0, listOf(0 to "Sievert (µSv)", 1 to "Rem (mRem)")) { set(Key.UNIT, it) }
            SwitchEntry(stringResource(R.string.time12), s.time12, stringResource(R.string.time12_text)) { set(Key.TIME12, it) }
        }
        RowPanel {
            SwitchEntry(stringResource(R.string.power_save), s.powerSave, stringResource(R.string.power_save_text), Icons.Battery) { set(Key.POWER_SAVE, it) }
            Entry(stringResource(R.string.ble_off), subtitle = stringResource(R.string.ble_off_text), icon = Icons.Bluetooth) { askBle = true }
        }
    }
    if (askBle) {
        ConfirmDialog(stringResource(R.string.ble_off), stringResource(R.string.ble_off_question), stringResource(R.string.turn_off), danger = true, onDismiss = { askBle = false }) {
            graph.device.set(Key.BLE, false)
        }
    }
}

// --- Info -----------------------------------------------------------------------------------------------------------

@Composable
fun InfoScreen(graph: AppGraph, onBack: () -> Unit) {
    val identity by graph.device.identity.collectAsStateWithLifecycle()
    val info by graph.device.info.collectAsStateWithLifecycle()
    val live by graph.device.live.collectAsStateWithLifecycle()
    val locale = locale()
    LaunchedEffect(Unit) {
        while (true) {
            graph.device.refreshInfo()
            delay(5_000)
        }
    }
    Page(stringResource(R.string.device_info), onBack) {
        identity?.let {
            RowPanel {
                Fact(stringResource(R.string.model), it.hardware)
                Fact(stringResource(R.string.revision), if (it.revision == 0) stringResource(R.string.unknown) else "${it.revision}")
                Fact(stringResource(R.string.firmware), "GeigerOS ${it.firmware}")
                Fact(stringResource(R.string.serial), it.serial)
                Fact(stringResource(R.string.bluetooth_name), it.bluetoothName)
                Fact(stringResource(R.string.flash), "${it.flashMb} MB")
                info?.let { i -> Fact(stringResource(R.string.factory_test), stringResource(if (i.tested) R.string.passed else R.string.unknown)) }
            }
        }
        info?.let {
            RowPanel(stringResource(R.string.state)) {
                live?.let { l ->
                    Fact(stringResource(R.string.battery), "${l.battery} % · ${Format.decimal(it.batteryVolts, 2, locale)} V")
                    Fact(stringResource(R.string.tube_voltage), "${l.volts} V")
                }
                it.cycles?.let { n -> Fact(stringResource(R.string.charge_cycles), Format.decimal(n, 1, locale)) }
                Fact(stringResource(R.string.uptime), Format.duration(it.uptime))
                Fact(stringResource(R.string.clock), deviceTime(it.time))
                Fact(
                    stringResource(R.string.sd_card),
                    when (it.card) {
                        DeviceInfo.CARD_NONE -> stringResource(R.string.no_card)
                        DeviceInfo.CARD_READY -> stringResource(R.string.used_of, Format.size(it.cardUsedMb * 1_000_000, locale), Format.size(it.cardMb * 1_000_000, locale))
                        else -> stringResource(R.string.card_error)
                    },
                )
                if (it.ip.isNotEmpty()) Fact(stringResource(R.string.wifi), it.ip + if (it.rssi != 0) " · ${it.rssi} dBm" else "")
            }
            RowPanel(stringResource(R.string.processor)) {
                Fact(stringResource(R.string.core, 0), "${it.cpu0} %")
                Fact(stringResource(R.string.core, 1), "${it.cpu1} %")
                Fact(stringResource(R.string.memory_free), Format.size(it.heap, locale))
                Fact(stringResource(R.string.memory_lowest), Format.size(it.heapMin, locale))
            }
        }
    }
}

/** The device counts its local time as if it were UTC. */
@Composable
private fun deviceTime(seconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale()).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(seconds * 1000))
