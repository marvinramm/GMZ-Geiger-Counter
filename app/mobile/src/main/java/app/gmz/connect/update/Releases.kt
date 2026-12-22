// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.update

import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.objects
import org.json.JSONArray
import org.json.JSONObject

/** Compares "1.10.0" and "1.9.2" numerically. */
object Versions {
    fun compare(a: String, b: String): Int {
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(version: String, than: String) = compare(version, than) > 0

    private fun parts(version: String) = version.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
}

data class Asset(val name: String, val url: String, val size: Long)

data class Release(val version: String, val notes: String, val page: String, val assets: List<Asset>) {
    fun asset(name: String) = assets.firstOrNull { it.name == name }
}

/** App and firmware releases share one repository and differ in their tags: `app-v1.0.0` and `v2.0.0`. */
data class Releases(val app: List<Release>, val firmware: List<Release>) {
    companion object {
        const val MANIFEST = "firmware.json"
        const val SUMS = "SHA256SUMS.txt"
        private val APP_TAG = Regex("app-v(\\d+(?:\\.\\d+)+)")
        private val FIRMWARE_TAG = Regex("v(\\d+(?:\\.\\d+)+)")

        fun parse(json: String): Releases {
            val app = mutableListOf<Release>()
            val firmware = mutableListOf<Release>()
            for (r in JSONArray(json).objects()) {
                if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue
                val tag = r.optString("tag_name")
                val assets = r.optJSONArray("assets").objects().map { Asset(it.optString("name"), it.optString("browser_download_url"), it.optLong("size")) }
                fun release(version: String) = Release(
                    version = version,
                    // The part after the line is for the web page
                    notes = r.optString("body").replace("\r\n", "\n").substringBefore("\n---").trim(),
                    page = r.optString("html_url"),
                    assets = assets,
                )
                APP_TAG.matchEntire(tag)?.let { m ->
                    val version = m.groupValues[1]
                    if (assets.any { it.name == apkName(version) }) app += release(version)
                }
                // GeigerOS 1.x has no list of compatible hardware and can't be updated by the app
                FIRMWARE_TAG.matchEntire(tag)?.let { m -> if (assets.any { it.name == MANIFEST }) firmware += release(m.groupValues[1]) }
            }
            val newestFirst = Comparator<Release> { a, b -> Versions.compare(b.version, a.version) }
            return Releases(app.sortedWith(newestFirst), firmware.sortedWith(newestFirst))
        }

        fun apkName(version: String) = "GMZ-Connect-$version.apk"

        /** SHA-256 of a file from the output of `sha256sum`. */
        fun checksum(sums: String, file: String): String? = sums.lineSequence()
            .map { it.trim().split(Regex("\\s+\\*?"), limit = 2) }
            .firstOrNull { it.size == 2 && it[1].removePrefix("./") == file && it[0].length == 64 }
            ?.get(0)?.lowercase()
    }
}

data class FirmwareBuild(val hardware: String, val revMin: Int, val revMax: Int, val file: String, val size: Long, val sha256: String) {
    fun fits(device: Identity) = hardware == device.hardware && device.revision in revMin..revMax
}

/** The file firmware.json of a release: which hardware it is made for. */
data class FirmwareManifest(val version: String, val builds: List<FirmwareBuild>) {
    fun buildFor(device: Identity) = builds.firstOrNull { it.fits(device) }

    companion object {
        /** Null if the file is damaged or has a newer format. */
        fun parse(json: String): FirmwareManifest? = runCatching {
            val o = JSONObject(json)
            if (o.getInt("schema") != 1) return null
            FirmwareManifest(
                o.getString("version"),
                o.getJSONArray("builds").objects().map {
                    FirmwareBuild(
                        it.getString("hw"), it.optInt("revMin", 0), it.optInt("revMax", 255),
                        it.getString("file"), it.getLong("size"), it.getString("sha256").lowercase(),
                    )
                },
            )
        }.getOrNull()
    }
}

/** A firmware version that fits the device. */
data class FirmwareOffer(val release: Release, val build: FirmwareBuild) {
    val version get() = release.version
    val url get() = release.asset(build.file)?.url
}

/** Result of the search for one device. */
sealed interface FirmwareChoice {
    data class Newer(val offer: FirmwareOffer) : FirmwareChoice
    data class Current(val newest: FirmwareOffer) : FirmwareChoice

    /** There are releases, but none for this model and revision. */
    data object NoneForModel : FirmwareChoice
    data object Unknown : FirmwareChoice

    companion object {
        /** The highest version with a build for exactly this hardware. [releases] are sorted, newest first. */
        fun select(releases: List<Release>, manifests: Map<String, FirmwareManifest>, device: Identity): FirmwareChoice {
            var known = false
            for (release in releases) {
                val manifest = manifests[release.version] ?: continue
                known = true
                val build = manifest.buildFor(device) ?: continue
                val offer = FirmwareOffer(release, build)
                if (offer.url == null) continue
                return if (Versions.isNewer(release.version, device.firmware)) Newer(offer) else Current(offer)
            }
            return if (known) NoneForModel else Unknown
        }
    }
}
