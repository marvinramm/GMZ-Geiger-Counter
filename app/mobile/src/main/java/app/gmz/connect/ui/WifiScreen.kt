// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.data.Share
import app.gmz.connect.protocol.WifiNetwork
import app.gmz.connect.protocol.WifiState

@Composable
fun WifiScreen(graph: AppGraph, onBack: () -> Unit) {
    val state by graph.wifi.state.collectAsStateWithLifecycle()
    val networks by graph.wifi.networks.collectAsStateWithLifecycle()
    val busy by graph.wifi.busy.collectAsStateWithLifecycle()
    val identity by graph.device.identity.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf<WifiNetwork?>(null) }
    LaunchedEffect(Unit) { graph.wifi.refresh() }

    Page(stringResource(R.string.wifi), onBack) {
        val s = state
        if (s == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp))
            return@Page
        }
        Panel {
            Hint(stringResource(R.string.wifi_intro))
            Spacer(Modifier.height(14.dp))
            Segments(
                if (choosing) WifiState.JOIN else s.mode,
                listOf(WifiState.OFF to stringResource(R.string.wifi_off), WifiState.OWN to stringResource(R.string.wifi_own), WifiState.JOIN to stringResource(R.string.wifi_join)),
                enabled = !busy,
            ) {
                choosing = it == WifiState.JOIN && s.mode != WifiState.JOIN
                if (choosing) graph.wifi.scan() else if (it != s.mode) graph.wifi.change(it)
            }
            if (busy) {
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (!choosing && s.mode != WifiState.OFF) {
            RowPanel {
                Fact(stringResource(R.string.network), s.ssid)
                if (s.password.isNotEmpty()) Fact(stringResource(R.string.password), s.password)
                Fact(stringResource(R.string.state), stringResource(if (s.connected) R.string.wifi_active else R.string.wifi_connecting))
                if (s.ip.isNotEmpty()) Fact(stringResource(R.string.address), s.ip)
                if (s.connected && s.ip.isNotEmpty()) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        if (s.mode == WifiState.OWN) {
                            Hint(stringResource(R.string.wifi_own_hint, s.ssid))
                        } else {
                            // Easier to type on a computer than the address
                            Hint("http://gmz-${identity?.serial}.local")
                        }
                        Spacer(Modifier.height(12.dp))
                        Button({ Share.open(context, "http://${s.ip}") }, Modifier.fillMaxWidth()) {
                            Icon(Icons.Open, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.open_browser))
                        }
                    }
                }
                if (s.mode == WifiState.JOIN) {
                    Entry(stringResource(R.string.wifi_other), onClick = {
                        choosing = true
                        graph.wifi.scan()
                    })
                }
            }
        }
        if (choosing) {
            RowPanel(stringResource(R.string.networks)) {
                val list = networks
                when {
                    list == null -> Column(Modifier.padding(20.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Hint(stringResource(R.string.wifi_searching))
                    }
                    list.isEmpty() -> Entry(stringResource(R.string.wifi_none), subtitle = stringResource(R.string.try_again), onClick = { graph.wifi.scan() })
                    else -> for (n in list) {
                        Entry(n.ssid, subtitle = stringResource(signalText(n.rssi)), icon = Icons.Wifi, enabled = !busy, onClick = { joining = n }, trailing = {
                            if (!n.open) Icon(Icons.Lock, stringResource(R.string.wifi_protected), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        })
                    }
                }
                Entry(stringResource(R.string.wifi_hidden), icon = Icons.Plus, enabled = !busy, onClick = { joining = WifiNetwork("", 0, false) })
            }
        }
    }
    joining?.let { network ->
        JoinDialog(network, onDismiss = { joining = null }) { ssid, password ->
            joining = null
            choosing = false
            graph.wifi.change(WifiState.JOIN, ssid, password)
        }
    }
}

fun signalText(rssi: Int) = when {
    rssi >= -60 -> R.string.signal_strong
    rssi >= -75 -> R.string.signal_medium
    else -> R.string.signal_weak
}

@Composable
private fun JoinDialog(network: WifiNetwork, onDismiss: () -> Unit, onJoin: (String, String) -> Unit) {
    var ssid by remember { mutableStateOf(network.ssid) }
    var password by remember { mutableStateOf("") }
    val hidden = network.ssid.isEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hidden) stringResource(R.string.wifi_hidden) else network.ssid) },
        text = {
            Column {
                if (hidden) {
                    OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.network)) }, singleLine = true)
                    Spacer(Modifier.height(10.dp))
                }
                if (network.open) {
                    Text(stringResource(R.string.wifi_open_text))
                } else {
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    Spacer(Modifier.height(10.dp))
                    Hint(stringResource(R.string.wifi_password_text), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            val ready = ssid.isNotBlank() && ssid.encodeToByteArray().size <= 32 && (network.open || hidden && password.isEmpty() || password.length in 8..63)
            TextButton({ onJoin(ssid, password) }, enabled = ready) { Text(stringResource(R.string.connect)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
