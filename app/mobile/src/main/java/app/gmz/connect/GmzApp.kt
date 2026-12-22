// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.gmz.connect.service.ConnectionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class GmzApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Created at the first use, not in tests that build their own. */
    val graph by lazy { AppGraph(this, scope).also(::connectParts) }
    private var visible = 0
    private var pausing: Job? = null

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (visible++ == 0) shown()
            }

            override fun onActivityStopped(activity: Activity) {
                if (--visible == 0) hidden()
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun shown() {
        pausing?.cancel()
        graph.notifications.createChannels()
        graph.notifications.clearAlarm()
        graph.device.resume()
        if (graph.serviceWanted()) ConnectionService.start(this)
    }

    /** Without the option "stay connected" the connection ends a minute after the app was left. */
    private fun hidden() {
        pausing = scope.launch {
            delay(PAUSE_AFTER_MS)
            while (graph.serviceWanted()) delay(PAUSE_AFTER_MS)
            graph.device.pause()
        }
    }

    private fun connectParts(graph: AppGraph) {
        scope.launch {
            graph.serviceNeeded.distinctUntilChanged().collect { if (it && visible > 0) ConnectionService.start(this@GmzApp) }
        }
        scope.launch {
            graph.device.alarms.collect { event ->
                if (visible == 0 && graph.prefs.app.value.alarmNotifications) {
                    graph.notifications.alarm(event, graph.device.identity.value?.name.orEmpty(), graph.device.settings.value?.rem == true)
                }
            }
        }
        // A new version is announced once, for the connected or the last device
        scope.launch {
            combine(graph.updates.state, graph.device.identity) { _, _ -> }.collect { graph.announceUpdates() }
        }
    }

    private companion object {
        const val PAUSE_AFTER_MS = 60_000L
    }
}
