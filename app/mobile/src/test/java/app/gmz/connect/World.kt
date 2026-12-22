// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.gmz.connect.device.DemoDevice
import app.gmz.connect.update.ReleaseSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The whole app without its screens, with a simulated device, server and clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class World(scene: ((Int) -> Double)? = null, val server: Server = Server(), start: Long = 1_798_000_000_000) : AutoCloseable {
    val scheduler = TestCoroutineScheduler()
    val now = { start + scheduler.currentTime }
    val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    val demo = if (scene == null) DemoDevice(scope, now) else DemoDevice(scope, now, scene = scene)
    val context: Context = ApplicationProvider.getApplicationContext()
    val graph = AppGraph(context, scope, now, server) { demo }
    val device get() = graph.device

    fun run(milliseconds: Long) {
        scheduler.advanceTimeBy(milliseconds)
        scheduler.runCurrent()
    }

    fun connect() {
        device.connectDemo()
        run(6_000)
    }

    /** Runs until the condition is true. */
    fun until(what: String, seconds: Int = 600, condition: () -> Boolean) {
        repeat(seconds * 5) {
            if (condition()) return
            run(200)
        }
        throw AssertionError("Not reached: $what")
    }

    fun <T> collect(flow: Flow<T>): List<T> = mutableListOf<T>().also { list -> scope.launch { flow.collect { list += it } }; scheduler.runCurrent() }

    override fun close() = scope.cancel()

    class Server : ReleaseSource {
        var listing = "[]"
        val files = mutableMapOf<String, ByteArray>()
        var offline = false
        val requests = mutableListOf<String>()

        private fun request(url: String) {
            requests += url
            if (offline) throw IOException("offline")
        }

        override suspend fun releases(etag: String): ReleaseSource.Listing? {
            request("releases")
            val tag = listing.hashCode().toString()
            return if (tag == etag) null else ReleaseSource.Listing(listing, tag)
        }

        override suspend fun text(url: String): String {
            request(url)
            return files[url]?.decodeToString() ?: throw IOException("404")
        }

        override suspend fun download(url: String, target: File, expectedSize: Long, onProgress: (Float) -> Unit): String {
            request(url)
            val data = files[url] ?: throw IOException("404")
            onProgress(0.5f)
            target.writeBytes(data)
            return sha256(data)
        }
    }

    companion object {
        fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    }
}
