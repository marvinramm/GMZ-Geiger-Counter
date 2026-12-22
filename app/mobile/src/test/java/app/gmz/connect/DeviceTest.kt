// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import app.gmz.connect.device.Connection
import app.gmz.connect.device.Notice
import app.gmz.connect.protocol.Calibration
import app.gmz.connect.protocol.FirmwarePackage
import app.gmz.connect.protocol.Key
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.PackageProblem
import app.gmz.connect.protocol.TimedCount
import app.gmz.connect.protocol.Tube
import app.gmz.connect.protocol.WifiState
import app.gmz.connect.update.FirmwareChoice
import app.gmz.connect.update.FirmwareUpdater
import app.gmz.connect.update.UpdateRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/** The app against the simulated device, over the real protocol. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DeviceTest {
    private var world = World()
    private val device get() = world.device
    private val firmware get() = world.graph.firmware

    @After
    fun close() = world.close()

    private fun restartWorld(new: World) {
        world.close()
        world = new
    }

    @Test
    fun `connects, reads everything and shows live values`() {
        world.connect()
        assertTrue(device.connection.value is Connection.Ready)
        assertEquals("GMZ-9003776", device.connection.value.device!!.bluetoothName)
        assertNotNull(device.live.value)
        assertNotNull(device.settings.value)
        assertEquals(60, device.history.value.size)
        assertNotNull(device.info.value)
        val before = device.samples.value.size
        world.run(10_000)
        assertEquals(before + 10, device.samples.value.size)
        device.disconnect()
        world.run(1_000)
        assertEquals(Connection.None, device.connection.value)
        assertNull(device.live.value)
    }

    @Test
    fun `reconnects by itself and keeps the values`() {
        world.connect()
        val samples = device.samples.value.size
        world.demo.dropLink()
        world.run(100)
        assertEquals(true, (device.connection.value as Connection.Connecting).again)
        assertNotNull(device.live.value)
        world.run(5_000)
        assertTrue(device.connection.value is Connection.Ready)
        assertTrue(device.samples.value.size > samples)
    }

    @Test
    fun `bluetooth off and on`() {
        world.connect()
        world.demo.bluetoothOn.value = false
        world.demo.dropLink()
        world.run(2_000)
        assertTrue(device.connection.value is Connection.Stopped)
        world.demo.bluetoothOn.value = true
        world.run(5_000)
        assertTrue(device.connection.value is Connection.Ready)
    }

    @Test
    fun `settings are changed on the device and refused values go back`() {
        world.connect()
        for (view in 0..3) {
            device.set(Key.VIEW, view)
            assertEquals(view, device.settings.value!!.view)
            world.run(2_000)
            assertEquals(view, device.settings.value!!.view)
        }
        device.rename("Labor")
        world.run(1_000)
        assertEquals("Labor", device.connection.value.device!!.name)
        assertEquals("GMZ-9003776", device.connection.value.device!!.bluetoothName)
        val notices = world.collect(device.notices)
        device.set(Key.NAME, "x".repeat(21))
        world.run(1_000)
        assertEquals("Labor", device.settings.value!!.name)
        assertEquals(listOf<Notice>(Notice.Refused("range")), notices)
    }

    @Test
    fun `an alarm is reported once`() {
        restartWorld(World(scene = { if (it in 20..200) 45.0 else 0.12 }))
        world.connect()
        val alarms = world.collect(device.alarms)
        world.run(60_000)
        assertEquals(1, alarms.size)
        assertTrue(device.live.value!!.alarm)
        assertEquals(Level.ALARM, device.live.value!!.level)
        assertTrue(alarms[0].rate > 30)
    }

    @Test
    fun `resets values`() {
        world.connect()
        assertTrue(device.live.value!!.dose > 1)
        device.reset("dose")
        world.run(1_500)
        assertTrue(device.live.value!!.dose < 0.1)
    }

    @Test
    fun `a timed count runs to its end`() {
        world.connect()
        device.startCount(2, card = true)
        world.run(2_500)
        assertEquals(TimedCount.State.RUNNING, device.count.value.state)
        world.run(10_000)
        val count = device.count.value
        assertEquals(TimedCount.State.DONE, count.state)
        assertEquals(120, count.seconds)
        assertEquals(count.counts / 2.0, count.cpm, 0.01)
        assertEquals(1 / kotlin.math.sqrt(count.counts.toDouble()), count.error, 1e-6)
        world.graph.files.load()
        world.run(1_000)
        assertTrue(world.graph.files.state.value.files!!.any { it.name == count.file })
    }

    @Test
    fun `logs are read in parts and deleted`() {
        world.connect()
        world.graph.files.load()
        world.run(1_000)
        val file = world.graph.files.state.value.files!!.maxBy { it.size }
        assertTrue(file.size > 2_048)
        world.graph.files.open(file)
        world.run(5_000)
        val open = world.graph.files.open.value!!
        assertTrue(open.complete)
        assertEquals(file.size, open.text.length.toLong())
        assertTrue(app.gmz.connect.ui.logValues(open.text).size > 100)
        world.graph.files.delete(file)
        world.run(1_000)
        assertTrue(world.graph.files.state.value.files!!.none { it.name == file.name })
    }

    @Test
    fun `the calibration finds the real factor`() {
        restartWorld(World(scene = { 8.0 }))
        world.connect()
        device.set(Key.TUBE, Tube.entries.indexOfFirst { it.label?.startsWith("SBM-20") == true })
        world.run(1_000)
        device.startCalibration(30)
        world.run(3_000)
        assertTrue(device.calibration.value.active)
        world.until("result") { device.calibration.value.state == Calibration.State.DONE }
        val result = device.calibration.value
        val sheet = device.settings.value!!.dataSheetFactor
        assertEquals(sheet / 1.06, result.factor, sheet * (result.error + 0.01))
        device.applyCalibration()
        world.run(1_000)
        assertTrue(device.settings.value!!.calibrated)
        assertEquals(result.factor, device.settings.value!!.factor, 1e-9)
        device.resetFactor()
        world.run(1_000)
        assertEquals(sheet, device.settings.value!!.factor, 1e-9)
    }

    @Test
    fun `wi-fi can be switched and searched`() {
        world.connect()
        world.graph.wifi.refresh()
        world.run(500)
        assertEquals(WifiState.OFF, world.graph.wifi.state.value!!.mode)
        world.graph.wifi.change(WifiState.OWN)
        world.run(8_000)
        assertEquals("GMZ-9003776", world.graph.wifi.state.value!!.ssid)
        assertEquals("192.168.4.1", world.graph.wifi.state.value!!.ip)
        world.graph.wifi.scan()
        world.run(3_000)
        assertEquals(4, world.graph.wifi.networks.value!!.size)
    }

    // --- Firmware ---------------------------------------------------------------------------------------------------

    private val image = Random(3).nextBytes(300_000)

    private fun ready(version: String = "2.1.0"): FirmwarePackage {
        firmware.open(FirmwarePackage.build(image, "GMZ-06", version))
        return (firmware.state.value as FirmwareUpdater.State.Ready).firmware
    }

    @Test
    fun `a firmware is transferred, started and confirmed`() {
        world.connect()
        firmware.install(ready())
        world.until("done") { firmware.state.value is FirmwareUpdater.State.Done }
        assertEquals("2.1.0", world.demo.firmware)
        assertEquals("2.1.0", device.identity.value!!.firmware)
        world.run(5_000)
        assertNotNull(device.settings.value)
    }

    @Test
    fun `lost packets are sent again`() {
        world.connect()
        var n = 0
        world.demo.onData = { ++n % 97 != 0 }
        firmware.install(ready())
        world.until("done") { firmware.state.value is FirmwareUpdater.State.Done }
        assertEquals("2.1.0", world.demo.firmware)
    }

    @Test
    fun `an interrupted transfer continues where it stopped`() {
        world.connect()
        val positions = mutableListOf<Int>()
        world.demo.onData = { positions += it; true }
        firmware.install(ready())
        world.until("half") { ((firmware.state.value as? FirmwareUpdater.State.Sending)?.progress ?: 0f) > 0.5f }
        world.demo.dropLink()
        world.run(500)
        assertTrue((firmware.state.value as FirmwareUpdater.State.Sending).interrupted)
        world.until("done") { firmware.state.value is FirmwareUpdater.State.Done }
        assertEquals("2.1.0", world.demo.firmware)
        assertEquals("nothing twice", positions.distinct().size, positions.size)
    }

    @Test
    fun `a device out of reach ends the update`() {
        world.connect()
        firmware.install(ready())
        world.until("started") { ((firmware.state.value as? FirmwareUpdater.State.Sending)?.position ?: 0) > 0 }
        world.demo.bluetoothOn.value = false
        world.demo.dropLink()
        world.until("failed", 900) { firmware.state.value is FirmwareUpdater.State.Failed }
        assertEquals(FirmwareUpdater.State.Failed(FirmwareUpdater.Failure.Connection), firmware.state.value)
        assertEquals("2.0.0", world.demo.firmware)
    }

    @Test
    fun `an update can be cancelled and started again`() {
        world.connect()
        firmware.install(ready())
        world.until("started") { ((firmware.state.value as? FirmwareUpdater.State.Sending)?.position ?: 0) > 0 }
        firmware.cancel()
        world.run(1_000)
        assertEquals(FirmwareUpdater.State.Idle, firmware.state.value)
        assertTrue(device.connection.value is Connection.Ready)
        firmware.install(ready("2.2.0"))
        world.until("done") { firmware.state.value is FirmwareUpdater.State.Done }
        assertEquals("2.2.0", world.demo.firmware)
    }

    @Test
    fun `a file for other hardware isn't accepted`() {
        world.connect()
        firmware.open(FirmwarePackage.build(image, "GMZ-07", "9.0.0"))
        assertEquals(FirmwareUpdater.State.Failed(FirmwareUpdater.Failure.Package(PackageProblem.MODEL, "GMZ-07")), firmware.state.value)
    }

    // --- Search for updates -----------------------------------------------------------------------------------------

    private fun publish(version: String, hw: String = "GMZ-06", tamper: Boolean = false) {
        val file = "GeigerOS-$version-$hw.gmz"
        val data = FirmwarePackage.build(image, hw, version)
        val list = JSONObject().put("schema", 1).put("version", version).put(
            "builds",
            JSONArray().put(JSONObject().put("hw", hw).put("revMin", 0).put("revMax", 255).put("file", file).put("size", data.size).put("sha256", World.sha256(data))),
        )
        if (tamper) data[5_000]++
        world.server.files["https://example.org/$file"] = data
        world.server.files["https://example.org/firmware.json"] = list.toString().encodeToByteArray()
        world.server.listing = UpdateTest.releases(UpdateTest.release("v$version", "firmware.json", file), UpdateTest.release("app-v1.3.0", "GMZ-Connect-1.3.0.apk", "SHA256SUMS.txt"))
    }

    @Test
    fun `an update is found, loaded and installed`() {
        publish("2.4.0")
        world.connect()
        world.graph.updates.check()
        world.run(1_000)
        val state = world.graph.updates.state.value
        assertEquals("1.3.0", state.app!!.version)
        val offer = (state.firmwareFor(device.identity.value!!) as FirmwareChoice.Newer).offer
        firmware.load(offer)
        world.run(1_000)
        firmware.install((firmware.state.value as FirmwareUpdater.State.Ready).firmware)
        world.until("done") { firmware.state.value is FirmwareUpdater.State.Done }
        assertTrue(state.firmwareFor(device.identity.value!!) is FirmwareChoice.Current)
    }

    @Test
    fun `a changed download is refused`() {
        publish("2.4.0", tamper = true)
        world.connect()
        world.graph.updates.check()
        world.run(1_000)
        firmware.load((world.graph.updates.state.value.firmwareFor(device.identity.value!!) as FirmwareChoice.Newer).offer)
        world.run(1_000)
        assertEquals(FirmwareUpdater.State.Failed(FirmwareUpdater.Failure.Package(PackageProblem.DAMAGED, null)), firmware.state.value)
    }

    @Test
    fun `the search at the start runs every few hours and works offline`() {
        publish("2.4.0", hw = "GMZ-07")
        val updates = world.graph.updates
        var results = 0
        updates.checkAtStart { results++ }
        world.run(1_000)
        assertEquals(listOf("releases", "https://example.org/firmware.json"), world.server.requests)
        updates.checkAtStart { results++ }
        world.run(60 * 60 * 1000)
        assertEquals(2, world.server.requests.size)
        world.run(4 * 60 * 60 * 1000)
        world.server.offline = true
        updates.checkAtStart { results++ }
        world.run(1_000)
        assertEquals(3, results)
        assertEquals(3, world.server.requests.size)
        assertEquals(UpdateRepository.Check.FAILED, updates.state.value.check)
        // The last result is still known, and the other model gets nothing
        assertEquals("1.3.0", updates.state.value.app!!.version)
        world.connect()
        assertEquals(FirmwareChoice.NoneForModel, updates.state.value.firmwareFor(device.identity.value!!))
        // Unchanged lists are not loaded again
        world.server.offline = false
        updates.check()
        world.run(1_000)
        assertEquals("releases", world.server.requests.last())
    }

    @Test
    fun `values are recorded as csv`() {
        world.connect()
        val recorder = world.graph.recorder
        recorder.start("GMZ-9003776")
        world.run(10_000)
        assertEquals(10, recorder.running.value!!.values)
        recorder.stop()
        val file = recorder.recordings.value.first().file
        assertEquals(11, file.readLines().size)
        assertTrue(file.name.startsWith("GMZ-9003776_"))
        recorder.delete(recorder.recordings.value.first())
        assertTrue(recorder.recordings.value.isEmpty())
    }
}
