// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import android.content.Context
import app.gmz.connect.data.Prefs
import app.gmz.connect.data.Recorder
import app.gmz.connect.data.SavedDevice
import app.gmz.connect.device.BleConnector
import app.gmz.connect.device.Connection
import app.gmz.connect.device.Connector
import app.gmz.connect.device.DemoDevice
import app.gmz.connect.device.DeviceFiles
import app.gmz.connect.device.DeviceRepository
import app.gmz.connect.device.DeviceWifi
import app.gmz.connect.protocol.Identity
import app.gmz.connect.service.Notifications
import app.gmz.connect.update.AppUpdater
import app.gmz.connect.update.FirmwareChoice
import app.gmz.connect.update.FirmwareUpdater
import app.gmz.connect.update.GitHub
import app.gmz.connect.update.ReleaseSource
import app.gmz.connect.update.UpdateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.io.File

/** All long-lived parts of the app. The tests replace the clock, the scope and the servers. */
class AppGraph(
    context: Context,
    scope: CoroutineScope,
    val now: () -> Long = System::currentTimeMillis,
    source: ReleaseSource = GitHub(),
    demo: () -> Connector = { DemoDevice(scope, now) },
) {
    val prefs = Prefs(context)
    val bluetooth = BleConnector(context)
    val notifications = Notifications(context)
    val device = DeviceRepository(scope, prefs, bluetooth, now, demo)
    val files = DeviceFiles(device)
    val wifi = DeviceWifi(device)
    val recorder = Recorder({ File(context.filesDir, "recordings") }, now)
    val updates = UpdateRepository(scope, prefs, source, BuildInfo.version(context), now)
    val appUpdater = AppUpdater(context, scope, source)
    val firmware = FirmwareUpdater(device, source, { context.cacheDir }, now)

    init {
        device.onSample = recorder::add
    }

    val serviceNeeded: Flow<Boolean> = combine(device.connection, prefs.app, recorder.running, firmware.state) { _, _, _, _ -> serviceWanted() }

    fun serviceWanted(): Boolean {
        val connection = device.connection.value
        if (connection.device == null || connection.device?.isDemo == true || !bluetooth.hasPermission()) return false
        return prefs.app.value.stayConnected || recorder.running.value != null || firmware.transferring
    }

    /** The connected device, or the last one for the search before it is connected. */
    fun knownDevice(): Identity? = when (val c = device.connection.value) {
        is Connection.None -> lastDevice()?.identity()
        else -> if (c.device?.isDemo == true) null else device.identity.value ?: c.device?.takeIf { it.hardware.isNotEmpty() }?.identity()
    }

    private fun lastDevice(): SavedDevice? = prefs.devices.value.firstOrNull { it.hardware.isNotEmpty() }

    fun announceUpdates() {
        val state = updates.state.value
        if (!prefs.app.value.checkUpdates || !notifications.allowed()) return
        state.app?.let {
            if (prefs.notifiedApp != it.version) {
                prefs.notifiedApp = it.version
                notifications.appUpdate(it.version)
            }
        }
        val known = knownDevice() ?: return
        val offer = (state.firmwareFor(known) as? FirmwareChoice.Newer)?.offer ?: return
        val key = "${known.serial} ${offer.version}"
        if (prefs.notifiedFirmware != key) {
            prefs.notifiedFirmware = key
            notifications.firmwareUpdate(offer.version, known.name)
        }
    }
}

object BuildInfo {
    fun version(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
}
