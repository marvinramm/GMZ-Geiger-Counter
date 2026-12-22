// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.data.SavedDevice
import app.gmz.connect.device.BleConnector
import app.gmz.connect.device.Connection
import app.gmz.connect.device.FoundDevice
import app.gmz.connect.device.ScanEvent
import app.gmz.connect.device.StopReason
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What stands between the app and a search for devices. */
enum class Hurdle { PERMISSION, BLUETOOTH, LOCATION }

@Composable
fun ConnectScreen(graph: AppGraph, nav: Navigator) {
    val context = LocalContext.current
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val devices by graph.prefs.devices.collectAsStateWithLifecycle()
    val bluetoothOn by graph.bluetooth.bluetoothOn.collectAsStateWithLifecycle()
    var permitted by remember { mutableStateOf(graph.bluetooth.hasPermission()) }
    var noLocation by remember { mutableStateOf(graph.bluetooth.locationMissing()) }
    LifecycleResumeEffect(Unit) {
        permitted = graph.bluetooth.hasPermission()
        noLocation = graph.bluetooth.locationMissing()
        onPauseOrDispose { }
    }
    val askPermission = rememberPermissionRequest(BleConnector.PERMISSIONS) { permitted = graph.bluetooth.hasPermission() }
    val switchOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    val hurdle = when {
        !permitted -> Hurdle.PERMISSION
        !bluetoothOn -> Hurdle.BLUETOOTH
        noLocation -> Hurdle.LOCATION
        else -> null
    }
    val found = remember { mutableStateMapOf<String, FoundDevice>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val searching = hurdle == null && (connection is Connection.None || connection is Connection.Stopped)
    LaunchedEffect(searching) {
        if (!searching) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                while (true) {
                    delay(2_000)
                    val old = System.currentTimeMillis() - 12_000
                    found.values.filter { it.seenAt < old }.forEach { found.remove(it.address) }
                }
            }
            while (true) {
                var failed = false
                graph.bluetooth.scan().collectUntil { event ->
                    when (event) {
                        is ScanEvent.Found -> found[event.device.address] = event.device
                        is ScanEvent.Failed -> failed = true
                    }
                    failed
                }
                delay(6_000) // Android refuses more than five searches in 30 seconds
            }
        }
    }

    ConnectContent(
        connection = connection, hurdle = hurdle, devices = devices, found = found.values.sortedByDescending { it.rssi }, searching = searching,
        onSettings = { nav.open(Route.APP) },
        onHurdle = {
            when (it) {
                Hurdle.PERMISSION -> askPermission()
                Hurdle.BLUETOOTH -> runCatching { switchOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                Hurdle.LOCATION -> runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            }
        },
        onConnect = graph.device::connect, onForget = graph.device::forget, onDemo = graph.device::connectDemo, onCancel = graph.device::disconnect,
        onRetry = graph.device::retry,
        onRepair = { device ->
            if (graph.bluetooth.removeBond(device.address)) graph.device.retry() else runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        },
        onUpdateApp = { graph.updates.check() },
        banner = { AppUpdateBanner(graph) },
    )
}

/** Collects until [block] returns true. */
private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.collectUntil(block: (T) -> Boolean) {
    try {
        collect { if (block(it)) throw Done }
    } catch (_: Done) {
    }
}

private object Done : kotlinx.coroutines.CancellationException() {
    private fun readResolve(): Any = Done
}

/** Asks for permissions. If Android doesn't show the question any more, the page of the app in the settings opens. */
@Composable
fun rememberPermissionRequest(permissions: Array<String>, onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    var askedAt by remember { mutableLongStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result.values.all { it }
        // An answer without a visible question comes at once
        if (!granted && System.currentTimeMillis() - askedAt < 400) {
            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
        }
        onResult(granted)
    }
    return {
        askedAt = System.currentTimeMillis()
        launcher.launch(permissions)
    }
}

@Composable
fun ConnectContent(
    connection: Connection,
    hurdle: Hurdle?,
    devices: List<SavedDevice>,
    found: List<FoundDevice>,
    searching: Boolean,
    onSettings: () -> Unit,
    onHurdle: (Hurdle) -> Unit,
    onConnect: (SavedDevice) -> Unit,
    onForget: (SavedDevice) -> Unit,
    onDemo: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRepair: (SavedDevice) -> Unit,
    onUpdateApp: () -> Unit,
    banner: @Composable () -> Unit = {},
) {
    var forgetting by remember { mutableStateOf<SavedDevice?>(null) }
    Page(
        stringResource(R.string.app_name),
        actions = { IconButton(onSettings) { Icon(Icons.Sliders, stringResource(R.string.app_settings)) } },
    ) {
        banner()
        when (connection) {
            is Connection.Connecting, is Connection.Pairing, is Connection.Ready -> {
                Connecting(connection, onCancel)
                return@Page
            }
            is Connection.Stopped -> if (!(connection.reason == StopReason.BLUETOOTH_OFF && hurdle != null)) {
                Stopped(connection, onCancel, onRetry, { onRepair(connection.device) }, onUpdateApp)
                if (connection.reason != StopReason.NOT_FOUND) return@Page
            }
            Connection.None -> Unit
        }
        if (hurdle != null) {
            HurdlePanel(hurdle) { onHurdle(hurdle) }
        } else {
            SearchPanel(searching, found.isNotEmpty())
        }

        val known = devices.map { it.address }.toSet()
        val fresh = found.filter { it.address !in known }
        if (fresh.isNotEmpty()) {
            RowPanel(stringResource(R.string.nearby)) {
                for (d in fresh) {
                    Entry(d.name, subtitle = stringResource(signalText(d.rssi)) + " · ${d.rssi} dBm", icon = Icons.Device, trailing = { SignalBars(d.rssi) }) {
                        onConnect(SavedDevice(d.address, d.name, d.name))
                    }
                }
            }
        }
        if (devices.isNotEmpty()) {
            RowPanel(stringResource(R.string.my_devices)) {
                for (d in devices) {
                    val near = found.firstOrNull { it.address == d.address }
                    val label = if (d.bluetoothName.isNotEmpty() && d.bluetoothName != d.name) "${d.bluetoothName} · " else ""
                    Entry(
                        d.name, icon = Icons.Device, enabled = hurdle == null,
                        subtitle = label + if (near != null) stringResource(signalText(near.rssi)) else stringResource(R.string.not_nearby),
                        trailing = { IconButton({ forgetting = d }) { Icon(Icons.Close, stringResource(R.string.forget_device, d.name), Modifier.size(20.dp)) } },
                    ) { onConnect(d) }
                }
            }
        }
        RowPanel { Entry(stringResource(R.string.demo), subtitle = stringResource(R.string.demo_text), icon = Icons.Play, onClick = onDemo) }
    }
    forgetting?.let { d ->
        ConfirmDialog(stringResource(R.string.forget_question, d.name), stringResource(R.string.forget_text), stringResource(R.string.forget), danger = true, onDismiss = { forgetting = null }) { onForget(d) }
    }
}

@Composable
private fun SignalBars(rssi: Int) {
    val color = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.surfaceContainerHighest
    val bars = when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -80 -> 2
        else -> 1
    }
    Canvas(Modifier.size(24.dp, 20.dp)) {
        for (i in 0 until 4) {
            val x = size.width * (i + 0.5f) / 4
            drawLine(if (i < bars) color else off, Offset(x, size.height * 0.92f), Offset(x, size.height * (0.72f - 0.2f * i)), 3.5.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** The waves of the logo, spreading out while the app searches. */
@Composable
private fun Waves(active: Boolean, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val phase by if (active) {
        rememberInfiniteTransition(label = "waves").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    } else remember { mutableFloatStateOf(0.35f) }
    Box(modifier.size(190.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(190.dp)) {
            for (i in 0 until 3) {
                val t = (phase + i / 3f) % 1f
                val r = 48.dp.toPx() + t * (size.minDimension / 2 - 52.dp.toPx())
                for (middle in listOf(210f, 330f, 90f)) {
                    drawArc(color.copy(alpha = (1 - t) * 0.5f), middle - 30, 60f, false, center - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
        Image(painterResource(R.drawable.logo), null, Modifier.size(80.dp))
    }
}

@Composable
private fun SearchPanel(searching: Boolean, found: Boolean) {
    val chamber = rememberDriftingChamber(searching)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CloudChamberView(chamber, MaterialTheme.colorScheme.primary, Modifier.matchParentSize())
            Waves(searching)
        }
        Text(stringResource(if (found) R.string.choose_device else R.string.searching), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.searching_text), Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun HurdlePanel(hurdle: Hurdle, onFix: () -> Unit) {
    val (title, text, button) = when (hurdle) {
        Hurdle.PERMISSION -> Triple(R.string.stop_permission, R.string.stop_permission_text, R.string.allow)
        Hurdle.BLUETOOTH -> Triple(R.string.stop_bluetooth, R.string.stop_bluetooth_text, R.string.turn_on)
        Hurdle.LOCATION -> Triple(R.string.location_off, R.string.location_off_text, R.string.turn_on)
    }
    Empty(Icons.Bluetooth, stringResource(title), stringResource(text)) { Button(onFix) { Text(stringResource(button)) } }
}

@Composable
private fun Connecting(connection: Connection, onCancel: () -> Unit) {
    val pairing = connection is Connection.Pairing
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Waves(true)
        Text(connection.device?.name.orEmpty(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Hint(stringResource(if (pairing) R.string.pairing else R.string.connecting))
    }
    if (pairing) {
        Panel(color = MaterialTheme.colorScheme.primaryContainer) {
            val ink = MaterialTheme.colorScheme.onPrimaryContainer
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Lock, null, tint = ink)
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.pairing_title), style = MaterialTheme.typography.titleMedium, color = ink)
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.pairing_text), color = ink)
        }
    } else {
        Hint(stringResource(R.string.connecting_text), Modifier.fillMaxWidth().padding(horizontal = 24.dp), MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center))
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { OutlinedButton(onCancel) { Text(stringResource(R.string.cancel)) } }
}

@Composable
private fun Stopped(connection: Connection.Stopped, onCancel: () -> Unit, onRetry: () -> Unit, onRepair: () -> Unit, onUpdateApp: () -> Unit) {
    val text = stopText(connection.reason)
    Panel(color = MaterialTheme.colorScheme.errorContainer) {
        val ink = MaterialTheme.colorScheme.onErrorContainer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Warning, null, tint = ink)
            Spacer(Modifier.width(14.dp))
            Text(stringResource(text.title), style = MaterialTheme.typography.titleMedium, color = ink)
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(text.text), color = ink)
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            when (connection.reason) {
                StopReason.BOND_LOST -> Button(onRepair) { Text(stringResource(R.string.pair_again)) }
                StopReason.APP_TOO_OLD -> Button(onUpdateApp) { Text(stringResource(R.string.search_app_update)) }
                StopReason.BLUETOOTH_OFF -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp, color = ink)
                else -> Button(onRetry) { Text(stringResource(R.string.try_again)) }
            }
            TextButton(onCancel) { Text(stringResource(R.string.other_device), color = ink, maxLines = 1) }
        }
    }
}
