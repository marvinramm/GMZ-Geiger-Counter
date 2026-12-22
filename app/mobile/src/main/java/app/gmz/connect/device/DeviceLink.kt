// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import app.gmz.connect.protocol.DeviceException
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.Live
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

enum class LinkProblem {
    BLUETOOTH_OFF, NO_PERMISSION, NOT_FOUND, LOST, TIMEOUT, PAIRING, BOND_LOST, WRONG_DEVICE,
}

class LinkException(val problem: LinkProblem, detail: String = "") : Exception("$problem $detail")

/** An open connection to a device: real (BleLink) or simulated (DemoLink). Carries raw texts and packets. */
interface DeviceLink {
    val identity: Identity

    /** Largest data packet including the 4 bytes of the position. */
    val dataPacketSize: Int

    /** Live packets (28 bytes). */
    val live: Flow<ByteArray>

    /** Answers and events as JSON texts. */
    val messages: Flow<String>

    /** Pairs if necessary and switches the notifications on. */
    suspend fun start(onPairing: () -> Unit)
    suspend fun send(json: String)
    suspend fun sendData(packet: ByteArray)

    /** Short connection intervals during a firmware transfer. */
    suspend fun setFast(on: Boolean)
    suspend fun awaitClosed(): LinkException
    fun close()
}

/** Opens connections. [patient] waits without a time limit until the device is in range. */
interface Connector {
    val bluetoothOn: StateFlow<Boolean>
    suspend fun open(address: String, patient: Boolean): DeviceLink
}

/** Commands and answers on top of a link. One command at a time, as the device works on them one after the other. */
class Session(val link: DeviceLink, private val scope: CoroutineScope) {
    private val mutex = Mutex()
    private var id = 0
    private var waiting: Pair<Int, CompletableDeferred<JSONObject>>? = null

    private val _events = MutableSharedFlow<JSONObject>(extraBufferCapacity = 64)
    val events: SharedFlow<JSONObject> = _events

    /** Runs until the scope is cancelled. */
    fun listen(onLive: (Live) -> Unit) {
        scope.launch { link.live.collect { packet -> Live.parse(packet)?.let(onLive) } }
        scope.launch { link.messages.collect(::receive) }
    }

    private fun receive(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (json.has("ev")) {
            _events.tryEmit(json)
            return
        }
        val (expected, answer) = waiting ?: return
        // An overloaded device answers without an id
        if (!json.has("id") || json.isNull("id") || json.optInt("id") == expected) answer.complete(json)
    }

    suspend fun request(cmd: String, timeout: Long = 6_000, fill: JSONObject.() -> Unit = {}): JSONObject {
        repeat(BUSY_RETRIES) {
            try {
                return requestOnce(cmd, timeout, fill)
            } catch (e: DeviceException) {
                if (e.code != "busy" || cmd.startsWith("fw.")) throw e
                delay(400)
            }
        }
        return requestOnce(cmd, timeout, fill)
    }

    private suspend fun requestOnce(cmd: String, timeout: Long, fill: JSONObject.() -> Unit): JSONObject = mutex.withLock {
        val answer = CompletableDeferred<JSONObject>()
        waiting = ++id to answer
        try {
            link.send(JSONObject().put("id", id).put("cmd", cmd).apply(fill).toString())
            val json = withTimeout(timeout) { answer.await() }
            if (!json.optBoolean("ok")) throw DeviceException(json.optString("err", "unknown"))
            json
        } catch (_: TimeoutCancellationException) {
            throw LinkException(LinkProblem.TIMEOUT, cmd)
        } finally {
            waiting = null
        }
    }

    private companion object {
        const val BUSY_RETRIES = 3
    }
}
