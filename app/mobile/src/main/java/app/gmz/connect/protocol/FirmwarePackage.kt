// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

enum class PackageProblem { NOT_A_PACKAGE, DAMAGED, MODEL, REVISION, APP_TOO_OLD, NOT_GEIGEROS }

/** Header of a firmware package (.gmz), the first 128 bytes of the file. */
class PackageHeader private constructor(
    val bytes: ByteArray,
    val minProtocol: Int,
    val hardware: String,
    val revMin: Int,
    val revMax: Int,
    val kind: Int,
    val version: String,
    val size: Int,
    val sha256: ByteArray,
) {
    /** Revision 0 means unknown, then only the model counts. */
    fun fits(device: Identity) = hardware == device.hardware && device.revision in revMin..revMax

    companion object {
        const val SIZE = 128
        const val KIND_GEIGEROS = 0
        private const val MAX_IMAGE = 16 * 1024 * 1024
        private val MAGIC = "GMZF".encodeToByteArray()

        fun parse(data: ByteArray): PackageHeader? {
            if (data.size < SIZE) return null
            val bytes = data.copyOf(SIZE)
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (!bytes.copyOf(4).contentEquals(MAGIC) || b.getShort(4).toInt() != 1) return null
            val hardware = text(bytes, 8) ?: return null
            val version = text(bytes, 28) ?: return null
            val size = b.getInt(44)
            if (size !in 1..MAX_IMAGE) return null
            return PackageHeader(
                bytes = bytes,
                minProtocol = b.getShort(6).toInt() and 0xFFFF,
                hardware = hardware,
                revMin = bytes[24].toInt() and 0xFF,
                revMax = bytes[25].toInt() and 0xFF,
                kind = b.getShort(26).toInt() and 0xFFFF,
                version = version,
                size = size,
                sha256 = bytes.copyOfRange(48, 80),
            )
        }

        /** A text field of 16 bytes that must be terminated and not empty. */
        private fun text(bytes: ByteArray, at: Int): String? {
            val end = (at until at + 16).firstOrNull { bytes[it] == 0.toByte() } ?: return null
            return if (end == at) null else String(bytes, at, end - at, Charsets.US_ASCII)
        }
    }
}

/** A checked firmware file, ready to be sent. */
class FirmwarePackage private constructor(val header: PackageHeader, private val file: ByteArray) {
    val version get() = header.version
    val size get() = header.size

    /** Data packet: u32 position, then the bytes of the image. */
    fun packet(position: Int, length: Int): ByteArray =
        ByteBuffer.allocate(4 + length).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(position).put(file, PackageHeader.SIZE + position, length).array()

    sealed interface Result {
        class Ok(val value: FirmwarePackage) : Result
        class Bad(val problem: PackageProblem, val header: PackageHeader?) : Result
    }

    companion object {
        /** Everything that can be checked before the first byte is sent. */
        fun open(file: ByteArray, device: Identity): Result {
            val header = PackageHeader.parse(file) ?: return Result.Bad(PackageProblem.NOT_A_PACKAGE, null)
            val problem = when {
                header.hardware != device.hardware -> PackageProblem.MODEL
                !header.fits(device) -> PackageProblem.REVISION
                header.kind != PackageHeader.KIND_GEIGEROS -> PackageProblem.NOT_GEIGEROS
                header.minProtocol > Protocol.VERSION -> PackageProblem.APP_TOO_OLD
                file.size != PackageHeader.SIZE + header.size -> PackageProblem.DAMAGED
                !imageHash(file).contentEquals(header.sha256) -> PackageProblem.DAMAGED
                else -> null
            }
            return if (problem == null) Result.Ok(FirmwarePackage(header, file)) else Result.Bad(problem, header)
        }

        private fun imageHash(file: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256")
            .apply { update(file, PackageHeader.SIZE, file.size - PackageHeader.SIZE) }.digest()

        /** Builds a package. Only used by the demo mode and the tests. */
        fun build(
            image: ByteArray, hardware: String, version: String, revMin: Int = 0, revMax: Int = 255,
            kind: Int = PackageHeader.KIND_GEIGEROS, minProtocol: Int = 1,
        ): ByteArray {
            val header = ByteBuffer.allocate(PackageHeader.SIZE).order(ByteOrder.LITTLE_ENDIAN)
            header.put("GMZF".encodeToByteArray()).putShort(1).putShort(minProtocol.toShort())
            header.put(hardware.encodeToByteArray().copyOf(16)).put(revMin.toByte()).put(revMax.toByte())
            header.putShort(kind.toShort()).put(version.encodeToByteArray().copyOf(16)).putInt(image.size)
            header.put(MessageDigest.getInstance("SHA-256").digest(image))
            return header.array() + image
        }
    }
}
