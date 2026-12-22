// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.gmz.connect.protocol.Framing
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.Protocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

/** Bluetooth connection to a device. Android allows only one GATT operation at a time, so [operation] queues them. */
@SuppressLint("MissingPermission") // checked by BleConnector before a link is opened
class BleLink private constructor(private val context: Context, private val device: BluetoothDevice) : BluetoothGattCallback(), DeviceLink {

    private enum class Kind { CONNECT, MTU, SERVICES, READ, WRITE, DESCRIPTOR }

    private class Outcome(val status: Int, val value: ByteArray? = null)

    private lateinit var gatt: BluetoothGatt
    override lateinit var identity: Identity
        private set

    private val lock = Mutex()
    @Volatile private var pending: Pair<Kind, CompletableDeferred<Outcome>>? = null
    @Volatile private var mtu = 23
    private val closed = CompletableDeferred<LinkException>()
    private val joiner = Framing.Joiner()

    private val liveChannel = Channel<ByteArray>(Channel.CONFLATED)
    private val messageChannel = Channel<String>(Channel.UNLIMITED)
    override val live: Flow<ByteArray> = liveChannel.receiveAsFlow()
    override val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** An attribute has at most 512 bytes, even if the MTU would allow more. */
    private val packetSize get() = minOf(mtu - 3, MAX_ATTRIBUTE)
    override val dataPacketSize get() = packetSize

    // --- Set-up -----------------------------------------------------------------------------------------------------

    private suspend fun connect(patient: Boolean) {
        val outcome = operation(Kind.CONNECT, if (patient) Long.MAX_VALUE else CONNECT_MS) {
            gatt = device.connectGatt(context, patient, this, BluetoothDevice.TRANSPORT_LE)
            true
        }
        if (outcome.status != BluetoothGatt.GATT_SUCCESS) throw LinkException(LinkProblem.NOT_FOUND, "status ${outcome.status}")

        // Not fatal: with the default of 23 bytes everything still works, only slower
        operation(Kind.MTU, MTU_MS, fatal = false) { gatt.requestMtu(MTU) }
        check(operation(Kind.SERVICES) { gatt.discoverServices() })
        val service = gatt.getService(Protocol.SERVICE) ?: throw LinkException(LinkProblem.WRONG_DEVICE)
        val characteristic = service.getCharacteristic(Protocol.IDENTITY) ?: throw LinkException(LinkProblem.WRONG_DEVICE)
        val json = check(operation(Kind.READ) { gatt.readCharacteristic(characteristic) }).value?.decodeToString().orEmpty()
        identity = runCatching { Identity.parse(JSONObject(json)) }.getOrElse { throw LinkException(LinkProblem.WRONG_DEVICE, json) }
    }

    override suspend fun start(onPairing: () -> Unit) {
        val bondedBefore = device.bondState == BluetoothDevice.BOND_BONDED
        try {
            if (!bondedBefore) {
                onPairing()
                pair()
            }
            subscribe(Protocol.RESPONSE)
            subscribe(Protocol.LIVE)
        } catch (e: LinkException) {
            // The phone knows the device, but the device has forgotten the phone, e.g. after a factory reset
            if (bondedBefore && e.problem == LinkProblem.LOST) {
                throw LinkException(LinkProblem.BOND_LOST, e.message.orEmpty())
            }
            throw e
        }
    }

    /** Shows Android's dialog for the 6-digit code and waits until the user has entered it. */
    private suspend fun pair() {
        val result = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val changed = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                if (changed?.address != device.address) return
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDED -> result.complete(true)
                    BluetoothDevice.BOND_NONE -> result.complete(false)
                }
            }
        }
        // Bluetooth broadcasts don't come from the system user, so they only reach exported receivers.
        // The action is protected: no other app can send it.
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            if (device.bondState == BluetoothDevice.BOND_NONE && !device.createBond()) throw LinkException(LinkProblem.PAIRING)
            val bonded = withTimeoutOrNull(PAIRING_MS) {
                while (!result.isCompleted && !closed.isCompleted) delay(100)
                if (result.isCompleted) result.await() else device.bondState == BluetoothDevice.BOND_BONDED
            }
            if (bonded != true) throw LinkException(LinkProblem.PAIRING)
        } finally {
            context.unregisterReceiver(receiver)
        }
        if (closed.isCompleted) throw closed.await()
        delay(SETTLE_MS) // some phones refuse operations directly after pairing
    }

    private suspend fun subscribe(id: UUID) {
        val c = characteristic(id)
        gatt.setCharacteristicNotification(c, true)
        val descriptor = c.getDescriptor(CLIENT_CONFIG) ?: throw LinkException(LinkProblem.WRONG_DEVICE)
        val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        check(
            operation(Kind.DESCRIPTOR) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = enable
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(descriptor)
                }
            },
        )
    }

    private fun characteristic(id: UUID) =
        gatt.getService(Protocol.SERVICE)?.getCharacteristic(id) ?: throw LinkException(LinkProblem.WRONG_DEVICE)

    // --- Data -------------------------------------------------------------------------------------------------------

    override suspend fun send(json: String) {
        for (packet in Framing.split(json, packetSize)) write(Protocol.COMMAND, packet, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
    }

    override suspend fun sendData(packet: ByteArray) = write(Protocol.DATA, packet, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)

    private suspend fun write(id: UUID, packet: ByteArray, type: Int) {
        val c = characteristic(id)
        check(
            operation(Kind.WRITE) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(c, packet, type) == BluetoothStatusCodes.SUCCESS
                } else {
                    c.writeType = type
                    @Suppress("DEPRECATION")
                    c.value = packet
                    @Suppress("DEPRECATION")
                    gatt.writeCharacteristic(c)
                }
            },
        )
    }

    override suspend fun setFast(on: Boolean) {
        gatt.requestConnectionPriority(if (on) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
    }

    override suspend fun awaitClosed() = closed.await()

    override fun close() = shut(LinkException(LinkProblem.LOST, "closed"))

    private fun shut(reason: LinkException) {
        if (!closed.complete(reason)) return
        pending?.second?.complete(Outcome(STATUS_CLOSED))
        if (this::gatt.isInitialized) {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    // --- Queue ------------------------------------------------------------------------------------------------------

    /** Starts one GATT operation and waits for its callback. Never cancelled half-way: Android would stay busy. */
    private suspend fun operation(kind: Kind, timeout: Long = OPERATION_MS, fatal: Boolean = true, start: () -> Boolean): Outcome {
        // Waiting for a device that is out of range must be possible to cancel, the link is closed then
        if (kind == Kind.CONNECT) return run(kind, timeout, fatal, start)
        return lock.withLock { withContext(NonCancellable) { run(kind, timeout, fatal, start) } }
    }

    private suspend fun run(kind: Kind, timeout: Long, fatal: Boolean, start: () -> Boolean): Outcome {
        if (closed.isCompleted) throw closed.await()
        val outcome = CompletableDeferred<Outcome>()
        pending = kind to outcome
        try {
            var started = start()
            var attempts = 0
            while (!started && attempts++ < 20 && !closed.isCompleted) { // busy for a moment, e.g. with the encryption
                delay(25)
                started = start()
            }
            if (!started) {
                if (fatal) throw LinkException(LinkProblem.LOST, "$kind refused")
                return Outcome(BluetoothGatt.GATT_FAILURE)
            }
            val result = if (timeout == Long.MAX_VALUE) outcome.await() else withTimeoutOrNull(timeout) { outcome.await() }
            if (result == null) {
                if (!fatal) return Outcome(BluetoothGatt.GATT_FAILURE)
                throw LinkException(LinkProblem.TIMEOUT, kind.name).also(::shut)
            }
            if (result.status == STATUS_CLOSED) throw closed.await()
            return result
        } finally {
            pending = null
        }
    }

    private fun check(outcome: Outcome): Outcome {
        if (outcome.status == BluetoothGatt.GATT_SUCCESS) return outcome
        throw LinkException(LinkProblem.LOST, "status ${outcome.status}")
    }

    private fun finish(kind: Kind, status: Int, value: ByteArray? = null) {
        pending?.takeIf { it.first == kind }?.second?.complete(Outcome(status, value))
    }

    // --- Callbacks (on a Bluetooth thread) --------------------------------------------------------------------------

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (!this::gatt.isInitialized) this.gatt = gatt // the callback can be faster than connectGatt()
        if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
            finish(Kind.CONNECT, status)
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
            finish(Kind.CONNECT, if (status == 0) BluetoothGatt.GATT_FAILURE else status)
            shut(LinkException(LinkProblem.LOST, "status $status"))
        }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) this.mtu = mtu
        finish(Kind.MTU, status)
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = finish(Kind.SERVICES, status)

    @Deprecated("Before Android 13")
    @Suppress("DEPRECATION")
    override fun onCharacteristicRead(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) finish(Kind.READ, status, c.value)
    }

    override fun onCharacteristicRead(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
        finish(Kind.READ, status, value)

    override fun onCharacteristicWrite(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = finish(Kind.WRITE, status)

    override fun onDescriptorWrite(gatt: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = finish(Kind.DESCRIPTOR, status)

    @Deprecated("Before Android 13")
    @Suppress("DEPRECATION")
    override fun onCharacteristicChanged(gatt: BluetoothGatt, c: BluetoothGattCharacteristic) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) c.value?.let { received(c.uuid, it.copyOf()) }
    }

    override fun onCharacteristicChanged(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = received(c.uuid, value)

    private fun received(id: UUID, value: ByteArray) {
        when (id) {
            Protocol.LIVE -> liveChannel.trySend(value)
            Protocol.RESPONSE -> joiner.add(value)?.let { messageChannel.trySend(it) }
        }
    }

    companion object {
        private const val MTU = 517
        private const val MAX_ATTRIBUTE = 512
        private const val STATUS_CLOSED = -1
        private const val CONNECT_MS = 15_000L
        private const val MTU_MS = 4_000L
        private const val OPERATION_MS = 12_000L
        private const val PAIRING_MS = 65_000L
        private const val SETTLE_MS = 400L
        private val CLIENT_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** Connects and reads the identity. Closes everything again if that fails or is cancelled. */
        suspend fun open(context: Context, device: BluetoothDevice, patient: Boolean): BleLink {
            val link = BleLink(context, device)
            try {
                link.connect(patient)
                return link
            } catch (e: Throwable) {
                link.close()
                throw e
            }
        }
    }
}
