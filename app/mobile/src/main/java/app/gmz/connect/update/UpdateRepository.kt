// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.update

import app.gmz.connect.data.Prefs
import app.gmz.connect.protocol.Identity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Searches GitHub for new versions of the app and of the firmware and remembers the last result. */
class UpdateRepository(
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    private val source: ReleaseSource,
    private val appVersion: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    enum class Check { IDLE, RUNNING, DONE, FAILED }

    data class State(
        val check: Check = Check.IDLE,
        val app: Release? = null,
        val firmware: List<Release> = emptyList(),
        val manifests: Map<String, FirmwareManifest> = emptyMap(),
        val hiddenApp: String = "",
        val hiddenFirmware: String = "",
        val lastCheck: Long = 0,
    ) {
        fun firmwareFor(device: Identity) = FirmwareChoice.select(firmware, manifests, device)
    }

    private val _state = MutableStateFlow(cached())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    /** At the start of the app: only if the last search was some hours ago. [onResult] also runs with the stored result. */
    fun checkAtStart(onResult: () -> Unit) {
        if (!prefs.app.value.checkUpdates) return
        val age = now() - prefs.lastCheck
        if (age in 0 until INTERVAL_MS) onResult() else check(onResult)
    }

    fun check(onResult: () -> Unit = {}) {
        if (job?.isActive == true) return
        _state.value = _state.value.copy(check = Check.RUNNING)
        job = scope.launch {
            val ok = try {
                load()
                true
            } catch (_: IOException) {
                false
            } catch (_: JSONException) {
                false
            }
            if (ok) prefs.lastCheck = now()
            _state.value = cached().copy(check = if (ok) Check.DONE else Check.FAILED)
            onResult()
        }
    }

    private suspend fun load() {
        val listing = source.releases(if (prefs.releases.isEmpty()) "" else prefs.releasesTag)
        val releases = Releases.parse(listing?.json ?: prefs.releases)
        val known = manifests()
        val texts = JSONObject()
        for (release in releases.firmware.take(MAX_MANIFESTS)) {
            // A published list never changes, so each one is loaded only once
            val text = known[release.version] ?: source.text(release.asset(Releases.MANIFEST)!!.url)
            if (FirmwareManifest.parse(text) != null) texts.put(release.version, text)
        }
        prefs.manifests = texts.toString()
        if (listing != null) {
            prefs.releases = listing.json
            prefs.releasesTag = listing.etag
        }
    }

    private fun manifests(): Map<String, String> = runCatching {
        val json = JSONObject(prefs.manifests.ifEmpty { "{}" })
        json.keys().asSequence().associateWith { json.getString(it) }
    }.getOrDefault(emptyMap())

    private fun cached(): State {
        val releases = runCatching { Releases.parse(prefs.releases.ifEmpty { "[]" }) }.getOrDefault(Releases(emptyList(), emptyList()))
        return State(
            app = releases.app.firstOrNull()?.takeIf { Versions.isNewer(it.version, appVersion) },
            firmware = releases.firmware,
            manifests = manifests().mapNotNull { (version, text) -> FirmwareManifest.parse(text)?.let { version to it } }.toMap(),
            hiddenApp = prefs.hiddenApp,
            hiddenFirmware = prefs.hiddenFirmware,
            lastCheck = prefs.lastCheck,
        )
    }

    /** "Later": no banner for this version any more. The settings still offer it. */
    fun hideApp(version: String) {
        prefs.hiddenApp = version
        _state.value = _state.value.copy(hiddenApp = version)
    }

    fun hideFirmware(version: String) {
        prefs.hiddenFirmware = version
        _state.value = _state.value.copy(hiddenFirmware = version)
    }

    private companion object {
        const val INTERVAL_MS = 4 * 60 * 60 * 1000L
        const val MAX_MANIFESTS = 10
    }
}
