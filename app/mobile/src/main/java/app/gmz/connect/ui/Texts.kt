// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.gmz.connect.R
import app.gmz.connect.device.Notice
import app.gmz.connect.device.StopReason
import app.gmz.connect.protocol.DeviceSettings
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Tube
import app.gmz.connect.util.DoseFormat
import java.util.Locale

@Composable
fun locale(): Locale = LocalConfiguration.current.locales[0]

/** Follows the unit that is set on the device, so both always show the same. */
@Composable
fun doseFormat(settings: DeviceSettings?): DoseFormat {
    val locale = locale()
    val rem = settings?.rem == true
    return remember(rem, locale) { DoseFormat(rem, locale) }
}

@StringRes
fun levelName(level: Level) = when (level) {
    Level.NORMAL -> R.string.level_normal
    Level.ELEVATED -> R.string.level_elevated
    Level.HIGH -> R.string.level_high
    Level.ALARM -> R.string.level_alarm
    Level.DANGER -> R.string.level_danger
}

@Composable
fun tubeName(tube: Tube): String = tube.label ?: stringResource(if (tube == Tube.TYPE_B) R.string.tube_type_b else R.string.tube_custom)

/** Text for the error codes of the protocol. */
@StringRes
fun errorText(code: String) = when (code) {
    "range", "key" -> R.string.err_range
    "card" -> R.string.err_card
    "state" -> R.string.err_state
    "busy" -> R.string.err_busy
    "memory" -> R.string.err_memory
    "wifi" -> R.string.err_wifi
    "package" -> R.string.err_package
    "model" -> R.string.err_model
    "revision" -> R.string.err_revision
    "size" -> R.string.err_size
    "flash" -> R.string.err_flash
    "checksum" -> R.string.err_checksum
    "interrupted" -> R.string.err_interrupted
    "unknown" -> R.string.err_unknown
    else -> R.string.err_other
}

@StringRes
fun noticeText(notice: Notice) = when (notice) {
    is Notice.Refused -> errorText(notice.code)
    Notice.NoConnection -> R.string.err_connection
    Notice.CalibrationSaved -> R.string.calibration_saved
    Notice.CalibrationReset -> R.string.calibration_was_reset
    Notice.Found -> R.string.find_done
    Notice.FileDeleted -> R.string.log_deleted
}

data class StopText(@param:StringRes val title: Int, @param:StringRes val text: Int)

fun stopText(reason: StopReason) = when (reason) {
    StopReason.BLUETOOTH_OFF -> StopText(R.string.stop_bluetooth, R.string.stop_bluetooth_text)
    StopReason.NO_PERMISSION -> StopText(R.string.stop_permission, R.string.stop_permission_text)
    StopReason.NOT_FOUND -> StopText(R.string.stop_not_found, R.string.stop_not_found_text)
    StopReason.PAIRING -> StopText(R.string.stop_pairing, R.string.stop_pairing_text)
    StopReason.BOND_LOST -> StopText(R.string.stop_bond, R.string.stop_bond_text)
    StopReason.WRONG_DEVICE -> StopText(R.string.stop_wrong, R.string.stop_wrong_text)
    StopReason.APP_TOO_OLD -> StopText(R.string.stop_app_old, R.string.stop_app_old_text)
}
