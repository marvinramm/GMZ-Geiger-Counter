// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import app.gmz.connect.protocol.WifiNetwork
import app.gmz.connect.protocol.WifiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Wi-Fi of the device: off, its own network, or part of another one. */
class DeviceWifi(private val device: DeviceRepository) {
    private val _state = MutableStateFlow<WifiState?>(null)
    val state: StateFlow<WifiState?> = _state.asStateFlow()

    /** Null while searching. */
    private val _networks = MutableStateFlow<List<WifiNetwork>?>(null)
    val networks: StateFlow<List<WifiNetwork>?> = _networks.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun refresh() = device.scope.launch {
        device.perform { _state.value = WifiState.parse(it.request("wifi.get")) }
    }

    fun scan() = device.scope.launch {
        _networks.value = null
        _networks.value = device.perform { WifiNetwork.parseList(it.request("wifi.scan", timeout = 20_000)) }.orEmpty()
    }

    fun change(mode: String, ssid: String? = null, password: String? = null) = device.scope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        try {
            device.perform { session ->
                session.request("wifi", timeout = 10_000) {
                    put("mode", mode)
                    if (ssid != null) put("ssid", ssid).put("pass", password.orEmpty())
                }
                _state.value = WifiState.parse(session.request("wifi.get"))
                // Joining a network takes a few seconds until there is an address
                var attempts = 0
                while (mode != WifiState.OFF && _state.value.let { it == null || !it.connected || it.ip.isBlank() } && attempts++ < 15) {
                    delay(1000)
                    _state.value = WifiState.parse(session.request("wifi.get"))
                }
            }
        } finally {
            _busy.value = false
        }
    }

    fun clear() {
        _state.value = null
        _networks.value = null
    }
}
