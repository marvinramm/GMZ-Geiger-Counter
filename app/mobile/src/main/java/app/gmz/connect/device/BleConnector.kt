// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.gmz.connect.protocol.Protocol
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow

data class FoundDevice(val address: String, val name: String, val rssi: Int, val seenAt: Long)

sealed interface ScanEvent {
    data class Found(val device: FoundDevice) : ScanEvent
    data class Failed(val code: Int) : ScanEvent
}

/** Android's Bluetooth: state, permissions, scan and connections. */
@SuppressLint("MissingPermission") // every use is behind hasPermission()
class BleConnector(private val context: Context) : Connector {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val _on = MutableStateFlow(adapter?.isEnabled == true)
    override val bluetoothOn: StateFlow<Boolean> = _on

    init {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    _on.value = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED, // protected broadcast from the Bluetooth process
        )
    }

    fun hasPermission() = PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** Android 10 and 11 only scan while the location is switched on. */
    fun locationMissing(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
        !LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))

    override suspend fun open(address: String, patient: Boolean): DeviceLink {
        val adapter = adapter ?: throw LinkException(LinkProblem.BLUETOOTH_OFF)
        if (!hasPermission()) throw LinkException(LinkProblem.NO_PERMISSION)
        if (!adapter.isEnabled) throw LinkException(LinkProblem.BLUETOOTH_OFF)
        return BleLink.open(context, adapter.getRemoteDevice(address), patient)
    }

    /** Devices with the GMZ service, as long as the flow is collected. */
    fun scan(): Flow<ScanEvent> = callbackFlow {
        val scanner = adapter?.takeIf { it.isEnabled && hasPermission() }?.bluetoothLeScanner
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name ?: result.device.address
                trySend(ScanEvent.Found(FoundDevice(result.device.address, name, result.rssi, System.currentTimeMillis())))
            }

            override fun onScanFailed(errorCode: Int) {
                trySend(ScanEvent.Failed(errorCode))
            }
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(Protocol.SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner?.startScan(listOf(filter), settings, callback) }
        awaitClose { runCatching { scanner?.stopScan(callback) } }
    }

    /**
     * Removes the pairing, needed after the device has forgotten the phone. Android has no public function for this,
     * so if the hidden one is missing the user is sent to the Bluetooth settings. Returns true if it worked.
     */
    @SuppressLint("DiscouragedPrivateApi")
    fun removeBond(address: String): Boolean = runCatching {
        val device = adapter?.getRemoteDevice(address) ?: return false
        if (device.bondState == BluetoothDevice.BOND_NONE) return true
        BluetoothDevice::class.java.getMethod("removeBond").invoke(device) as Boolean
    }.getOrDefault(false)

    companion object {
        val PERMISSIONS: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
}
