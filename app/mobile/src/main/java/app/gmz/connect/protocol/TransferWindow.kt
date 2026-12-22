// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

/**
 * Decides which bytes of a firmware image are sent next. Never more than [window] bytes beyond the last position
 * the device has confirmed. Without progress for [STALL_MS] it goes back to that position and sends again.
 */
class TransferWindow(val size: Int, private val window: Int, private val chunk: Int, start: Int, now: Long) {
    init {
        require(chunk > 0 && window > 0 && start in 0..size)
    }

    class Chunk(val position: Int, val length: Int)

    var confirmed = start
        private set
    var sent = start
        private set
    private var progressAt = now

    /** How often in a row the data was sent again without any progress. */
    var stalls = 0
        private set

    val done get() = confirmed >= size

    /** Null if the device has to confirm something first. */
    fun next(): Chunk? {
        val length = minOf(chunk, size - sent, confirmed + window - sent)
        if (length <= 0) return null
        // The device confirms about every 4096 bytes. If that is certain to happen, wait for it instead of sending a tiny packet.
        if (length < chunk && length < size - sent && sent - confirmed >= PLENTY) return null
        return Chunk(sent, length).also { sent += length }
    }

    fun confirm(position: Int, now: Long) {
        if (position <= confirmed || position > size) return
        confirmed = position
        if (sent < position) sent = position
        progressAt = now
        stalls = 0
    }

    fun millisUntilStall(now: Long) = (progressAt + STALL_MS - now).coerceAtLeast(0)

    /** Goes back to the confirmed position. */
    fun resend(now: Long) {
        sent = confirmed
        progressAt = now
        stalls++
    }

    companion object {
        const val STALL_MS = 5_000L
        private const val PLENTY = 8192
    }
}
