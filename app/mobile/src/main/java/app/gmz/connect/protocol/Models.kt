// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

import org.json.JSONArray
import org.json.JSONObject

/** Keys of the command `set`. */
object Key {
    const val NAME = "name"
    const val LANGUAGE = "lang"
    const val UNIT = "unit"
    const val TIME12 = "time12"
    const val AVERAGING = "avg"
    const val INPUT = "input"
    const val TUBE = "tube"
    const val CUSTOM_DEAD_TIME = "cDead"
    const val CUSTOM_VOLTS = "cVolts"
    const val CUSTOM_FACTOR = "cFactor"
    const val FACTOR = "factor"
    const val SOUND = "sound"
    const val LED = "led"
    const val ALARM_RATE = "alarmRate"
    const val ALARM_DOSE = "alarmDose"
    const val BRIGHTNESS = "bright"
    const val TIMEOUT = "timeout"
    const val ACCENT = "accent"
    const val FLIP = "flip"
    const val VIEW = "view"
    const val POWER_SAVE = "save"
    const val BLE = "ble"
}

object Limits {
    val ALARM_RATE = 1..1000
    val ALARM_DOSE = 1..10000
    val BRIGHTNESS = 5..100
    val TIMEOUT = 0..60
    val DEAD_TIME = 10..5000
    val VOLTS = listOf(250, 300, 350, 400, 450)
    val FACTOR = 0.00005..0.5
    val COUNT_MINUTES = 1..995
    val CALIBRATION_MINUTES = 1..240
}

/** External tubes with their data sheet factor in µSv/h per CPM. The custom tube uses the setting `cFactor`. */
enum class Tube(val label: String?, val dataSheetFactor: Double) {
    SBM20("SBM-20", 0.005732),
    SBM19("SBM-19 / STS-6", 0.00177),
    TYPE_B(null, 0.007746),
    LUDLUM("Ludlum 44-9", 0.0004),
    CUSTOM(null, 0.0),
}

/** All settings of the device. Kept as JSON, so values of newer firmware versions survive. */
class DeviceSettings(private val json: JSONObject) {
    val name: String get() = json.optString(Key.NAME)
    val language get() = json.optInt(Key.LANGUAGE)
    val rem get() = json.optInt(Key.UNIT) == 1
    val time12 get() = json.optBoolean(Key.TIME12)
    val averaging get() = json.optInt(Key.AVERAGING)
    val input get() = json.optInt(Key.INPUT)
    val tubeIndex get() = json.optInt(Key.TUBE)
    val tube get() = Tube.entries.getOrElse(tubeIndex) { Tube.CUSTOM }
    val customDeadTime get() = json.optInt(Key.CUSTOM_DEAD_TIME)
    val customVolts get() = json.optInt(Key.CUSTOM_VOLTS)
    val customFactor get() = json.optDouble(Key.CUSTOM_FACTOR, 0.0)
    val factor get() = json.optDouble(Key.FACTOR, 0.0)
    val calibrated get() = json.optBoolean("calibrated")
    val sound get() = json.optBoolean(Key.SOUND)
    val led get() = json.optBoolean(Key.LED)
    val alarmRate get() = json.optInt(Key.ALARM_RATE, 30)
    val alarmDose get() = json.optInt(Key.ALARM_DOSE, 35)
    val brightness get() = json.optInt(Key.BRIGHTNESS, 100)
    val timeout get() = json.optInt(Key.TIMEOUT)
    val accent get() = json.optInt(Key.ACCENT)
    val flip get() = json.optBoolean(Key.FLIP)
    val view get() = json.optInt(Key.VIEW)
    val powerSave get() = json.optBoolean(Key.POWER_SAVE)

    /** Data sheet value of the selected external tube, also while a calibrated factor is active. */
    val dataSheetFactor: Double
        get() = when {
            !calibrated && factor > 0 -> factor
            tube == Tube.CUSTOM -> customFactor
            else -> tube.dataSheetFactor
        }

    fun with(key: String, value: Any?): DeviceSettings =
        DeviceSettings(JSONObject(json.toString()).put(key, value ?: JSONObject.NULL))

    fun toJson() = JSONObject(json.toString())
}

data class TimedCount(
    val state: State = State.IDLE,
    val minutes: Int = 0,
    val seconds: Int = 0,
    val counts: Long = 0,
    val cpm: Double = 0.0,
    /** Relative standard deviation (1 sigma). */
    val error: Double = 1.0,
    val rate: Double = 0.0,
    val file: String = "",
) {
    enum class State { IDLE, RUNNING, DONE }

    val running get() = state == State.RUNNING

    companion object {
        fun parse(json: JSONObject) = TimedCount(
            state = when (json.optString("state")) {
                "running" -> State.RUNNING
                "done" -> State.DONE
                else -> State.IDLE
            },
            minutes = json.optInt("min"),
            seconds = json.optInt("s"),
            counts = json.optLong("counts"),
            cpm = json.optDouble("cpm", 0.0),
            error = json.optDouble("err", 1.0),
            rate = json.optDouble("rate", 0.0),
            file = json.optString("file"),
        )
    }
}

data class Calibration(
    val state: State = State.IDLE,
    val why: String = "",
    val progress: Int = 0,
    val secondsLeft: Int = 0,
    val internalCpm: Double = 0.0,
    val externalCpm: Double = 0.0,
    val factor: Double = 0.0,
    /** Relative uncertainty of the factor (2 sigma). */
    val error: Double = 1.0,
) {
    enum class State { IDLE, SETTLING, RUNNING, DONE, FAILED }

    val active get() = state == State.SETTLING || state == State.RUNNING

    companion object {
        fun parse(json: JSONObject) = Calibration(
            state = when (json.optString("state")) {
                "settling" -> State.SETTLING
                "running" -> State.RUNNING
                "done" -> State.DONE
                "failed" -> State.FAILED
                else -> State.IDLE
            },
            why = json.optString("why"),
            progress = json.optInt("progress").coerceIn(0, 100),
            secondsLeft = json.optInt("left"),
            internalCpm = json.optDouble("int", 0.0),
            externalCpm = json.optDouble("ext", 0.0),
            factor = json.optDouble("factor", 0.0),
            error = json.optDouble("err", 1.0),
        )
    }
}

data class DeviceInfo(
    val uptime: Long,
    /** Charging cycles of the battery, null with older firmware. */
    val cycles: Double?,
    val heap: Long,
    val heapMin: Long,
    val cpu0: Int,
    val cpu1: Int,
    val card: Int,
    val cardMb: Long,
    val cardUsedMb: Long,
    val batteryVolts: Double,
    val ip: String,
    val rssi: Int,
    val time: Long,
    val tested: Boolean,
    val tubes: List<String>,
) {
    companion object {
        const val CARD_NONE = 0
        const val CARD_READY = 1

        fun parse(json: JSONObject) = DeviceInfo(
            uptime = json.optLong("uptime"),
            cycles = json.optDouble("cycles").takeIf { it.isFinite() },
            heap = json.optLong("heap"),
            heapMin = json.optLong("heapMin"),
            cpu0 = json.optInt("cpu0"),
            cpu1 = json.optInt("cpu1"),
            card = json.optInt("sd"),
            cardMb = json.optLong("sdMB"),
            cardUsedMb = json.optLong("sdUsed"),
            batteryVolts = json.optDouble("vbat", 0.0),
            ip = json.optString("ip"),
            rssi = json.optInt("rssi"),
            time = json.optLong("time"),
            tested = json.optBoolean("tested"),
            tubes = json.optJSONArray("tubes").strings(),
        )
    }
}

data class WifiState(val mode: String, val ssid: String, val password: String, val ip: String, val connected: Boolean) {
    companion object {
        const val OFF = "off"
        const val OWN = "ap"
        const val JOIN = "sta"

        fun parse(json: JSONObject) = WifiState(
            mode = json.optString("mode", OFF),
            ssid = json.optString("ssid"),
            password = json.optString("pass"),
            ip = json.optString("ip"),
            connected = json.optBoolean("connected"),
        )
    }
}

data class WifiNetwork(val ssid: String, val rssi: Int, val open: Boolean) {
    companion object {
        /** Strongest first, every name once, hidden networks left out. */
        fun parseList(json: JSONObject): List<WifiNetwork> = json.optJSONArray("nets").objects()
            .map { WifiNetwork(it.optString("ssid"), it.optInt("rssi"), it.optBoolean("open")) }
            .filter { it.ssid.isNotEmpty() }
            .sortedByDescending { it.rssi }
            .distinctBy { it.ssid }
    }
}

data class LogFile(val name: String, val size: Long)

fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> List(a.length()) { a.optJSONObject(it) }.filterNotNull() }.orEmpty()
fun JSONArray?.strings(): List<String> = this?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
fun JSONArray?.floats(): List<Float> = this?.let { a -> List(a.length()) { a.optDouble(it, 0.0).toFloat() } }.orEmpty()
