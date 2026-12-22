// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import android.app.Application
import android.content.res.Configuration
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.gmz.connect.data.SavedDevice
import app.gmz.connect.device.Connection
import app.gmz.connect.device.FoundDevice
import app.gmz.connect.device.StopReason
import app.gmz.connect.protocol.Calibration
import app.gmz.connect.protocol.FirmwarePackage
import app.gmz.connect.protocol.Key
import app.gmz.connect.protocol.WifiState
import app.gmz.connect.ui.AppRoot
import app.gmz.connect.ui.ConnectContent
import app.gmz.connect.ui.GmzTheme
import app.gmz.connect.ui.Hurdle
import app.gmz.connect.ui.Icons
import app.gmz.connect.ui.LiveView
import app.gmz.connect.ui.Onboarding
import app.gmz.connect.ui.Route
import app.gmz.connect.update.FirmwareUpdater
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow

/**
 * Renders the real app with the simulated device. Without `-Pscreenshots` it only checks that every page composes,
 * with it the pictures are written to docs/screenshots/. The clock of the animations is stopped.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xhdpi", application = Application::class)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private class Picture(val language: String, val night: Boolean, val content: @Composable () -> Unit)

    private var picture by mutableStateOf<Picture?>(null)
    private var started = false
    private val worlds = mutableListOf<World>()

    @After
    fun close() = worlds.forEach { it.close() }

    private fun shoot(name: String, language: String = "de", night: Boolean = false, click: String? = null, settle: Long = 1_500, content: @Composable () -> Unit) {
        picture = Picture(language, night, content)
        if (!started) {
            started = true
            compose.mainClock.autoAdvance = false
            compose.setContent { picture?.let { key(it) { Frame(it) } } }
        }
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(settle)
        compose.waitForIdle()
        if (click != null) {
            compose.onAllNodesWithText(click)[0].performClick()
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
        // The complete set in every language is only for checking and stays out of the repository
        val folder = System.getProperty("gmz.screenshotDir").takeUnless { name.startsWith("all/") } ?: "build/screenshots"
        val roots = compose.onAllNodes(isRoot())
        roots[roots.fetchSemanticsNodes().lastIndex].captureRoboImage("$folder/$name.png")
    }

    @Composable
    private fun Frame(p: Picture) {
        val base = LocalContext.current
        val current = LocalConfiguration.current
        val config = remember {
            Configuration(current).apply {
                setLocale(Locale.forLanguageTag(p.language))
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (p.night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
        }
        val context = remember { base.createConfigurationContext(config) }
        CompositionLocalProvider(
            LocalContext provides context, LocalConfiguration provides config, LocalResources provides context.resources,
            LocalActivityResultRegistryOwner provides base as ActivityResultRegistryOwner,
        ) {
            GmzTheme(dynamicColor = false) { p.content() }
        }
    }

    /** Background radiation with a weak source passing by. */
    private fun calm(second: Int) = 0.13 + 0.75 * exp(-((second - 95) / 16.0).pow(2))

    private fun world(scene: (Int) -> Double = ::calm, seconds: Int = 150, prepare: World.() -> Unit = {}) = World(scene).apply {
        worlds += this
        graph.prefs.change { copy(onboarded = true) }
        connect()
        run(seconds * 1000L)
        prepare()
    }

    private fun page(w: World, vararg routes: Route, view: LiveView = LiveView.RATE): @Composable () -> Unit = { AppRoot(w.graph, routes.toList(), view) }

    private val found = listOf(FoundDevice("AA", "GMZ-9003776", -48, 0), FoundDevice("BB", "GMZ-9004112", -71, 0))
    private val saved = SavedDevice("AA", "Werkstatt", "GMZ-9003776", "GMZ-06", 2, "2.0.0", "9003776")

    private fun connecting(connection: Connection, hurdle: Hurdle? = null, devices: List<SavedDevice> = emptyList(), found: List<FoundDevice> = this.found): @Composable () -> Unit =
        { ConnectContent(connection, hurdle, devices, found, hurdle == null, {}, {}, {}, {}, {}, {}, {}, {}, {}) }

    /** Waits for a second with several pulses, so there are tracks in the cloud chamber. */
    private fun World.busySecond(pulses: Int) = until("$pulses pulses") { (device.live.value?.cps ?: 0) >= pulses }

    private fun alarm() = world({ if (it > 120) 42.0 else 0.13 }, seconds = 160)
    private fun counting() = world { device.startCount(10, true); run(14_000) }
    private fun counted() = world { device.startCount(5, true); run(20_000) }
    private fun calibrated() = world({ 6.0 }) {
        device.startCalibration(10)
        until("result") { device.calibration.value.state == Calibration.State.DONE }
        run(1_000)
    }

    private fun sending() = world {
        graph.firmware.open(FirmwarePackage.build(ByteArray(1_800_000) { (it * 31).toByte() }, "GMZ-06", "2.1.0"))
        graph.firmware.install((graph.firmware.state.value as FirmwareUpdater.State.Ready).firmware)
        until("half") { ((graph.firmware.state.value as? FirmwareUpdater.State.Sending)?.progress ?: 0f) > 0.63f }
    }

    private fun own() = world {
        graph.wifi.change(WifiState.OWN)
        run(8_000)
    }

    // --- Pictures for the documentation -----------------------------------------------------------------------------

    @Test
    fun phone() {
        val w = world { busySecond(3) }
        val a = alarm()
        for ((l, night) in listOf("de" to false, "en" to false, "de" to true)) {
            val end = if (night) "$l-dark" else l
            shoot("01-live-$end", l, night, settle = TRACKS, content = page(w))
            shoot("02-alarm-$end", l, night, settle = TRACKS, content = page(a))
            shoot("03-cpm-$end", l, night, settle = TRACKS, content = page(w, view = LiveView.CPM))
            shoot("04-dosimeter-$end", l, night, settle = TRACKS, content = page(w, view = LiveView.DOSE))
            shoot("05-dose-$end", l, night, content = page(w, Route.LIVE, Route.DOSE))
            shoot("06-measure-$end", l, night, content = page(w, Route.LIVE, Route.MEASURE))
            shoot("07-device-$end", l, night, content = page(w, Route.LIVE, Route.DEVICE))
            shoot("08-connect-$end", l, night, content = connecting(Connection.None))
            shoot("09-pairing-$end", l, night, content = connecting(Connection.Pairing(SavedDevice("AA", "GMZ-9003776"))))
        }
        val c = counting()
        val r = calibrated()
        val s = sending()
        for (l in listOf("de", "en")) {
            shoot("10-count-$l", l, content = page(c, Route.LIVE, Route.COUNT))
            shoot("11-calibration-$l", l, content = page(r, Route.LIVE, Route.CALIBRATION))
            shoot("12-firmware-$l", l, content = page(s, Route.LIVE, Route.FIRMWARE))
        }
        shoot("12-firmware-de-dark", "de", true, content = page(s, Route.LIVE, Route.FIRMWARE))
        shoot("13-display-de", "de", content = page(w, Route.LIVE, Route.SET_DISPLAY))
        shoot("14-welcome-de", "de") { Onboarding(w.graph) }
        shoot("14-welcome-en", "en") { Onboarding(w.graph) }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-hdpi")
    fun tablet() {
        val w = world { busySecond(3) }
        shoot("20-tablet-live", "de", settle = TRACKS, content = page(w))
        shoot("21-tablet-dose", "de", true, content = page(w, Route.LIVE, Route.DOSE))
        shoot("22-tablet-device", "en", content = page(w, Route.LIVE, Route.DEVICE))
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xhdpi")
    fun landscape() {
        val w = world { busySecond(3) }
        shoot("23-landscape-live", "de", settle = TRACKS, content = page(w))
        shoot("24-landscape-measure", "en", content = page(w, Route.LIVE, Route.MEASURE))
    }

    // --- Everything, for checking -----------------------------------------------------------------------------------

    /** Every page in its whole length, in all languages. */
    @Test
    @Config(qualifiers = "w360dp-h1700dp-hdpi")
    fun everything() {
        val w = world()
        val counting = counting()
        val counted = counted()
        val calibrating = world { device.startCalibration(60); run(12_000) }
        val calibrated = calibrated()
        val sending = sending()
        val own = own()
        val ready = world { graph.firmware.open(FirmwarePackage.build(ByteArray(900_000), "GMZ-06", "2.1.0")) }
        val wrong = world { graph.firmware.open(FirmwarePackage.build(ByteArray(900), "GMZ-07", "2.1.0")) }
        val log = world {
            graph.files.load()
            run(2_000)
            graph.files.open(graph.files.state.value.files!!.first())
            run(10_000)
        }
        val custom = world {
            device.set(Key.TUBE, 4)
            device.set(Key.UNIT, 1)
            run(2_000)
        }
        val languages = if (System.getProperty("gmz.screenshots") == "true") listOf("de", "en", "fr", "es", "it", "nl") else listOf("de")
        for (l in languages) {
            fun all(name: String, click: String? = null, content: @Composable () -> Unit) = shoot("all/$l-$name", l, l == "es" || l == "nl", click, content = content)
            for (i in 0..2) all("onboarding$i") { Onboarding(w.graph, i) }
            all("connect", content = connecting(Connection.None, devices = listOf(saved)))
            all("connect-bluetooth", content = connecting(Connection.None, Hurdle.BLUETOOTH, listOf(saved), emptyList()))
            all("connect-permission", content = connecting(Connection.None, Hurdle.PERMISSION, found = emptyList()))
            all("connect-location", content = connecting(Connection.None, Hurdle.LOCATION, found = emptyList()))
            all("pairing", content = connecting(Connection.Pairing(saved)))
            for (r in StopReason.entries) all("stopped-${r.name.lowercase()}", content = connecting(Connection.Stopped(saved, r), found = emptyList()))
            all("live", content = page(custom))
            all("dose", content = page(w, Route.LIVE, Route.DOSE))
            all("measure", content = page(counting, Route.LIVE, Route.MEASURE))
            all("count", content = page(w, Route.LIVE, Route.COUNT))
            all("count-running", content = page(counting, Route.LIVE, Route.COUNT))
            all("count-done", content = page(counted, Route.LIVE, Route.COUNT))
            all("calibration", content = page(w, Route.LIVE, Route.CALIBRATION))
            all("calibration-running", content = page(calibrating, Route.LIVE, Route.CALIBRATION))
            all("calibration-done", content = page(calibrated, Route.LIVE, Route.CALIBRATION))
            all("recordings", content = page(w, Route.LIVE, Route.RECORDINGS))
            all("logs", content = page(log, Route.LIVE, Route.LOGS))
            all("log", content = page(log, Route.LIVE, Route.LOG))
            all("device", content = page(w, Route.LIVE, Route.DEVICE))
            all("set-measure", content = page(custom, Route.LIVE, Route.SET_MEASURE))
            all("set-alarm", content = page(w, Route.LIVE, Route.SET_ALARM))
            all("set-display", content = page(w, Route.LIVE, Route.SET_DISPLAY))
            all("set-general", content = page(w, Route.LIVE, Route.SET_GENERAL))
            all("wifi", content = page(own, Route.LIVE, Route.WIFI))
            all("info", content = page(w, Route.LIVE, Route.INFO))
            all("firmware", content = page(w, Route.LIVE, Route.FIRMWARE))
            all("firmware-ready", content = page(ready, Route.LIVE, Route.FIRMWARE))
            all("firmware-sending", content = page(sending, Route.LIVE, Route.FIRMWARE))
            all("firmware-wrong", content = page(wrong, Route.LIVE, Route.FIRMWARE))
            all("app", content = page(w, Route.LIVE, Route.APP))
            all("licenses", content = page(w, Route.LIVE, Route.LICENSES))
        }
        shoot("all/icons") { IconSheet() }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun IconSheet() {
        val icons = remember {
            Icons::class.java.methods.filter { it.name.startsWith("get") && it.returnType == ImageVector::class.java }.sortedBy { it.name }
                .map { it.name.removePrefix("get") to it.invoke(Icons) as ImageVector }
        }
        FlowRow(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(8.dp)) {
            for ((name, icon) in icons) {
                Column(Modifier.size(84.dp, 92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Text(name, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    private companion object {
        /** All tracks of the second have started then, and none has faded yet. */
        const val TRACKS = 1_000L
    }
}
