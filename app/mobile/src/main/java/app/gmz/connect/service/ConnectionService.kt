// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.gmz.connect.GmzApp
import app.gmz.connect.device.Connection
import app.gmz.connect.update.FirmwareUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Keeps the app alive while it stays connected in the background, records or transfers firmware. */
class ConnectionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val graph get() = (application as GmzApp).graph

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!show()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_DISCONNECT) {
            graph.recorder.stop()
            graph.device.disconnect()
            return START_NOT_STICKY
        }
        // After a restart by Android there is no intent and no activity
        graph.device.restore()
        graph.device.resume()
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        val device = graph.device
        scope.launch {
            combine(device.connection, device.live, graph.firmware.state) { _, _, _ -> }.collect { show() }
        }
        scope.launch {
            graph.serviceNeeded.distinctUntilChanged().collect { needed -> if (!needed) stopSelf() }
        }
    }

    private fun show(): Boolean {
        val device = graph.device
        val state = device.connection.value
        val progress = (graph.firmware.state.value as? FirmwareUpdater.State.Sending)?.progress
        val notification = graph.notifications.connection(state, device.live.value, device.settings.value?.rem == true, progress)
        return try {
            ServiceCompat.startForeground(this, Notifications.ID_CONNECTION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            true
        } catch (_: IllegalStateException) { // not allowed from the background
            false
        } catch (_: SecurityException) { // Bluetooth permission withdrawn
            false
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_DISCONNECT = "disconnect"

        fun start(context: Context) {
            // Only possible while the app is visible. Otherwise the next start of the app tries it again.
            runCatching { ContextCompat.startForegroundService(context, Intent(context, ConnectionService::class.java)) }
        }
    }
}

/** "Silence" in the alarm notification. */
class SilenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as GmzApp).graph
        if (graph.device.connection.value is Connection.Ready) graph.device.silence()
        graph.notifications.clearAlarm()
    }
}
