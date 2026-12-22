// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import app.gmz.connect.protocol.FirmwarePackage
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.PackageHeader
import app.gmz.connect.protocol.PackageProblem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class PackageTest {
    private val device = Identity(1, "GMZ-06", 2, "2.0.0", "9003776", "GMZ-9003776", 16)
    private val image = ByteArray(5_000) { (it * 7).toByte() }

    private fun problem(file: ByteArray, device: Identity = this.device) = (FirmwarePackage.open(file, device) as? FirmwarePackage.Result.Bad)?.problem

    @Test
    fun `the header is read at the documented offsets`() {
        val raw = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        raw.put(0, "GMZF".encodeToByteArray()).putShort(4, 1).putShort(6, 1).put(8, "GMZ-06".encodeToByteArray())
        raw.put(24, 1).put(25, 200.toByte()).putShort(26, 0).put(28, "2.10.3".encodeToByteArray()).putInt(44, 5_000)
        raw.put(48, MessageDigest.getInstance("SHA-256").digest(image))
        val h = PackageHeader.parse(raw.array())!!
        assertEquals(listOf<Any>(1, "GMZ-06", 1, 200, 0, "2.10.3", 5_000), listOf(h.minProtocol, h.hardware, h.revMin, h.revMax, h.kind, h.version, h.size))
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(image), h.sha256)
        assertArrayEquals(raw.array(), h.bytes)
        assertNull(problem(raw.array() + image))
        assertArrayEquals(raw.array() + image, FirmwarePackage.build(image, "GMZ-06", "2.10.3", revMin = 1, revMax = 200))
    }

    @Test
    fun `other files are refused`() {
        val good = FirmwarePackage.build(image, "GMZ-06", "2.1.0")
        assertNull(problem(good))
        assertEquals(PackageProblem.NOT_A_PACKAGE, problem(ByteArray(0)))
        assertEquals(PackageProblem.NOT_A_PACKAGE, problem(image))
        assertEquals(PackageProblem.NOT_A_PACKAGE, problem(good.copyOf().also { it[4] = 2 }))
        assertEquals(PackageProblem.NOT_A_PACKAGE, problem(good.copyOf().also { java.util.Arrays.fill(it, 8, 24, 'A'.code.toByte()) })) // not terminated
        assertEquals(PackageProblem.NOT_A_PACKAGE, problem(good.copyOf().also { it[47] = 0x7F })) // absurd size
    }

    @Test
    fun `damaged and incomplete files are refused`() {
        val good = FirmwarePackage.build(image, "GMZ-06", "2.1.0")
        assertEquals(PackageProblem.DAMAGED, problem(good.copyOf().also { it[3_000]++ }))
        assertEquals(PackageProblem.DAMAGED, problem(good.copyOf(good.size - 1)))
        assertEquals(PackageProblem.DAMAGED, problem(good.copyOf(good.size + 1)))
    }

    @Test
    fun `only software for this hardware is accepted`() {
        assertEquals(PackageProblem.MODEL, problem(FirmwarePackage.build(image, "GMZ-07", "2.1.0")))
        assertEquals(PackageProblem.MODEL, problem(FirmwarePackage.build(image, "GMZ-0", "2.1.0")))
        assertEquals(PackageProblem.REVISION, problem(FirmwarePackage.build(image, "GMZ-06", "2.1.0", revMin = 3)))
        assertEquals(PackageProblem.REVISION, problem(FirmwarePackage.build(image, "GMZ-06", "2.1.0", revMax = 1)))
        assertEquals(PackageProblem.NOT_GEIGEROS, problem(FirmwarePackage.build(image, "GMZ-06", "2.1.0", kind = 1)))
        assertEquals(PackageProblem.APP_TOO_OLD, problem(FirmwarePackage.build(image, "GMZ-06", "2.1.0", minProtocol = 2)))
        // Unknown revision: only firmware for all boards from the first one on
        assertNull(problem(FirmwarePackage.build(image, "GMZ-06", "2.1.0"), device.copy(revision = 0)))
        assertEquals(PackageProblem.REVISION, problem(FirmwarePackage.build(image, "GMZ-06", "2.1.0", revMin = 3), device.copy(revision = 0)))
        val header = PackageHeader.parse(FirmwarePackage.build(image, "GMZ-06", "2.1.0", revMin = 2, revMax = 2))!!
        assertTrue(header.fits(device))
        assertFalse(header.fits(device.copy(revision = 3)))
    }

    @Test
    fun `data packets start with the position in the image`() {
        val firmware = (FirmwarePackage.open(FirmwarePackage.build(image, "GMZ-06", "2.1.0"), device) as FirmwarePackage.Result.Ok).value
        val packet = firmware.packet(4_321, 100)
        assertEquals(104, packet.size)
        assertEquals(4_321, ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).getInt())
        assertArrayEquals(image.copyOfRange(4_321, 4_421), packet.copyOfRange(4, 104))
    }
}
