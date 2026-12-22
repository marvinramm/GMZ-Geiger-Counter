// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The only server the app talks to. Nothing but plain requests for public files is sent. */
interface ReleaseSource {
    class Listing(val json: String, val etag: String)

    /** Null if nothing has changed since [etag]. */
    suspend fun releases(etag: String): Listing?
    suspend fun text(url: String): String

    /** Returns the SHA-256 of the downloaded file in hexadecimal. */
    suspend fun download(url: String, target: File, expectedSize: Long, onProgress: (Float) -> Unit): String
}

class GitHub : ReleaseSource {
    private fun open(url: String, accept: String): HttpURLConnection {
        require(url.startsWith("https://"))
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "GMZ-Connect")
            setRequestProperty("Accept", accept)
        }
    }

    private suspend fun <T> fetch(url: String, accept: String, etag: String = "", block: suspend (HttpURLConnection) -> T): T =
        withContext(Dispatchers.IO) {
            val connection = open(url, accept)
            try {
                if (etag.isNotEmpty()) connection.setRequestProperty("If-None-Match", etag)
                block(connection)
            } finally {
                connection.disconnect()
            }
        }

    override suspend fun releases(etag: String): ReleaseSource.Listing? = fetch(API, "application/vnd.github+json", etag) { c ->
        when (c.responseCode) {
            200 -> ReleaseSource.Listing(c.inputStream.bufferedReader().readText(), c.getHeaderField("ETag").orEmpty())
            304 -> null
            else -> throw IOException("HTTP ${c.responseCode}") // 403 and 429: too many requests
        }
    }

    override suspend fun text(url: String): String = fetch(url, "application/octet-stream") { c ->
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
        val data = c.inputStream.readNBytesCompat(MAX_TEXT)
        data.decodeToString()
    }

    override suspend fun download(url: String, target: File, expectedSize: Long, onProgress: (Float) -> Unit): String =
        fetch(url, "application/octet-stream") { c ->
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: expectedSize
            val digest = MessageDigest.getInstance("SHA-256")
            c.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            digest.digest().toHex()
        }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        const val REPOSITORY = "marvinramm/GMZ-Geiger-Counter"
        const val PAGE = "https://github.com/$REPOSITORY"
        private const val API = "https://api.github.com/repos/$REPOSITORY/releases?per_page=30"
        private const val MAX_TEXT = 1 shl 20
    }
}

fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
