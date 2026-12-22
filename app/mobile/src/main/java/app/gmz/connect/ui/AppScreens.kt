// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.BuildInfo
import app.gmz.connect.R
import app.gmz.connect.data.Share
import app.gmz.connect.device.BleConnector
import app.gmz.connect.device.Connection
import app.gmz.connect.update.AppUpdater
import app.gmz.connect.update.FirmwareChoice
import app.gmz.connect.update.GitHub
import app.gmz.connect.update.Release
import app.gmz.connect.update.Releases
import app.gmz.connect.util.Format
import app.gmz.connect.util.Language

// --- First start ----------------------------------------------------------------------------------------------------

@Composable
fun Onboarding(graph: AppGraph, start: Int = 0) {
    var page by rememberSaveable { mutableIntStateOf(start) }
    val finish = { graph.prefs.change { copy(onboarded = true) } }
    val afterBluetooth = { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !graph.notifications.allowed()) page = 2 else finish() }
    val askBluetooth = rememberPermissionRequest(BleConnector.PERMISSIONS) { if (it) afterBluetooth() }
    val askNotifications = rememberPermissionRequest(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray(),
    ) { finish() }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.weight(1f).widthIn(max = 480.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(24.dp))
            when (page) {
                0 -> {
                    Image(painterResource(R.drawable.logo), null, Modifier.size(116.dp))
                    Headline(stringResource(R.string.app_name), stringResource(R.string.welcome_text))
                    Feature(Icons.Gauge, stringResource(R.string.welcome_live))
                    Feature(Icons.Sliders, stringResource(R.string.welcome_control))
                    Feature(Icons.Chip, stringResource(R.string.welcome_updates))
                    Spacer(Modifier.height(20.dp))
                    Hint(stringResource(R.string.not_a_dosimeter), style = MaterialTheme.typography.bodySmall.copy(textAlign = TextAlign.Center))
                }
                1 -> {
                    Badge(Icons.Bluetooth, size = 104.dp, color = MaterialTheme.colorScheme.primaryContainer, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Headline(
                        stringResource(R.string.onboarding_bluetooth),
                        stringResource(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) R.string.onboarding_bluetooth_text else R.string.onboarding_location_text),
                    )
                    Feature(Icons.Power, stringResource(R.string.onboarding_step1))
                    Feature(Icons.Lock, stringResource(R.string.onboarding_step2))
                }
                else -> {
                    Badge(Icons.Bell, size = 104.dp, color = MaterialTheme.colorScheme.primaryContainer, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Headline(stringResource(R.string.onboarding_notifications), stringResource(R.string.onboarding_notifications_text))
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0..2) Box(Modifier.size(if (i == page) 24.dp else 8.dp, 8.dp).background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
        }
        Button(
            {
                when (page) {
                    0 -> page = 1
                    1 -> if (graph.bluetooth.hasPermission()) afterBluetooth() else askBluetooth()
                    else -> askNotifications()
                }
            },
            Modifier.widthIn(max = 480.dp).fillMaxWidth().height(56.dp),
        ) { Text(stringResource(if (page == 0) R.string.get_started else R.string.allow), style = MaterialTheme.typography.titleMedium) }
        TextButton({ if (page == 1) afterBluetooth() else finish() }, Modifier.heightIn(min = 48.dp), enabled = page > 0) {
            Text(if (page > 0) stringResource(R.string.not_now) else "")
        }
    }
}

@Composable
private fun Headline(title: String, text: String) {
    Spacer(Modifier.height(28.dp))
    Text(title, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun Feature(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(icon)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

// --- Settings of the app --------------------------------------------------------------------------------------------

@Composable
fun AppSettingsScreen(graph: AppGraph, nav: Navigator) {
    val app by graph.prefs.app.collectAsStateWithLifecycle()
    val updates by graph.updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showUpdate by rememberSaveable { mutableStateOf(false) }
    var language by remember { mutableStateOf(Language.current(context)) }
    val askNotifications = rememberPermissionRequest(arrayOf("android.permission.POST_NOTIFICATIONS")) { }
    val ensureNotifications = { if (!graph.notifications.allowed()) askNotifications() }

    Page(stringResource(R.string.app_settings), nav::back) {
        RowPanel {
            SwitchEntry(stringResource(R.string.stay_connected), app.stayConnected, stringResource(R.string.stay_connected_text), Icons.Bluetooth) {
                if (it) ensureNotifications()
                graph.prefs.change { copy(stayConnected = it) }
            }
            SwitchEntry(stringResource(R.string.alarm_notifications), app.alarmNotifications, stringResource(R.string.alarm_notifications_text), Icons.Bell) {
                if (it) ensureNotifications()
                graph.prefs.change { copy(alarmNotifications = it) }
            }
            SwitchEntry(stringResource(R.string.keep_screen_on), app.keepScreenOn, stringResource(R.string.keep_screen_on_text), Icons.Sun) { graph.prefs.change { copy(keepScreenOn = it) } }
        }
        RowPanel {
            ChoiceEntry(
                stringResource(R.string.language), language,
                Language.ALL.map { (tag, name) -> tag to name.ifEmpty { stringResource(R.string.language_system) } },
            ) {
                language = it
                if (Language.set(context, it)) (context as? Activity)?.recreate()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SwitchEntry(stringResource(R.string.dynamic_color), app.dynamicColor, stringResource(R.string.dynamic_color_text)) { graph.prefs.change { copy(dynamicColor = it) } }
            }
        }
        SectionTitle(stringResource(R.string.updates))
        updates.app?.let { release ->
            RowPanel { Entry(stringResource(R.string.update_app_title, release.version), subtitle = stringResource(R.string.show_update), icon = Icons.Download, trailing = { Dot() }) { showUpdate = true } }
        }
        RowPanel { SwitchEntry(stringResource(R.string.check_updates), app.checkUpdates, stringResource(R.string.check_updates_text), Icons.Search) { graph.prefs.change { copy(checkUpdates = it) } } }
        CheckRow(graph)
        RowPanel(stringResource(R.string.about)) {
            Fact(stringResource(R.string.version), BuildInfo.version(context))
            Entry(stringResource(R.string.source_code), subtitle = "github.com/marvinramm/GMZ-Geiger-Counter", icon = Icons.Open) { Share.open(context, GitHub.PAGE) }
            Entry(stringResource(R.string.licenses), subtitle = stringResource(R.string.licenses_text), icon = Icons.File) { nav.open(Route.LICENSES) }
        }
        Hint(stringResource(R.string.not_a_dosimeter), Modifier.padding(horizontal = 6.dp), MaterialTheme.typography.bodySmall)
        Hint("Copyright © 2021–2026 Marvin Ramm · CC BY-NC-SA 4.0", Modifier.padding(horizontal = 6.dp), MaterialTheme.typography.bodySmall)
    }
    updates.app?.let { if (showUpdate) AppUpdateDialog(graph, it) { showUpdate = false } }
}

/** Licences of the libraries in the APK (assets/third_party_notices.txt). */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val text = remember { context.assets.open("third_party_notices.txt").bufferedReader().use { it.readText() } }
    Page(stringResource(R.string.licenses), onBack) {
        for (part in remember(text) { text.split("\n\n") }) Text(part, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

// --- Updates of the app and hints -----------------------------------------------------------------------------------

@Composable
private fun Banner(icon: ImageVector, title: String, text: String, onHide: () -> Unit, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onHide) { Text(stringResource(R.string.later), color = MaterialTheme.colorScheme.onTertiaryContainer) }
        }
    }
}

@Composable
fun AppUpdateBanner(graph: AppGraph) {
    val updates by graph.updates.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    val release = updates.app
    AnimatedVisibility(release != null && updates.hiddenApp != release.version) {
        Banner(Icons.Download, stringResource(R.string.update_app_title, release?.version.orEmpty()), stringResource(R.string.show_update), { release?.let { graph.updates.hideApp(it.version) } }) { open = true }
    }
    if (open && release != null) AppUpdateDialog(graph, release) { open = false }
}

@Composable
fun FirmwareBanner(graph: AppGraph, onOpen: () -> Unit) {
    val updates by graph.updates.state.collectAsStateWithLifecycle()
    val identity by graph.device.identity.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    if (connection.device?.isDemo == true) return
    val offer = identity?.let { (updates.firmwareFor(it) as? FirmwareChoice.Newer)?.offer }
    AnimatedVisibility(offer != null && updates.hiddenFirmware != offer.version && connection is Connection.Ready) {
        Banner(
            Icons.Chip, stringResource(R.string.update_firmware_title, offer?.version.orEmpty()), stringResource(R.string.update_firmware_text, identity?.name.orEmpty()),
            { offer?.let { graph.updates.hideFirmware(it.version) } }, onOpen,
        )
    }
}

@Composable
fun AppUpdateDialog(graph: AppGraph, release: Release, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by graph.appUpdater.state.collectAsStateWithLifecycle()
    val close = {
        graph.appUpdater.cancel()
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = { if (state !is AppUpdater.State.Downloading) close() },
        icon = { Image(painterResource(R.drawable.logo), null, Modifier.size(48.dp)) },
        title = { Text(stringResource(R.string.update_app_title, release.version), textAlign = TextAlign.Center) },
        text = {
            when (val s = state) {
                is AppUpdater.State.Downloading -> Column {
                    Text(stringResource(R.string.downloading))
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(Format.percent(s.progress.toDouble(), locale()))
                }
                is AppUpdater.State.Ready -> Text(stringResource(R.string.update_ready_text))
                is AppUpdater.State.Failed -> Text(
                    stringResource(
                        when (s.problem) {
                            AppUpdater.Problem.DOWNLOAD -> R.string.fail_download
                            AppUpdater.Problem.CHECKSUM -> R.string.err_checksum
                            AppUpdater.Problem.OTHER_APP, AppUpdater.Problem.SIGNATURE -> R.string.fail_signature
                        },
                    ),
                )
                AppUpdater.State.Idle -> Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    val size = release.asset(Releases.apkName(release.version))?.size ?: 0
                    Hint(stringResource(R.string.update_from_to, BuildInfo.version(context), release.version) + if (size > 0) " · ${Format.size(size, locale())}" else "")
                    if (release.notes.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(plainNotes(release.notes))
                    }
                }
            }
        },
        confirmButton = {
            when (val s = state) {
                AppUpdater.State.Idle -> TextButton({ graph.appUpdater.start(release) }) { Text(stringResource(R.string.install)) }
                is AppUpdater.State.Ready -> TextButton({ graph.appUpdater.install(s.apk) }) { Text(stringResource(R.string.install)) }
                is AppUpdater.State.Failed -> TextButton({ Share.open(context, release.page.ifEmpty { GitHub.PAGE }) }) { Text(stringResource(R.string.open_release)) }
                is AppUpdater.State.Downloading -> Unit
            }
        },
        dismissButton = { TextButton(close) { Text(stringResource(if (state is AppUpdater.State.Downloading) R.string.cancel else R.string.later)) } },
    )
}
