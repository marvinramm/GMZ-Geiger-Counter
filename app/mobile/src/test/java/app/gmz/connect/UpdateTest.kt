// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import app.gmz.connect.protocol.Identity
import app.gmz.connect.update.FirmwareChoice
import app.gmz.connect.update.FirmwareManifest
import app.gmz.connect.update.Releases
import app.gmz.connect.update.Versions
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateTest {
    private val device = Identity(1, "GMZ-06", 2, "2.0.0", "9003776", "GMZ-9003776", 16)

    @Test
    fun `versions are compared as numbers`() {
        assertTrue(Versions.isNewer("1.10.0", "1.9.9"))
        assertTrue(Versions.isNewer("v2.0.1", "2.0"))
        assertFalse(Versions.isNewer("2.0", "2.0.0"))
        assertFalse(Versions.isNewer("2.0.0", "2.0.0"))
        assertFalse(Versions.isNewer("1.9.9", "1.10.0"))
        assertTrue(Versions.isNewer("1.0.0", ""))
    }

    @Test
    fun `both kinds of releases are told apart by their tags`() {
        val r = Releases.parse(
            releases(
                release("v1.5.1", "GMZ-06.bin"),
                release("app-v1.2.0", "GMZ-Connect-1.2.0.apk", "SHA256SUMS.txt"),
                release("v2.1.0", "firmware.json", "GeigerOS-2.1.0-GMZ-06.gmz"),
                release("app-v1.10.0", "GMZ-Connect-1.10.0.apk", "SHA256SUMS.txt"),
                release("v2.10.0", "firmware.json"),
                release("v3.0.0", "firmware.json", draft = true),
                release("app-v2.0.0", "GMZ-Connect-2.0.0.apk", prerelease = true),
                release("app-v9.0.0", "GMZ-Connect-1.0.0.apk"), // the file is missing
                release("gmz-05", "firmware.json"),
            ),
        )
        assertEquals(listOf("1.10.0", "1.2.0"), r.app.map { it.version })
        assertEquals(listOf("2.10.0", "2.1.0"), r.firmware.map { it.version })
        assertEquals("https://example.org/GMZ-Connect-1.10.0.apk", r.app[0].asset("GMZ-Connect-1.10.0.apk")!!.url)
    }

    @Test
    fun `checksums are found by the file name`() {
        val a = "A".repeat(64)
        val b = "b".repeat(64)
        val sums = "$a  GMZ-Connect-1.2.0.apk\n$b *./other.apk\nshort  broken.apk\n"
        assertEquals("a".repeat(64), Releases.checksum(sums, "GMZ-Connect-1.2.0.apk"))
        assertEquals(b, Releases.checksum(sums, "other.apk"))
        assertNull(Releases.checksum(sums, "broken.apk"))
        assertNull(Releases.checksum(sums, "Connect-1.2.0.apk"))
    }

    // --- Which firmware fits ----------------------------------------------------------------------------------------

    private fun build(version: String, hw: String = "GMZ-06", min: Int = 0, max: Int = 255) = JSONObject().put("hw", hw).put("revMin", min).put("revMax", max)
        .put("file", "GeigerOS-$version-$hw.gmz").put("size", 1000).put("sha256", "0".repeat(64))

    private fun manifest(version: String, vararg builds: JSONObject) =
        version to FirmwareManifest.parse(JSONObject().put("schema", 1).put("version", version).put("builds", JSONArray(builds.toList())).toString())!!

    private fun choose(device: Identity, vararg manifests: Pair<String, FirmwareManifest>): FirmwareChoice {
        val list = manifests.map { (v, m) -> release("v$v", "firmware.json", *m.builds.map { it.file }.toTypedArray()) }
        return FirmwareChoice.select(Releases.parse(releases(*list.toTypedArray())).firmware, manifests.toMap(), device)
    }

    @Test
    fun `the newest version for exactly this hardware is offered`() {
        val old = manifest("2.1.0", build("2.1.0"))
        val new = manifest("2.2.0", build("2.2.0"), build("2.2.0", "GMZ-07"))
        val other = manifest("2.3.0", build("2.3.0", "GMZ-07"))
        assertEquals("2.2.0", (choose(device, old, new, other) as FirmwareChoice.Newer).offer.version)
        assertEquals("2.3.0", (choose(device.copy(hardware = "GMZ-07"), old, new, other) as FirmwareChoice.Newer).offer.version)
        assertTrue(choose(device.copy(firmware = "2.2.0"), old, new, other) is FirmwareChoice.Current)
        assertTrue(choose(device.copy(firmware = "2.5.0"), old, new, other) is FirmwareChoice.Current)
    }

    @Test
    fun `other models never get an offer`() {
        val m = manifest("2.2.0", build("2.2.0"))
        for (hw in listOf("GMZ-07", "GMZ-06B", "GMZ-0", "gmz-06", "")) assertEquals(FirmwareChoice.NoneForModel, choose(device.copy(hardware = hw), m))
        assertEquals(FirmwareChoice.Unknown, choose(device))
    }

    @Test
    fun `the board revision must be in the range, 0 means unknown`() {
        val m = manifest("2.2.0", build("2.2.0", min = 3, max = 4))
        assertEquals(FirmwareChoice.NoneForModel, choose(device, m))
        assertTrue(choose(device.copy(revision = 3), m) is FirmwareChoice.Newer)
        assertEquals(FirmwareChoice.NoneForModel, choose(device.copy(revision = 5), m))
        assertEquals(FirmwareChoice.NoneForModel, choose(device.copy(revision = 0), m))
        // Two builds of one version for different boards
        val two = manifest("2.2.0", build("2.2.0", min = 3, max = 4).put("file", "b.gmz"), build("2.2.0", min = 0, max = 2).put("file", "a.gmz"))
        assertEquals("a.gmz", (choose(device, two) as FirmwareChoice.Newer).offer.build.file)
    }

    @Test
    fun `damaged and newer lists are ignored`() {
        assertNull(FirmwareManifest.parse("{"))
        assertNull(FirmwareManifest.parse("""{"schema":2,"version":"3.0.0","builds":[]}"""))
        assertNull(FirmwareManifest.parse("""{"schema":1,"version":"3.0.0","builds":[{"hw":"GMZ-06"}]}"""))
    }

    companion object {
        fun release(tag: String, vararg files: String, draft: Boolean = false, prerelease: Boolean = false, body: String = "Notes"): JSONObject = JSONObject()
            .put("tag_name", tag).put("draft", draft).put("prerelease", prerelease).put("body", body).put("html_url", "https://example.org/$tag")
            .put("assets", JSONArray(files.map { JSONObject().put("name", it).put("browser_download_url", "https://example.org/$it").put("size", 1000) }))

        fun releases(vararg list: JSONObject) = JSONArray(list.toList()).toString()
    }
}
