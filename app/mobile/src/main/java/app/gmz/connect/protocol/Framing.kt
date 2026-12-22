// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

import java.io.ByteArrayOutputStream

/** Splits JSON texts into Bluetooth packets and joins them again: 0x01 = more follows, 0x00 = last packet. */
object Framing {
    private const val LAST: Byte = 0
    private const val MORE: Byte = 1

    fun split(text: String, packetSize: Int): List<ByteArray> {
        require(packetSize >= 2)
        val data = text.encodeToByteArray()
        require(data.size <= Protocol.MAX_MESSAGE) { "Message too long: ${data.size}" }
        val room = packetSize - 1
        val count = maxOf(1, (data.size + room - 1) / room)
        return List(count) { i ->
            val from = i * room
            val to = minOf(from + room, data.size)
            ByteArray(1 + to - from).also {
                it[0] = if (i == count - 1) LAST else MORE
                data.copyInto(it, 1, from, to)
            }
        }
    }

    class Joiner {
        private val buffer = ByteArrayOutputStream()
        private var broken = false

        /** Returns the complete text with the last packet, otherwise null. Damaged messages are dropped. */
        fun add(packet: ByteArray): String? {
            if (packet.isEmpty()) return null
            val last = when (packet[0]) {
                LAST -> true
                MORE -> false
                else -> {
                    broken = true
                    return null
                }
            }
            if (buffer.size() + packet.size - 1 > Protocol.MAX_MESSAGE) broken = true
            if (!broken) buffer.write(packet, 1, packet.size - 1)
            if (!last) return null
            val text = if (broken) null else buffer.toByteArray().decodeToString()
            reset()
            return text
        }

        fun reset() {
            buffer.reset()
            broken = false
        }
    }
}
