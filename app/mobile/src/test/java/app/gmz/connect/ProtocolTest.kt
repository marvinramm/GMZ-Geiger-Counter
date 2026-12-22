// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import app.gmz.connect.protocol.BodyRegion
import app.gmz.connect.protocol.Framing
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Live
import app.gmz.connect.protocol.Protocol
import app.gmz.connect.protocol.Quality
import app.gmz.connect.protocol.Tissue
import app.gmz.connect.protocol.TransferWindow
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ProtocolTest {

    // --- Framing ----------------------------------------------------------------------------------------------------

    @Test
    fun `a short message is one packet with 0x00 in front`() {
        assertArrayEquals(byteArrayOf(0, '{'.code.toByte(), '}'.code.toByte()), Framing.split("{}", 20).single())
    }

    @Test
    fun `long messages are split at the packet size and joined again`() {
        val text = "{\"text\":\"" + "µSv/h – ä€😀".repeat(60) + "\"}"
        for (size in listOf(20, 21, 23, 100, 509, 512)) {
            val packets = Framing.split(text, size)
            assertTrue(packets.all { it.size <= size })
            assertTrue(packets.dropLast(1).all { it[0] == 1.toByte() && it.size == size })
            assertEquals(0.toByte(), packets.last()[0])
            val joiner = Framing.Joiner()
            assertTrue(packets.dropLast(1).all { joiner.add(it) == null })
            assertEquals(text, joiner.add(packets.last()))
        }
    }

    @Test
    fun `an exact multiple of the packet size needs no empty packet`() {
        val packets = Framing.split("x".repeat(38), 20)
        assertEquals(listOf(20, 20), packets.map { it.size })
    }

    @Test
    fun `too long and damaged messages are dropped, the next one works`() {
        assertThrows(IllegalArgumentException::class.java) { Framing.split("x".repeat(Protocol.MAX_MESSAGE + 1), 100) }
        val joiner = Framing.Joiner()
        repeat(5) { assertNull(joiner.add(byteArrayOf(1) + ByteArray(500))) }
        assertNull(joiner.add(byteArrayOf(0, 'x'.code.toByte())))
        assertEquals("ok", joiner.add(byteArrayOf(0) + "ok".encodeToByteArray()))
        assertNull(joiner.add(byteArrayOf(7, 1, 2)))
        assertNull(joiner.add(byteArrayOf(0, 'x'.code.toByte())))
        assertNull(joiner.add(ByteArray(0)))
        assertEquals("ok", joiner.add(byteArrayOf(0) + "ok".encodeToByteArray()))
    }

    // --- Live values ------------------------------------------------------------------------------------------------

    private fun packet(): ByteBuffer = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
        .put(1).put(0b1000_1101.toByte()).put(77).put(3)
        .putInt(5500).putInt(-1).putFloat(31.05f).putFloat(4.25f).putFloat(40f).putShort(450.toShort()).putShort(92.toShort())

    @Test
    fun `the live packet is read as documented`() {
        val live = Live.parse(packet().array())!!
        assertEquals(
            Live(
                external = true, charging = false, card = true, alarm = true, counting = false, calibrating = false, sound = false, wifi = true,
                battery = 77, level = Level.ALARM, cpm = 5500, counts = 4_294_967_295, rate = 31.05f, dose = 4.25f, maxRate = 40f, volts = 450, cps = 92,
            ),
            live,
        )
        assertArrayEquals(packet().array(), live.encode())
    }

    @Test
    fun `unknown layouts and short packets are ignored, longer ones accepted`() {
        assertNull(Live.parse(packet().put(0, 2).array()))
        assertNull(Live.parse(packet().array().copyOf(27)))
        assertNull(Live.parse(ByteArray(0)))
        assertNotNull(Live.parse(packet().array().copyOf(32)))
    }

    @Test
    fun `impossible values don't reach the screen`() {
        val live = Live.parse(packet().putFloat(12, Float.NaN).putFloat(16, -1f).putFloat(20, Float.POSITIVE_INFINITY).put(2, 200.toByte()).put(3, 9).array())!!
        assertEquals(listOf(0f, 0f, 0f), listOf(live.rate, live.dose, live.maxRate))
        assertEquals(100, live.battery)
        assertEquals(Level.DANGER, live.level)
    }

    // --- Identity ---------------------------------------------------------------------------------------------------

    @Test
    fun `the example of the protocol is read`() {
        val id = Identity.parse(JSONObject("""{"proto":1,"hw":"GMZ-06","rev":2,"fw":"2.0.0","sn":"9003776","name":"Lab","flash":16}"""))
        assertEquals(Identity(1, "GMZ-06", 2, "2.0.0", "9003776", "Lab", 16), id)
        assertEquals("GMZ-9003776", id.bluetoothName)
        assertTrue(id.supported)
        assertFalse(id.copy(proto = 2).supported)
    }

    // --- Transfer window --------------------------------------------------------------------------------------------

    private fun TransferWindow.drain() = generateSequence { next() }.map { it.position to it.length }.toList()

    @Test
    fun `never more than the window is on its way`() {
        val w = TransferWindow(size = 10_000, window = 2_000, chunk = 500, start = 0, now = 0)
        assertEquals(listOf(0 to 500, 500 to 500, 1000 to 500, 1500 to 500), w.drain())
        w.confirm(1000, 10)
        assertEquals(listOf(2000 to 500, 2500 to 500), w.drain())
        assertEquals(1000, w.confirmed)
        assertEquals(3000, w.sent)
    }

    @Test
    fun `every byte is sent once and the last packet is shorter`() {
        val w = TransferWindow(size = 100_001, window = 16_384, chunk = 508, start = 0, now = 0)
        var next = 0
        while (!w.done) {
            for ((position, length) in w.drain()) {
                assertEquals(next, position)
                next += length
                assertTrue(next - w.confirmed <= 16_384)
            }
            // The device reports about every 4096 bytes and at the end
            w.confirm(if (w.sent == w.size) w.size else w.sent / 4096 * 4096, 1)
        }
        assertEquals(100_001, next)
    }

    @Test
    fun `a window that is no multiple of the packet size doesn't get stuck`() {
        for (window in listOf(512, 4096, 5000)) {
            val w = TransferWindow(size = 20_000, window = window, chunk = 508, start = 0, now = 0)
            var received = 0
            var reported = 0
            var rounds = 0
            while (!w.done && rounds++ < 1000) {
                for ((_, length) in w.drain()) received += length
                val step = minOf(4096, window)
                if (received - reported >= step || received == w.size) {
                    reported = received
                    w.confirm(received, 1)
                }
            }
            assertTrue("window $window", w.done)
        }
    }

    @Test
    fun `without progress for 5 seconds it starts again at the confirmed position`() {
        val w = TransferWindow(size = 10_000, window = 2_000, chunk = 500, start = 0, now = 0)
        w.drain()
        w.confirm(500, 1_000)
        assertEquals(5_000, w.millisUntilStall(1_000))
        assertEquals(1, w.millisUntilStall(5_999))
        assertEquals(0, w.millisUntilStall(6_000))
        w.resend(6_000)
        assertEquals(1, w.stalls)
        assertEquals(500 to 500, w.drain().first())
        // Repeating the same position is no progress
        w.confirm(500, 8_000)
        assertEquals(3_000, w.millisUntilStall(8_000))
        w.confirm(1_000, 9_000)
        assertEquals(0, w.stalls)
        assertEquals(5_000, w.millisUntilStall(9_000))
    }

    @Test
    fun `it continues where the device wants to`() {
        val w = TransferWindow(size = 10_000, window = 2_000, chunk = 500, start = 7_300, now = 0)
        assertEquals(7_300 to 500, w.drain().first())
        w.confirm(10_500, 1) // impossible
        assertEquals(7_300, w.confirmed)
        w.confirm(10_000, 1)
        assertTrue(w.done)
        assertNull(w.next())
    }

    // --- Uncertainty ------------------------------------------------------------------------------------------------

    @Test
    fun `the uncertainty follows the number of pulses in the window`() {
        val q = Quality()
        repeat(200) { q.add(cps = 1, cpm = 60, averaging = 2) }
        assertEquals(1 / kotlin.math.sqrt(60f), q.error!!, 1e-4f)
        repeat(200) { q.add(cps = 1, cpm = 60, averaging = 3) }
        assertEquals(1 / kotlin.math.sqrt(180f), q.error!!, 1e-4f)
        q.reset()
        q.add(cps = 0, cpm = 0, averaging = 0)
        assertNull(q.error)
    }

    // --- Dose -------------------------------------------------------------------------------------------------------

    @Test
    fun `the weighting factors add up to one`() {
        assertEquals(1.0, Tissue.entries.sumOf { it.weight }, 1e-9)
        assertEquals(1.0, BodyRegion.entries.sumOf { it.share }, 1e-9)
    }
}
