// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.gmz.connect.MainActivity
import app.gmz.connect.R
import app.gmz.connect.device.AlarmEvent
import app.gmz.connect.device.Connection
import app.gmz.connect.protocol.Live
import app.gmz.connect.util.DoseFormat
import app.gmz.connect.util.Format
import app.gmz.connect.util.Language

/** All notifications of the app. Every kind has its own channel, so it can be switched off separately. */
class Notifications(private val base: Context) {
    private val context get() = Language.wrap(base)
    private val manager = NotificationManagerCompat.from(base)

    fun allowed() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(base, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Also renames the channels after a change of the language. */
    fun createChannels() {
        val c = context
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CONNECTION, c.getString(R.string.channel_connection), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
                NotificationChannel(ALARM, c.getString(R.string.channel_alarm), NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) },
                NotificationChannel(UPDATES, c.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun open(route: String?, request: Int): PendingIntent = PendingIntent.getActivity(
        base, request,
        Intent(base, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, route).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun builder(channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(ACCENT)

    fun connection(state: Connection, live: Live?, rem: Boolean, firmwareProgress: Float?): Notification {
        val c = context
        val ready = state is Connection.Ready && live != null
        val dose = DoseFormat(rem)
        val name = state.device?.name.orEmpty()
        return builder(CONNECTION)
            .setContentTitle(if (ready) dose.rate(live!!.rate).toString() else name)
            .setContentText(
                when {
                    firmwareProgress != null -> c.getString(R.string.notification_firmware, Format.percent(firmwareProgress.toDouble()))
                    ready -> "$name · ${Format.number(live!!.cpm)} CPM · ${dose.dose(live.dose)}"
                    state is Connection.Stopped -> c.getString(R.string.not_connected)
                    else -> c.getString(R.string.connection_searching)
                },
            )
            .apply { if (firmwareProgress != null) setProgress(100, (firmwareProgress * 100).toInt(), false) }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open(null, 1))
            .apply {
                if (firmwareProgress == null) {
                    val stop = PendingIntent.getService(
                        base, 2, Intent(base, ConnectionService::class.java).setAction(ConnectionService.ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE,
                    )
                    addAction(0, c.getString(R.string.disconnect), stop)
                }
            }
            .build()
    }

    fun alarm(event: AlarmEvent, name: String, rem: Boolean) {
        val c = context
        val dose = DoseFormat(rem)
        val silence = PendingIntent.getBroadcast(base, 3, Intent(base, SilenceReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        post(
            ID_ALARM,
            builder(ALARM)
                .setContentTitle(c.getString(R.string.alarm_title, dose.rate(event.rate).toString()))
                .setContentText(c.getString(R.string.alarm_text, name, dose.dose(event.dose).toString()))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setColor(RED)
                .setAutoCancel(true)
                .setContentIntent(open(null, 4))
                .addAction(0, c.getString(R.string.silence), silence)
                .build(),
        )
    }

    fun clearAlarm() = manager.cancel(ID_ALARM)

    fun appUpdate(version: String) = update(ID_APP, context.getString(R.string.update_app_title, version), context.getString(R.string.update_app_text), "app-update", 5)

    fun firmwareUpdate(version: String, device: String) =
        update(ID_FIRMWARE, context.getString(R.string.update_firmware_title, version), context.getString(R.string.update_firmware_text, device), "firmware", 6)

    private fun update(id: Int, title: String, text: String, route: String, request: Int) = post(
        id,
        builder(UPDATES).setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(open(route, request)).build(),
    )

    @SuppressLint("MissingPermission")
    private fun post(id: Int, notification: Notification) {
        if (allowed()) manager.notify(id, notification)
    }

    companion object {
        const val ID_CONNECTION = 1
        private const val ID_ALARM = 2
        private const val ID_APP = 3
        private const val ID_FIRMWARE = 4
        private const val CONNECTION = "connection"
        private const val ALARM = "alarm"
        private const val UPDATES = "updates"
        private const val ACCENT = 0xFF6D3BEB.toInt()
        private const val RED = 0xFFD32F3F.toInt()
    }
}
