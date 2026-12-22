// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.update

import app.gmz.connect.device.DeviceRepository
import app.gmz.connect.device.LinkException
import app.gmz.connect.device.LinkProblem
import app.gmz.connect.device.Session
import app.gmz.connect.protocol.DeviceException
import app.gmz.connect.protocol.FirmwarePackage
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.PackageProblem
import app.gmz.connect.protocol.TransferWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Base64

/** Loads, checks and transfers firmware, waits for the restart and confirms the new version. */
class FirmwareUpdater(
    private val device: DeviceRepository,
    private val source: ReleaseSource,
    private val cacheDir: () -> File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Failure {
        data object Download : Failure
        data class Package(val problem: PackageProblem, val hardware: String?) : Failure

        /** Refused by the device, with the code of the protocol. */
        data class Device(val code: String) : Failure
        data object Connection : Failure
        data object NoRestart : Failure

        /** The device runs the old version again after the restart. */
        data class RolledBack(val version: String) : Failure
    }

    sealed interface State {
        data object Idle : State
        data class Loading(val version: String, val progress: Float) : State
        data class Ready(val firmware: FirmwarePackage) : State
        data class Sending(val version: String, val position: Int, val size: Int, val bytesPerSecond: Int, val interrupted: Boolean) : State {
            val progress get() = position.toFloat() / size
            val secondsLeft get() = if (bytesPerSecond > 0) (size - position) / bytesPerSecond else null
        }

        data class Finishing(val version: String) : State
        data class Done(val version: String) : State
        data class Failed(val failure: Failure) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    /** The device must not be disturbed and the app must stay alive. */
    val transferring get() = _state.value is State.Sending || _state.value is State.Finishing

    fun reset() {
        if (transferring) return
        job?.cancel()
        _state.value = State.Idle
    }

    // --- Load and check ---------------------------------------------------------------------------------------------

    fun load(offer: FirmwareOffer) {
        if (job?.isActive == true) return
        _state.value = State.Loading(offer.version, 0f)
        job = device.scope.launch {
            _state.value = try {
                val target = File(cacheDir(), "firmware.gmz")
                val hash = source.download(offer.url ?: throw IOException("no file"), target, offer.build.size) {
                    _state.value = State.Loading(offer.version, it)
                }
                if (target.length() != offer.build.size || hash != offer.build.sha256) {
                    State.Failed(Failure.Package(PackageProblem.DAMAGED, null))
                } else {
                    check(target.readBytes())
                }.also { target.delete() }
            } catch (_: IOException) {
                State.Failed(Failure.Download)
            }
        }
    }

    /** A file chosen by the user. */
    fun open(file: ByteArray) {
        if (transferring) return
        _state.value = check(file)
    }

    private fun check(file: ByteArray): State {
        val identity = device.identity.value ?: return State.Failed(Failure.Connection)
        return when (val result = FirmwarePackage.open(file, identity)) {
            is FirmwarePackage.Result.Ok -> State.Ready(result.value)
            is FirmwarePackage.Result.Bad -> State.Failed(Failure.Package(result.problem, result.header?.hardware))
        }
    }

    // --- Transfer ---------------------------------------------------------------------------------------------------

    fun install(firmware: FirmwarePackage) {
        val identity = device.identity.value ?: return
        if (transferring) return
        _state.value = State.Sending(firmware.version, 0, firmware.size, 0, false)
        job = device.scope.launch {
            device.quiet = true
            try {
                _state.value = run(firmware, identity)
            } finally {
                device.quiet = false
            }
            if (_state.value is State.Failed) device.refresh()
        }
    }

    fun cancel() {
        val running = job ?: return
        device.scope.launch {
            running.cancelAndJoin()
            _state.value = State.Idle
            runCatching { device.session.value?.request("fw.abort") }.onFailure { if (it is CancellationException) throw it }
        }
    }

    private suspend fun run(firmware: FirmwarePackage, identity: Identity): State {
        var lastProgress = now()
        var position = -1
        while (true) {
            // The device keeps an interrupted transfer for 5 minutes
            val session = withTimeoutOrNull(RESUME_MS) { connected() } ?: return State.Failed(Failure.Connection)
            if (session.link.identity.serial != identity.serial) return State.Failed(Failure.Connection)
            try {
                transfer(session, firmware)
                _state.value = State.Finishing(firmware.version)
                session.request("fw.end", timeout = 30_000)
                device.quiet = false // from here on the restarted device is read as usual
                return confirm(session, firmware.version)
            } catch (e: DeviceException) {
                return State.Failed(Failure.Device(e.code))
            } catch (_: LinkException) {
                if (_state.value is State.Finishing) return confirm(session, firmware.version) // the answer may have been lost
                val sending = _state.value as State.Sending
                if (sending.position > position) {
                    position = sending.position
                    lastProgress = now()
                }
                if (now() - lastProgress > RESUME_MS) return State.Failed(Failure.Connection)
                _state.value = sending.copy(bytesPerSecond = 0, interrupted = true)
                delay(1000)
            }
        }
    }

    private suspend fun connected(): Session = device.session.filterNotNull().first()

    private suspend fun transfer(session: Session, firmware: FirmwarePackage) = coroutineScope {
        val link = session.link
        val confirmed = Channel<Int>(Channel.UNLIMITED)
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            session.events.collect { if (it.optString("ev") == "fw") confirmed.trySend(it.optInt("pos", -1)) }
        }
        try {
            link.setFast(true)
            val begin = begin(session, firmware)
            val window = TransferWindow(
                size = firmware.size,
                window = begin.optInt("window", 4096).coerceAtLeast(512),
                chunk = link.dataPacketSize - 4,
                start = begin.optInt("pos").coerceIn(0, firmware.size),
                now = now(),
            )
            val speed = Speed()
            fun show() {
                speed.add(now(), window.confirmed)
                _state.value = State.Sending(firmware.version, window.confirmed, firmware.size, speed.bytesPerSecond, false)
            }
            show()
            while (!window.done) {
                generateSequence { confirmed.tryReceive().getOrNull() }.forEach {
                    window.confirm(it, now())
                    show()
                }
                val chunk = window.next()
                if (chunk != null) {
                    link.sendData(firmware.packet(chunk.position, chunk.length))
                    continue
                }
                if (window.done) break
                val position = withTimeoutOrNull(window.millisUntilStall(now()).coerceAtLeast(1)) { confirmed.receive() }
                if (position != null) {
                    window.confirm(position, now())
                    show()
                } else if (window.millisUntilStall(now()) == 0L) {
                    window.resend(now())
                    // Nothing for half a minute: open a new connection and continue there
                    if (window.stalls >= MAX_STALLS) {
                        link.close()
                        throw LinkException(LinkProblem.TIMEOUT, "transfer")
                    }
                }
            }
        } finally {
            listener.cancel()
            withContext(NonCancellable) { runCatching { link.setFast(false) } }
        }
    }

    /** After an interruption the device can still be busy with the old connection for a moment. */
    private suspend fun begin(session: Session, firmware: FirmwarePackage): JSONObject {
        val header = Base64.getEncoder().encodeToString(firmware.header.bytes)
        var attempts = 0
        while (true) {
            try {
                return session.request("fw.begin", timeout = 30_000) { put("header", header) }
            } catch (e: DeviceException) {
                if (e.code != "busy" || ++attempts > 6) throw e
                delay(2_500)
            }
        }
    }

    /** Waits for the restart and compares the version. */
    private suspend fun confirm(old: Session, version: String): State = try {
        withTimeout(RESTART_MS) {
            device.session.first { it !== old }
            val session = device.session.first { it != null && it !== old }!!
            val running = session.link.identity.firmware
            if (Versions.compare(running, version) == 0) State.Done(running) else State.Failed(Failure.RolledBack(running))
        }
    } catch (_: TimeoutCancellationException) {
        State.Failed(Failure.NoRestart)
    }

    /** Mean speed of the last seconds. */
    private class Speed {
        private val points = ArrayDeque<Pair<Long, Int>>()
        var bytesPerSecond = 0
            private set

        fun add(time: Long, position: Int) {
            points.addLast(time to position)
            while (points.size > 2 && time - points.first().first > 6_000) points.removeFirst()
            val (t, p) = points.first()
            if (time - t >= 1_000) bytesPerSecond = ((position - p) * 1000L / (time - t)).toInt()
        }
    }

    private companion object {
        const val RESUME_MS = 5 * 60 * 1000L
        const val RESTART_MS = 2 * 60 * 1000L
        const val MAX_STALLS = 6
    }
}
