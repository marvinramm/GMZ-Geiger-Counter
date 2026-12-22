// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.objects
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** A device the user has connected before, with the last known identity for the update check. */
data class SavedDevice(
    val address: String,
    val name: String,
    val bluetoothName: String = "",
    val hardware: String = "",
    val revision: Int = 0,
    val firmware: String = "",
    val serial: String = "",
) {
    val isDemo get() = address == DEMO

    fun with(id: Identity) = copy(
        name = id.name, bluetoothName = id.bluetoothName, hardware = id.hardware,
        revision = id.revision, firmware = id.firmware, serial = id.serial,
    )

    fun identity() = Identity(1, hardware, revision, firmware, serial, name, 0)

    companion object {
        const val DEMO = "demo"
    }
}

data class AppSettings(
    val onboarded: Boolean = false,
    val stayConnected: Boolean = false,
    val alarmNotifications: Boolean = true,
    val checkUpdates: Boolean = true,
    val dynamicColor: Boolean = true,
    val keepScreenOn: Boolean = false,
)

class Prefs(context: Context, file: String = "gmz") {
    private val p: SharedPreferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    private val _app = MutableStateFlow(
        AppSettings(
            onboarded = p.getBoolean("onboarded", false),
            stayConnected = p.getBoolean("stayConnected", false),
            alarmNotifications = p.getBoolean("alarmNotifications", true),
            checkUpdates = p.getBoolean("checkUpdates", true),
            dynamicColor = p.getBoolean("dynamicColor", true),
            keepScreenOn = p.getBoolean("keepScreenOn", false),
        ),
    )
    val app: StateFlow<AppSettings> = _app.asStateFlow()

    fun change(block: AppSettings.() -> AppSettings) {
        _app.update(block)
        val s = _app.value
        p.edit {
            putBoolean("onboarded", s.onboarded)
            putBoolean("stayConnected", s.stayConnected)
            putBoolean("alarmNotifications", s.alarmNotifications)
            putBoolean("checkUpdates", s.checkUpdates)
            putBoolean("dynamicColor", s.dynamicColor)
            putBoolean("keepScreenOn", s.keepScreenOn)
        }
    }

    private val _devices = MutableStateFlow(readDevices())
    val devices: StateFlow<List<SavedDevice>> = _devices.asStateFlow()

    fun saveDevice(device: SavedDevice) {
        if (device.isDemo) return
        writeDevices(listOf(device) + _devices.value.filter { it.address != device.address })
    }

    fun forgetDevice(address: String) = writeDevices(_devices.value.filter { it.address != address })

    private fun writeDevices(list: List<SavedDevice>) {
        _devices.value = list
        val array = JSONArray()
        for (d in list) {
            array.put(
                JSONObject().put("address", d.address).put("name", d.name).put("bt", d.bluetoothName)
                    .put("hw", d.hardware).put("rev", d.revision).put("fw", d.firmware).put("sn", d.serial),
            )
        }
        p.edit { putString("devices", array.toString()) }
    }

    private fun readDevices(): List<SavedDevice> = runCatching {
        JSONArray(p.getString("devices", "[]")).objects().map {
            SavedDevice(
                it.getString("address"), it.optString("name"), it.optString("bt"),
                it.optString("hw"), it.optInt("rev"), it.optString("fw"), it.optString("sn"),
            )
        }
    }.getOrDefault(emptyList())

    /** Address of the device that is connected automatically. Empty after the user has disconnected. */
    var activeDevice by text("activeDevice")
    var language by text("language")

    /** Last known releases and firmware lists, see UpdateRepository. */
    var releases by text("releases")
    var releasesTag by text("releasesTag")
    var manifests by text("manifests")
    var notifiedApp by text("notifiedApp")
    var notifiedFirmware by text("notifiedFirmware")
    var hiddenApp by text("hiddenApp")
    var hiddenFirmware by text("hiddenFirmware")

    var lastCheck: Long
        get() = p.getLong("lastCheck", 0)
        set(value) = p.edit { putLong("lastCheck", value) }

    private fun text(key: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = p.getString(key, "").orEmpty()
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) = p.edit { putString(key, value) }
    }
}
