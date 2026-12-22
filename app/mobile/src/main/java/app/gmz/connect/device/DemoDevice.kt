// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Live
import app.gmz.connect.protocol.PackageHeader
import app.gmz.connect.protocol.Protocol
import app.gmz.connect.protocol.Tube
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A simulated GMZ-06 that speaks the real protocol, so the demo mode and the tests run through the same code as a
 * real device. Timed counts and calibrations run [SPEED] times faster.
 */
class DemoDevice(
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    seed: Int = 6,
    /** Dose rate in µSv/h at a second since the start. */
    private val scene: (Int) -> Double = ::walk,
) : Connector {
    override val bluetoothOn = MutableStateFlow(true)

    var firmware = "2.0.0"
        private set
    private val random = Random(seed)
    private val ready = MutableStateFlow(true)
    private var link: Link? = null

    private val settings = JSONObject(
        """{"name":"GMZ-$SERIAL","lang":0,"unit":0,"time12":false,"avg":0,"input":0,"tube":0,"cDead":500,"cVolts":450,"cFactor":0.04,
           "sound":true,"led":true,"alarmRate":30,"alarmDose":35,"bright":90,"timeout":10,"accent":0,"flip":false,"view":0,"save":false,"ble":true}""",
    )
    private val calibrated = DoubleArray(Tube.entries.size)

    private var second = 0
    private val pulses = ArrayDeque<Int>()
    private var counts = 0L
    private var dose = 4.2
    private var maxRate = 0.31
    private var alarm = false
    private var cpm = 0.0
    private var rate = 0.0
    private val minutes = ArrayDeque<Float>()

    private var countState = "idle"
    private var countMinutes = 0
    private var countSeconds = 0
    private var countPulses = 0L
    private var countFile = ""

    private var calState = "idle"
    private var calMinutes = 0
    private var calSeconds = 0
    private var calInternal = 0L
    private var calExternal = 0L

    private val files = linkedMapOf<String, String>()
    private var wifiMode = "off"
    private var wifiSsid = ""

    private var header: PackageHeader? = null
    private var image = ByteArray(0)
    private var written = 0
    private var reported = 0

    /** For tests: called for every data packet, returns false to lose it. */
    var onData: (position: Int) -> Boolean = { true }

    init {
        repeat(60) { minutes.add((background() / INTERNAL_FACTOR + random.nextDouble(-4.0, 4.0)).toFloat()) }
        repeat(60) { pulses.add(poisson(scene(0) / INTERNAL_FACTOR / 60)) }
        files["2026-12-14_01.csv"] = log(10, 0.11)
        files["2026-12-15_01.csv"] = log(30, 0.62)
        files["2026-12-20_01.csv"] = log(5, 0.12)
        scope.launch {
            while (true) {
                delay(1000)
                tick()
            }
        }
    }

    // --- Measurement ------------------------------------------------------------------------------------------------

    private fun factor(external: Boolean): Double {
        val tube = settings.getInt("tube")
        return when {
            !external -> INTERNAL_FACTOR
            calibrated[tube] > 0 -> calibrated[tube]
            tube == Tube.CUSTOM.ordinal -> settings.getDouble("cFactor")
            else -> Tube.entries[tube].dataSheetFactor
        }
    }

    /** What the external tube really delivers: 6 % more sensitive than its data sheet. */
    private fun trueExternalFactor() = Tube.entries[settings.getInt("tube")].dataSheetFactor.let { if (it > 0) it else 0.04 } / 1.06

    private fun tick() {
        if (!ready.value) return
        second++
        val external = settings.getInt("input") == 1
        val field = scene(second)
        val n = poisson(field / (if (external) trueExternalFactor() else INTERNAL_FACTOR) / 60)
        pulses.addLast(n)
        if (pulses.size > 180) pulses.removeFirst()
        counts += n

        val window = when (settings.getInt("avg")) {
            1 -> 5
            3 -> 180
            0 -> automaticWindow()
            else -> 60
        }.coerceAtMost(pulses.size)
        cpm = pulses.takeLast(window).sum() * 60.0 / window
        rate = cpm * factor(external)
        dose += n * factor(external) / 60
        maxRate = max(maxRate, rate)
        if (second % 60 == 0) {
            minutes.addLast(pulses.takeLast(60).sum().toFloat())
            if (minutes.size > 60) minutes.removeFirst()
        }

        val level = when {
            rate >= max(100, settings.getInt("alarmRate")) -> Level.DANGER
            rate >= settings.getInt("alarmRate") -> Level.ALARM
            rate >= 3 -> Level.HIGH
            rate >= 0.3 -> Level.ELEVATED
            else -> Level.NORMAL
        }
        val alarmNow = level >= Level.ALARM || dose >= settings.getInt("alarmDose")
        if (alarmNow && !alarm) event("alarm") { put("rate", rate).put("dose", dose) }
        alarm = alarmNow

        repeat(SPEED) {
            if (countState == "running") {
                countSeconds++
                countPulses += poisson(field / INTERNAL_FACTOR / 60)
                if (countSeconds >= countMinutes * 60) finishCount()
            }
            if (calState == "running") {
                calSeconds++
                calInternal += poisson(field / INTERNAL_FACTOR / 60)
                calExternal += poisson(field / trueExternalFactor() / 60)
                if (calSeconds >= calMinutes * 60) {
                    calState = "done"
                    event("cal") {}
                }
            }
        }
        if (calState == "settling") calState = "running"

        link?.liveChannel?.trySend(
            Live(
                external = external, card = true, alarm = alarm, counting = countState == "running",
                calibrating = calState == "running" || calState == "settling", sound = settings.getBoolean("sound"),
                wifi = wifiMode != "off", battery = max(20, 82 - second / 600), level = level, cpm = cpm.roundToLong(), counts = counts,
                rate = rate.toFloat(), dose = dose.toFloat(), maxRate = maxRate.toFloat(), volts = if (external) 400 else 450, cps = n,
            ).encode(),
        )
    }

    /** Like the firmware: short after a sudden change, otherwise a minute. */
    private var window = 60
    private fun automaticWindow(): Int {
        val grown = min(60, window + 1)
        val recent = pulses.takeLast(5).sum()
        val before = pulses.takeLast(grown).dropLast(5)
        val expected = if (before.isEmpty()) recent.toDouble() else before.sum() * 5.0 / before.size
        window = if (kotlin.math.abs(recent - expected) > 4 * sqrt(expected + 1) + 1) 5 else grown
        return window
    }

    private fun poisson(mean: Double): Int {
        if (mean > 40) return max(0.0, mean + sqrt(mean) * gauss()).toInt()
        val limit = exp(-mean)
        var p = 1.0
        var n = -1
        do {
            p *= random.nextDouble()
            n++
        } while (p > limit)
        return n
    }

    private fun gauss() = List(12) { random.nextDouble() }.sum() - 6

    private fun finishCount() {
        countState = "done"
        if (countFile.isNotEmpty()) files[countFile] = log(countMinutes, countRate())
        event("count") {}
    }

    private fun countRate() = if (countSeconds == 0) 0.0 else countPulses * 60.0 / countSeconds * INTERNAL_FACTOR

    /** Same layout as the log files of the firmware. */
    private fun log(minutes: Int, mean: Double): String = buildString {
        append("General data:\r\nDose unit: uSv/h\r\nCounting tube type: Internal\r\nTime unit: s\r\n\r\nTime\tCPM\tCounts\tDose\r\n")
        var total = 0
        val seconds = ArrayDeque<Int>()
        for (s in 1..min(minutes * 60, 400)) {
            val n = poisson(mean / INTERNAL_FACTOR / 60)
            total += n
            seconds.addLast(n)
            if (seconds.size > 60) seconds.removeFirst()
            val cpm = seconds.sum() * 60.0 / seconds.size
            append("$s\t${cpm.toInt()}\t$total\t${"%.3f".format(java.util.Locale.GERMANY, cpm * INTERNAL_FACTOR)}\r\n")
        }
    }

    // --- Commands ---------------------------------------------------------------------------------------------------

    private class Refused(val code: String) : Exception()

    private fun range(ok: Boolean) {
        if (!ok) throw Refused("range")
    }

    private fun event(name: String, fill: JSONObject.() -> Unit) {
        link?.messageChannel?.trySend(JSONObject().put("ev", name).apply(fill).toString())
    }

    private suspend fun answer(text: String): String {
        val request = JSONObject(text)
        val out = JSONObject().put("id", request.getInt("id")).put("ok", true)
        return try {
            execute(request.getString("cmd"), request, out)
            out.toString()
        } catch (e: Refused) {
            JSONObject().put("id", request.getInt("id")).put("ok", false).put("err", e.code).toString()
        }
    }

    private suspend fun execute(cmd: String, q: JSONObject, out: JSONObject) {
        when (cmd) {
            "info" -> {
                identityJson().let { id -> id.keys().forEach { out.put(it, id.get(it)) } }
                out.put("uptime", 5025 + second).put("cycles", 12.4).put("heap", 143_200).put("heapMin", 118_040).put("cpu0", 21).put("cpu1", 34)
                    .put("sd", 1).put("sdMB", 30436).put("sdUsed", 12).put("vbat", 3.94).put("ip", ip()).put("rssi", if (wifiMode == "sta") -58 else 0)
                    .put("time", now() / 1000).put("tested", true)
                    .put("tubes", JSONArray(listOf("SBM-20", "SBM-19 / STS-6", "15 mm (type B)", "Ludlum 44-9", "Custom")))
            }
            "get" -> out.put(
                "set",
                JSONObject(settings.toString()).put("factor", factor(true)).put("calibrated", calibrated[settings.getInt("tube")] > 0)
                    .put("wifi", listOf("off", "ap", "sta").indexOf(wifiMode)).put("ssid", wifiSsid),
            )
            "set" -> set(q.getString("key"), q.opt("value"))
            "time", "beep", "silence" -> Unit
            "reset" -> when (q.optString("what")) {
                "dose" -> dose = 0.0
                "max" -> maxRate = 0.0
                "counts" -> counts = 0
                else -> throw Refused("range")
            }
            "history" -> out.put("cpm", JSONArray(minutes.map { (it * 10).toInt() / 10.0 }))
            "count.start" -> {
                range(q.optInt("min") in 1..995)
                countState = "running"
                countMinutes = q.getInt("min")
                countSeconds = 0
                countPulses = 0
                countFile = if (q.optBoolean("sd")) "2026-12-22_%02d.csv".format(files.size - 2) else ""
            }
            "count.stop" -> if (countState == "running") finishCount()
            "count.get" -> out.put("state", countState).put("min", countMinutes).put("s", countSeconds).put("counts", countPulses)
                .put("cpm", if (countSeconds == 0) 0.0 else countPulses * 60.0 / countSeconds)
                .put("err", if (countPulses == 0L) 1.0 else 1 / sqrt(countPulses.toDouble())).put("rate", countRate()).put("file", countFile)
            "cal.start" -> {
                range(q.optInt("min") in 1..240)
                calState = "settling"
                calMinutes = q.getInt("min")
                calSeconds = 0
                calInternal = 0
                calExternal = 0
            }
            "cal.stop" -> calState = "idle"
            "cal.apply" -> {
                if (calState != "done") throw Refused("state")
                calibrated[settings.getInt("tube")] = calFactor()
                calState = "idle"
                event("set") { put("key", "factor") }
            }
            "cal.get" -> {
                val total = max(1, calMinutes * 60)
                out.put("state", calState).put("why", "").put("progress", calSeconds * 100 / total).put("left", total - calSeconds)
                    .put("int", if (calSeconds == 0) 0.0 else calInternal * 60.0 / calSeconds)
                    .put("ext", if (calSeconds == 0) 0.0 else calExternal * 60.0 / calSeconds)
                    .put("factor", calFactor())
                    .put("err", if (calInternal == 0L || calExternal == 0L) 1.0 else 2 * sqrt(1.0 / calInternal + 1.0 / calExternal))
            }
            "files" -> {
                val rest = files.entries.drop(q.optInt("skip"))
                out.put("files", JSONArray(rest.take(20).map { JSONObject().put("name", it.key).put("size", it.value.length) }))
                    .put("more", rest.size > 20)
            }
            "file" -> {
                val text = files[q.optString("name")] ?: throw Refused("card")
                val from = q.optInt("pos").coerceIn(0, text.length)
                val to = min(text.length, from + 1024)
                out.put("text", text.substring(from, to)).put("next", to).put("size", text.length)
            }
            "file.delete" -> files.remove(q.optString("name")) ?: throw Refused("card")
            "wifi" -> {
                wifiMode = q.getString("mode")
                if (q.has("ssid")) wifiSsid = q.getString("ssid")
            }
            "wifi.get" -> {
                out.put("mode", wifiMode).put("ssid", if (wifiMode == "ap") "GMZ-$SERIAL" else wifiSsid).put("ip", ip()).put("connected", wifiMode != "off")
                if (wifiMode == "ap") out.put("pass", "k7mpq4xwtz")
            }
            "wifi.scan" -> {
                delay(1500)
                out.put(
                    "nets",
                    JSONArray(listOf(Triple("Home", -52, false), Triple("Workshop", -67, false), Triple("Guest", -74, true), Triple("Neighbour 2.4", -83, false)).map { (name, rssi, open) ->
                        JSONObject().put("ssid", name).put("rssi", rssi).put("open", open)
                    }),
                )
            }
            "restart", "off" -> restart()
            "factory" -> {
                if (!q.optBoolean("confirm")) throw Refused("confirm")
                settings.put("name", "GMZ-$SERIAL").put("unit", 0).put("alarmRate", 30).put("alarmDose", 35).put("input", 0).put("tube", 0)
                calibrated.fill(0.0)
                restart()
            }
            "fw.begin" -> begin(q.optString("header"), out)
            "fw.end" -> {
                val h = header ?: throw Refused("interrupted")
                if (written != h.size) throw Refused("interrupted")
                if (!MessageDigest.getInstance("SHA-256").digest(image).contentEquals(h.sha256)) throw Refused("checksum")
                header = null
                restart(h.version)
            }
            "fw.abort" -> header = null
            else -> throw Refused("unknown")
        }
    }

    private fun calFactor() = if (calExternal == 0L) 0.0 else INTERNAL_FACTOR * calInternal / calExternal

    private fun ip() = when (wifiMode) {
        "ap" -> "192.168.4.1"
        "sta" -> "192.168.178.61"
        else -> ""
    }

    private fun set(key: String, value: Any?) {
        when (key) {
            "factor" -> calibrated[settings.getInt("tube")] = (value as? Number)?.toDouble() ?: 0.0
            "name" -> {
                range(value is String && value.isNotBlank() && value.encodeToByteArray().size <= Protocol.MAX_NAME)
                settings.put(key, value)
            }
            else -> {
                if (!settings.has(key)) throw Refused("key")
                settings.put(key, value)
            }
        }
        event("set") { put("key", key) }
    }

    private fun begin(text: String, out: JSONObject) {
        val h = runCatching { PackageHeader.parse(Base64.getDecoder().decode(text)) }.getOrNull() ?: throw Refused("package")
        if (h.hardware != HARDWARE) throw Refused("model")
        if (!h.fits(identity())) throw Refused("revision")
        if (header?.bytes?.contentEquals(h.bytes) != true) {
            header = h
            image = ByteArray(h.size)
            written = 0
            reported = 0
        }
        out.put("pos", written).put("window", 16_384)
    }

    private fun data(packet: ByteArray) {
        val h = header ?: return
        val position = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
        if (position != written || written + packet.size - 4 > h.size || !onData(position)) return
        packet.copyInto(image, written, 4)
        written += packet.size - 4
        if (written - reported >= 4096 || written == h.size) {
            reported = written
            event("fw") { put("pos", written) }
        }
    }

    private fun restart(newVersion: String = firmware) {
        val old = link
        scope.launch {
            delay(1500)
            ready.value = false
            old?.close()
            delay(3500)
            firmware = newVersion
            pulses.clear()
            repeat(60) { pulses.add(poisson(scene(second) / INTERNAL_FACTOR / 60)) }
            ready.value = true
        }
    }

    /** For tests: the connection breaks off, the device keeps running. */
    fun dropLink() {
        link?.close()
    }

    // --- Connection -------------------------------------------------------------------------------------------------

    private fun identityJson() = JSONObject().put("proto", Protocol.VERSION).put("hw", HARDWARE).put("rev", 2).put("fw", firmware)
        .put("sn", SERIAL).put("name", settings.getString("name")).put("flash", 16)

    fun identity() = Identity.parse(identityJson())

    override suspend fun open(address: String, patient: Boolean): DeviceLink {
        delay(700)
        ready.first { it }
        return Link(identity()).also { link = it }
    }

    private inner class Link(override val identity: Identity) : DeviceLink {
        val liveChannel = Channel<ByteArray>(Channel.CONFLATED)
        val messageChannel = Channel<String>(Channel.UNLIMITED)
        private val closed = CompletableDeferred<LinkException>()
        override val dataPacketSize = 512
        override val live = liveChannel.receiveAsFlow()
        override val messages = messageChannel.receiveAsFlow()

        override suspend fun start(onPairing: () -> Unit) = delay(200)

        override suspend fun send(json: String) {
            check()
            delay(30)
            scope.launch {
                val text = answer(json)
                if (!closed.isCompleted) messageChannel.trySend(text)
            }
        }

        override suspend fun sendData(packet: ByteArray) {
            check()
            delay(9)
            data(packet)
        }

        override suspend fun setFast(on: Boolean) = Unit
        override suspend fun awaitClosed() = closed.await()
        override fun close() {
            closed.complete(LinkException(LinkProblem.LOST))
            if (link === this) link = null
        }

        private suspend fun check() {
            if (closed.isCompleted) throw closed.await()
        }
    }

    companion object {
        const val SERIAL = "9003776"
        const val HARDWARE = "GMZ-06"
        const val INTERNAL_FACTOR = 0.005644
        const val SPEED = 20

        private fun background() = 0.115

        /** A walk past two sources: first a weak one, then one that triggers the alarm. */
        fun walk(second: Int): Double {
            fun near(at: Int, width: Double) = exp(-((second % 240 - at) / width).let { it * it })
            return background() + 1.6 * near(50, 14.0) + 75 * near(150, 11.0)
        }
    }
}
