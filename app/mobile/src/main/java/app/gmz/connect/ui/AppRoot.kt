// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.device.Connection
import app.gmz.connect.device.Notice
import app.gmz.connect.device.StopReason
import app.gmz.connect.update.FirmwareUpdater

/** Pages for a connected device are only shown once it has sent values. Until then there is the search page. */
@Composable
fun AppRoot(graph: AppGraph, start: List<Route> = emptyList(), view: LiveView = LiveView.RATE, requested: Route? = null, onRequestDone: () -> Unit = {}) {
    val app by graph.prefs.app.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val live by graph.device.live.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(graph, resources) {
        graph.device.notices.collect { notice: Notice ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resources.getString(noticeText(notice)))
        }
    }

    if (!app.onboarded) {
        Onboarding(graph)
        return
    }
    val blocked = (connection as? Connection.Stopped)?.reason.let { it != null && it != StopReason.BLUETOOTH_OFF }
    val inDevice = live != null && connection !is Connection.None && !blocked
    Box(Modifier.fillMaxSize().then(if (app.keepScreenOn && inDevice) Modifier.keepScreenOn() else Modifier)) {
        key(inDevice) {
            val nav = if (inDevice) rememberNavigator(*start.ifEmpty { listOf(Route.LIVE) }.toTypedArray()) else rememberNavigator(*start.filter { it == Route.APP || it == Route.LICENSES }.let { listOf(Route.CONNECT) + it }.toTypedArray())
            LaunchedEffect(requested) {
                if (requested == null) return@LaunchedEffect
                if (requested == Route.FIRMWARE && inDevice || requested == Route.APP) {
                    nav.open(requested)
                    onRequestDone()
                }
            }
            Shell(graph, nav, view)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp).widthIn(max = 560.dp))
    }
}

private class Tab(val route: Route, val icon: ImageVector, val label: Int)

private val TABS = listOf(
    Tab(Route.LIVE, Icons.Gauge, R.string.tab_live), Tab(Route.DOSE, Icons.Body, R.string.tab_dose_short),
    Tab(Route.MEASURE, Icons.Timer, R.string.tab_measure), Tab(Route.DEVICE, Icons.Device, R.string.tab_device),
)

@Composable
private fun Shell(graph: AppGraph, nav: Navigator, view: LiveView) {
    val firmware by graph.firmware.state.collectAsStateWithLifecycle()
    val busy = firmware is FirmwareUpdater.State.Sending || firmware is FirmwareUpdater.State.Finishing
    val tabs = nav.current.isTab && !busy
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val rail = maxWidth >= 600.dp
        val pages = @Composable { modifier: Modifier ->
            Column(modifier) {
                if (nav.current == Route.LIVE) {
                    Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppUpdateBanner(graph)
                        FirmwareBanner(graph) { nav.open(Route.FIRMWARE) }
                    }
                }
                NavigationHost(nav, Modifier.weight(1f)) { Pages(it, graph, nav, view) }
            }
        }
        if (rail) {
            Row {
                if (tabs) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Spacer(Modifier.weight(1f))
                        for (t in TABS) NavigationRailItem(nav.current == t.route, { nav.select(t.route) }, { Icon(t.icon, null) }, label = { FitText(stringResource(t.label)) })
                        Spacer(Modifier.weight(1f))
                    }
                }
                pages(Modifier.weight(1f))
            }
        } else {
            Column {
                pages(Modifier.weight(1f).then(if (tabs) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier))
                if (tabs) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        for (t in TABS) NavigationBarItem(nav.current == t.route, { nav.select(t.route) }, { Icon(t.icon, null) }, label = { FitText(stringResource(t.label)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Pages(route: Route, graph: AppGraph, nav: Navigator, view: LiveView) {
    when (route) {
        Route.CONNECT -> ConnectScreen(graph, nav)
        Route.LIVE -> LiveScreen(graph, view)
        Route.DOSE -> DoseScreen(graph)
        Route.MEASURE -> MeasureScreen(graph, nav)
        Route.DEVICE -> DeviceScreen(graph, nav)
        Route.COUNT -> CountScreen(graph, nav::back)
        Route.CALIBRATION -> CalibrationScreen(graph, nav::back)
        Route.RECORDINGS -> RecordingsScreen(graph, nav::back)
        Route.LOGS -> LogsScreen(graph, nav)
        Route.LOG -> LogScreen(graph) {
            nav.back()
            graph.files.close()
        }
        Route.SET_MEASURE -> MeasureSettings(graph, nav)
        Route.SET_ALARM -> AlarmSettings(graph, nav::back)
        Route.SET_DISPLAY -> DisplaySettings(graph, nav::back)
        Route.SET_GENERAL -> GeneralSettings(graph, nav::back)
        Route.WIFI -> WifiScreen(graph, nav::back)
        Route.INFO -> InfoScreen(graph, nav::back)
        Route.FIRMWARE -> FirmwareScreen(graph, nav::back)
        Route.APP -> AppSettingsScreen(graph, nav)
        Route.LICENSES -> LicensesScreen(nav::back)
    }
}
