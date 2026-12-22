// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class Level { NORMAL, ELEVATED, HIGH, ALARM, DANGER }

/** The values that the device sends once per second, always in Sievert units. */
data class Live(
    val external: Boolean = false,
    val charging: Boolean = false,
    val card: Boolean = false,
    val alarm: Boolean = false,
    val counting: Boolean = false,
    val calibrating: Boolean = false,
    val sound: Boolean = false,
    val wifi: Boolean = false,
    val battery: Int = 0,
    val level: Level = Level.NORMAL,
    val cpm: Long = 0,
    val counts: Long = 0,
    val rate: Float = 0f,
    val dose: Float = 0f,
    val maxRate: Float = 0f,
    val volts: Int = 0,
    val cps: Int = 0,
) {
    fun encode(): ByteArray {
        val flags = listOf(external, charging, card, alarm, counting, calibrating, sound, wifi)
            .foldIndexed(0) { i, all, on -> if (on) all or (1 shl i) else all }
        return ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .put(LAYOUT.toByte()).put(flags.toByte()).put(battery.toByte()).put(level.ordinal.toByte())
            .putInt(cpm.toInt()).putInt(counts.toInt())
            .putFloat(rate).putFloat(dose).putFloat(maxRate)
            .putShort(volts.toShort()).putShort(cps.toShort())
            .array()
    }

    companion object {
        const val SIZE = 28
        private const val LAYOUT = 1

        /** Null if the packet has an unknown layout or is damaged. A later version may append values. */
        fun parse(packet: ByteArray): Live? {
            if (packet.size < SIZE || packet[0].toInt() != LAYOUT) return null
            val b = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
            val flags = packet[1].toInt()
            fun flag(bit: Int) = flags shr bit and 1 == 1
            fun float(at: Int) = b.getFloat(at).let { if (it.isFinite() && it > 0) it else 0f }
            return Live(
                external = flag(0),
                charging = flag(1),
                card = flag(2),
                alarm = flag(3),
                counting = flag(4),
                calibrating = flag(5),
                sound = flag(6),
                wifi = flag(7),
                battery = (packet[2].toInt() and 0xFF).coerceAtMost(100),
                level = Level.entries[packet[3].toInt().coerceIn(0, Level.entries.lastIndex)],
                cpm = b.getInt(4).toLong() and 0xFFFFFFFFL,
                counts = b.getInt(8).toLong() and 0xFFFFFFFFL,
                rate = float(12),
                dose = float(16),
                maxRate = float(20),
                volts = b.getShort(24).toInt() and 0xFFFF,
                cps = b.getShort(26).toInt() and 0xFFFF,
            )
        }
    }
}
