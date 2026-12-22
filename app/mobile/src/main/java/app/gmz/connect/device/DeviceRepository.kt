// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import app.gmz.connect.data.Prefs
import app.gmz.connect.data.SavedDevice
import app.gmz.connect.protocol.Calibration
import app.gmz.connect.protocol.DeviceException
import app.gmz.connect.protocol.DeviceInfo
import app.gmz.connect.protocol.DeviceSettings
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.Key
import app.gmz.connect.protocol.Live
import app.gmz.connect.protocol.Quality
import app.gmz.connect.protocol.TimedCount
import app.gmz.connect.protocol.floats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.TimeZone

enum class StopReason { BLUETOOTH_OFF, NO_PERMISSION, NOT_FOUND, PAIRING, BOND_LOST, WRONG_DEVICE, APP_TOO_OLD }

sealed interface Connection {
    val device: SavedDevice?

    data object None : Connection {
        override val device = null
    }

    data class Connecting(override val device: SavedDevice, val again: Boolean) : Connection
    data class Pairing(override val device: SavedDevice) : Connection
    data class Ready(override val device: SavedDevice) : Connection

    /** Only [StopReason.BLUETOOTH_OFF] continues by itself, everything else needs the user. */
    data class Stopped(override val device: SavedDevice, val reason: StopReason) : Connection
}

data class Sample(val time: Long, val rate: Float, val cpm: Float, val cps: Int)

/** Something the user should see briefly. */
sealed interface Notice {
    data class Refused(val code: String) : Notice
    data object NoConnection : Notice
    data object CalibrationSaved : Notice
    data object CalibrationReset : Notice
    data object Found : Notice
    data object FileDeleted : Notice
}

data class AlarmEvent(val rate: Float, val dose: Float)

/** The connected device: keeps the connection, holds all values and sends the commands. */
class DeviceRepository(
    val scope: CoroutineScope,
    private val prefs: Prefs,
    private val bluetooth: Connector,
    private val now: () -> Long = System::currentTimeMillis,
    private val demo: () -> Connector,
) {
    private val _connection = MutableStateFlow<Connection>(Connection.None)
    val connection: StateFlow<Connection> = _connection.asStateFlow()

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _identity = MutableStateFlow<Identity?>(null)
    val identity: StateFlow<Identity?> = _identity.asStateFlow()

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live.asStateFlow()

    private val _samples = MutableStateFlow<List<Sample>>(emptyList())
    val samples: StateFlow<List<Sample>> = _samples.asStateFlow()

    /** Mean count rate of the last minutes, oldest first. */
    private val _history = MutableStateFlow<List<Float>>(emptyList())
    val history: StateFlow<List<Float>> = _history.asStateFlow()

    /** Relative standard deviation of the count rate. */
    private val _error = MutableStateFlow<Float?>(null)
    val error: StateFlow<Float?> = _error.asStateFlow()

    private val _settings = MutableStateFlow<DeviceSettings?>(null)
    val settings: StateFlow<DeviceSettings?> = _settings.asStateFlow()

    private val _count = MutableStateFlow(TimedCount())
    val count: StateFlow<TimedCount> = _count.asStateFlow()

    private val _calibration = MutableStateFlow(Calibration())
    val calibration: StateFlow<Calibration> = _calibration.asStateFlow()

    private val _info = MutableStateFlow<DeviceInfo?>(null)
    val info: StateFlow<DeviceInfo?> = _info.asStateFlow()

    private val _alarms = MutableSharedFlow<AlarmEvent>(extraBufferCapacity = 8)
    val alarms: SharedFlow<AlarmEvent> = _alarms

    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val notices: SharedFlow<Notice> = _notices

    /** Called for every live packet, for the recorder. */
    var onSample: (Sample, Live) -> Unit = { _, _ -> }

    /** No other commands during a firmware transfer. */
    @Volatile var quiet = false

    private val quality = Quality()
    private var target: SavedDevice? = null
    private var demoDevice: Connector? = null
    private var job: Job? = null
    private var settingsJob: Job? = null

    // --- Connection -------------------------------------------------------------------------------------------------

    fun connect(device: SavedDevice) {
        if (device.address != target?.address) clear()
        target = device
        prefs.activeDevice = device.address
        start()
    }

    fun connectDemo() = connect(SavedDevice(SavedDevice.DEMO, "GMZ-${DemoDevice.SERIAL}", "GMZ-${DemoDevice.SERIAL}"))

    /** Connects the last device again, unless the user has disconnected it. */
    fun restore() {
        if (target != null) return
        prefs.devices.value.firstOrNull { it.address == prefs.activeDevice }?.let(::connect)
    }

    fun disconnect() {
        prefs.activeDevice = ""
        target = null
        demoDevice = null
        stop()
        clear()
        _connection.value = Connection.None
    }

    fun forget(device: SavedDevice) {
        if (target?.address == device.address) disconnect()
        prefs.forgetDevice(device.address)
    }

    fun retry() {
        if (target != null) start()
    }

    /** Closes the connection while the app is in the background, [resume] opens it again. */
    fun pause() = stop()

    fun resume() {
        if (target != null && job?.isActive != true) start()
    }

    private fun start() {
        val device = target ?: return
        val old = job
        stop()
        _connection.value = Connection.Connecting(device, again = _live.value != null)
        val connector = if (device.isDemo) demoDevice ?: demo().also { demoDevice = it } else bluetooth
        job = scope.launch {
            old?.join() // the old connection must be closed first
            keepConnected(device, connector)
        }
    }

    private fun stop() {
        job?.cancel()
        job = null
        _session.value = null
    }

    private fun clear() {
        _identity.value = null
        _live.value = null
        _samples.value = emptyList()
        _history.value = emptyList()
        _error.value = null
        _settings.value = null
        _count.value = TimedCount()
        _calibration.value = Calibration()
        _info.value = null
        quality.reset()
    }

    private suspend fun keepConnected(device: SavedDevice, connector: Connector) {
        val known = device.isDemo || prefs.devices.value.any { it.address == device.address }
        var connectedOnce = _live.value != null
        var failures = 0
        var bondFailures = 0

        fun stopped(reason: StopReason) {
            _connection.value = Connection.Stopped(device, reason)
        }

        while (true) {
            if (!connector.bluetoothOn.value) {
                stopped(StopReason.BLUETOOTH_OFF)
                connector.bluetoothOn.first { it }
                delay(BLUETOOTH_START_MS)
                failures = 0
            }
            _connection.value = Connection.Connecting(target ?: device, connectedOnce)
            var link: DeviceLink? = null
            try {
                link = connector.open(device.address, patient = failures >= PATIENT_AFTER)
                _identity.value = link.identity
                if (!link.identity.supported) {
                    stopped(StopReason.APP_TOO_OLD)
                    return
                }
                link.start(onPairing = { _connection.value = Connection.Pairing(device) })
                connectedOnce = true
                failures = 0
                bondFailures = 0
                serve(link, device)
                delay(AFTER_LOSS_MS)
            } catch (e: LinkException) {
                when (e.problem) {
                    LinkProblem.BLUETOOTH_OFF -> delay(200)
                    LinkProblem.NO_PERMISSION -> return stopped(StopReason.NO_PERMISSION)
                    LinkProblem.PAIRING -> return stopped(StopReason.PAIRING)
                    LinkProblem.WRONG_DEVICE -> return stopped(StopReason.WRONG_DEVICE)
                    // Once can also be a bad moment, twice in a row is a deleted pairing
                    LinkProblem.BOND_LOST -> if (++bondFailures >= 2) return stopped(StopReason.BOND_LOST)
                    LinkProblem.NOT_FOUND, LinkProblem.LOST, LinkProblem.TIMEOUT -> {
                        failures++
                        if (!known && !connectedOnce && failures >= GIVE_UP_AFTER) return stopped(StopReason.NOT_FOUND)
                    }
                }
                delay(minOf(1000L * (failures + 1), 5000L))
            } finally {
                link?.close()
            }
        }
    }

    /** Runs until the connection is lost. */
    private suspend fun serve(link: DeviceLink, device: SavedDevice) = coroutineScope {
        val session = Session(link, this)
        launch(start = CoroutineStart.UNDISPATCHED) { session.events.collect { onEvent(it) } }
        session.listen(::onLive)
        val saved = device.with(link.identity)
        target = saved
        prefs.saveDevice(saved)
        quality.reset()
        _session.value = session
        _connection.value = Connection.Ready(saved)
        launch { prepare(session) }
        launch { poll(session) }
        link.awaitClosed()
        _session.value = null
        _connection.value = Connection.Connecting(saved, again = true)
        coroutineContext.cancelChildren()
    }

    private suspend fun prepare(session: Session) {
        attempt { session.request("time") { put("t", localSeconds()) } }
        attempt { loadSettings(session) }
        attempt { loadHistory(session) }
        attempt { _count.value = TimedCount.parse(session.request("count.get")) }
        attempt { _calibration.value = Calibration.parse(session.request("cal.get")) }
        attempt { _info.value = DeviceInfo.parse(session.request("info")) }
    }

    /** The device has no time zone, it wants the local time as if it were UTC. */
    private fun localSeconds(): Long = now().let { (it + TimeZone.getDefault().getOffset(it)) / 1000 }

    private suspend fun poll(session: Session) {
        var seconds = 0
        while (true) {
            delay(1000)
            seconds++
            if (quiet) continue
            val live = _live.value
            if (live?.counting == true || _count.value.running) attempt { _count.value = TimedCount.parse(session.request("count.get")) }
            if (live?.calibrating == true || _calibration.value.active) attempt { _calibration.value = Calibration.parse(session.request("cal.get")) }
            if (seconds % 60 == 0) attempt { loadHistory(session) }
        }
    }

    /** For background requests: errors are not worth a message, the next attempt follows. */
    private suspend fun attempt(block: suspend () -> Unit) {
        if (quiet) return
        try {
            block()
        } catch (_: LinkException) {
        } catch (_: DeviceException) {
        }
    }

    private suspend fun loadSettings(session: Session) {
        val json = session.request("get").getJSONObject("set")
        _settings.value = DeviceSettings(json)
        val name = json.optString(Key.NAME)
        val saved = target ?: return
        if (name.isNotEmpty() && name != saved.name) rename(saved.copy(name = name))
    }

    private fun rename(saved: SavedDevice) {
        target = saved
        prefs.saveDevice(saved)
        _identity.update { it?.copy(name = saved.name) }
        _connection.update { if (it is Connection.Ready) Connection.Ready(saved) else it }
    }

    private suspend fun loadHistory(session: Session) {
        _history.value = session.request("history").optJSONArray("cpm").floats()
    }

    private fun onLive(live: Live) {
        val sample = Sample(now(), live.rate, live.cpm.toFloat(), live.cps)
        if (_live.value?.external != live.external) quality.reset()
        quality.add(live.cps, live.cpm, _settings.value?.averaging ?: 0)
        _error.value = quality.error
        _live.value = live
        _samples.update { old -> (if (old.size >= MAX_SAMPLES) old.drop(old.size - MAX_SAMPLES + 1) else old) + sample }
        onSample(sample, live)
    }

    private fun onEvent(json: JSONObject) {
        when (json.optString("ev")) {
            "alarm" -> _alarms.tryEmit(AlarmEvent(json.optDouble("rate", 0.0).toFloat(), json.optDouble("dose", 0.0).toFloat()))
            "count" -> background { _count.value = TimedCount.parse(it.request("count.get")) }
            "cal" -> background { _calibration.value = Calibration.parse(it.request("cal.get")) }
            "set" -> {
                // Several changes in a row are read once
                settingsJob?.cancel()
                settingsJob = background {
                    delay(300)
                    loadSettings(it)
                }
            }
        }
    }

    private fun background(block: suspend (Session) -> Unit): Job = scope.launch {
        val session = _session.value ?: return@launch
        attempt { block(session) }
    }

    // --- Commands ---------------------------------------------------------------------------------------------------

    fun notify(notice: Notice) {
        _notices.tryEmit(notice)
    }

    /** Runs a command for the user. Failures are shown and return null. */
    suspend fun <T> perform(block: suspend (Session) -> T): T? {
        val session = _session.value
        if (session == null) {
            notify(Notice.NoConnection)
            return null
        }
        return try {
            block(session)
        } catch (e: DeviceException) {
            notify(Notice.Refused(e.code))
            null
        } catch (_: LinkException) {
            notify(Notice.NoConnection)
            null
        }
    }

    private fun run(block: suspend (Session) -> Unit) = scope.launch { perform(block) }

    /** Changes a setting. The app shows the new value at once and goes back if the device refuses it. */
    fun set(key: String, value: Any?) {
        val before = _settings.value ?: return
        _settings.value = before.with(key, value)
        scope.launch {
            val ok = perform { it.request("set") { put("key", key).put("value", value ?: JSONObject.NULL) } }
            if (ok == null) _settings.value = before
        }
    }

    fun rename(name: String) = run { session ->
        session.request("set") { put("key", Key.NAME).put("value", name) }
        loadSettings(session)
    }

    fun reset(what: String) = run { it.request("reset") { put("what", what) } }
    fun silence() = run { it.request("silence") }

    fun beep() = run {
        it.request("beep")
        notify(Notice.Found)
    }

    fun restart() = run { it.request("restart") }
    fun factoryReset() = run { it.request("factory", timeout = 10_000) { put("confirm", true) } }

    /** Switches the device off. There is nothing to reconnect to then. */
    fun switchOff() = scope.launch {
        if (perform { it.request("off") } != null) {
            delay(300)
            disconnect()
        }
    }

    fun startCount(minutes: Int, card: Boolean) = run {
        it.request("count.start") { put("min", minutes).put("sd", card) }
        _count.value = TimedCount(TimedCount.State.RUNNING, minutes)
    }

    fun stopCount() = run {
        it.request("count.stop")
        _count.value = TimedCount.parse(it.request("count.get"))
    }

    fun startCalibration(minutes: Int) = run {
        it.request("cal.start") { put("min", minutes) }
        _calibration.value = Calibration.parse(it.request("cal.get"))
    }

    fun stopCalibration() = run {
        it.request("cal.stop")
        _calibration.value = Calibration()
    }

    fun applyCalibration() = run {
        it.request("cal.apply")
        _calibration.value = Calibration()
        loadSettings(it)
        notify(Notice.CalibrationSaved)
    }

    fun resetFactor() = run {
        it.request("set") { put("key", Key.FACTOR).put("value", JSONObject.NULL) }
        loadSettings(it)
        notify(Notice.CalibrationReset)
    }

    /** Reads everything again. */
    fun refresh() = background(::prepare)

    fun refreshInfo() = background { _info.value = DeviceInfo.parse(it.request("info")) }

    private companion object {
        const val MAX_SAMPLES = 600
        const val PATIENT_AFTER = 3
        const val GIVE_UP_AFTER = 3
        const val AFTER_LOSS_MS = 800L
        const val BLUETOOTH_START_MS = 1_000L
    }
}
