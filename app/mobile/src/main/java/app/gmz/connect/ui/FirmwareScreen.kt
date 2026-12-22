// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.device.Connection
import app.gmz.connect.device.DemoDevice
import app.gmz.connect.protocol.FirmwarePackage
import app.gmz.connect.protocol.Identity
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Live
import app.gmz.connect.protocol.PackageHeader
import app.gmz.connect.protocol.PackageProblem
import app.gmz.connect.update.FirmwareChoice
import app.gmz.connect.update.FirmwareUpdater
import app.gmz.connect.update.UpdateRepository
import app.gmz.connect.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.random.Random

private const val LOW_BATTERY = 30

@Composable
fun FirmwareScreen(graph: AppGraph, onBack: () -> Unit) {
    val state by graph.firmware.state.collectAsStateWithLifecycle()
    val identity by graph.device.identity.collectAsStateWithLifecycle()
    val connection by graph.device.connection.collectAsStateWithLifecycle()
    val live by graph.device.live.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var stopping by rememberSaveable { mutableStateOf(false) }
    val busy = state is FirmwareUpdater.State.Sending || state is FirmwareUpdater.State.Finishing
    LaunchedEffect(state is FirmwareUpdater.State.Done) { if (state is FirmwareUpdater.State.Done) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    BackHandler(busy) { if (state is FirmwareUpdater.State.Sending) stopping = true }

    val leave = {
        graph.firmware.reset()
        onBack()
    }
    Page(stringResource(R.string.firmware), if (busy) null else leave) {
        AnimatedContent(state, contentKey = { it::class }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "firmware") { s ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (s) {
                    FirmwareUpdater.State.Idle -> Overview(graph, identity, connection)
                    is FirmwareUpdater.State.Loading -> Panel {
                        Text(stringResource(R.string.firmware_loading, s.version), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth())
                    }
                    is FirmwareUpdater.State.Ready -> ReadyToInstall(s.firmware, identity, live, connection is Connection.Ready, onCancel = graph.firmware::reset) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        graph.firmware.install(s.firmware)
                    }
                    is FirmwareUpdater.State.Sending -> Sending(s) { stopping = true }
                    is FirmwareUpdater.State.Finishing -> Column(
                        Modifier.fillMaxWidth().padding(vertical = 40.dp).keepScreenOn(), horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(Modifier.size(72.dp), strokeWidth = 7.dp, strokeCap = StrokeCap.Round)
                        Spacer(Modifier.height(24.dp))
                        Text(stringResource(R.string.firmware_restarting), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.firmware_restarting_text), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    is FirmwareUpdater.State.Done -> Empty(Icons.Check, stringResource(R.string.firmware_done), stringResource(R.string.firmware_done_text, s.version)) {
                        Button(leave) { Text(stringResource(R.string.done)) }
                    }
                    is FirmwareUpdater.State.Failed -> Empty(Icons.Warning, stringResource(R.string.firmware_failed), failureText(s.failure, identity)) {
                        Button(graph.firmware::reset) { Text(stringResource(R.string.back)) }
                    }
                }
            }
        }
    }
    if (stopping && state is FirmwareUpdater.State.Sending) {
        ConfirmDialog(stringResource(R.string.firmware_stop), stringResource(R.string.firmware_stop_text), stringResource(R.string.stop), danger = true, onDismiss = { stopping = false }, onConfirm = graph.firmware::cancel)
    }
}

@Composable
private fun Overview(graph: AppGraph, identity: Identity?, connection: Connection) {
    val updates by graph.updates.state.collectAsStateWithLifecycle()
    val connected = connection is Connection.Ready
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readAtMost(PackageHeader.SIZE + 16 * 1024 * 1024) } }.getOrNull() }
            graph.firmware.open(file ?: ByteArray(0))
        }
    }
    if (identity == null) {
        Hint(stringResource(R.string.connection_searching))
        return
    }
    val choice = updates.firmwareFor(identity)
    val offer = (choice as? FirmwareChoice.Newer)?.offer
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DevicePicture(Modifier.width(58.dp).height(86.dp))
            Spacer(Modifier.width(18.dp))
            Column {
                Text("GeigerOS ${identity.firmware}", style = MaterialTheme.typography.headlineSmall)
                Hint(
                    if (identity.revision == 0) identity.hardware else stringResource(R.string.model_revision, identity.hardware, identity.revision),
                )
            }
        }
    }
    val demo = connection.device?.isDemo == true
    when {
        demo -> Panel {
            Text(stringResource(R.string.firmware_demo), style = MaterialTheme.typography.titleMedium)
            Hint(stringResource(R.string.firmware_demo_text))
            Spacer(Modifier.height(14.dp))
            Button({ graph.firmware.open(demoPackage(identity.firmware)) }, enabled = connected) { Text(stringResource(R.string.install)) }
        }
        offer != null -> Panel(color = MaterialTheme.colorScheme.primaryContainer) {
            val ink = MaterialTheme.colorScheme.onPrimaryContainer
            Text(stringResource(R.string.firmware_available, offer.version), style = MaterialTheme.typography.titleLarge, color = ink)
            Text(Format.size(offer.build.size, locale()), style = MaterialTheme.typography.bodyMedium, color = ink)
            if (offer.release.notes.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(plainNotes(offer.release.notes), style = MaterialTheme.typography.bodyMedium, color = ink)
            }
            Spacer(Modifier.height(16.dp))
            Button({ graph.firmware.load(offer) }, enabled = connected) {
                Icon(Icons.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.load_and_check))
            }
        }
        else -> Panel {
            Text(
                stringResource(
                    when (choice) {
                        is FirmwareChoice.Current -> R.string.firmware_current
                        FirmwareChoice.NoneForModel -> R.string.firmware_none
                        else -> R.string.firmware_unknown
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Hint(
                when (choice) {
                    is FirmwareChoice.Current -> stringResource(R.string.firmware_current_text)
                    FirmwareChoice.NoneForModel -> stringResource(R.string.firmware_none_text, identity.hardware, identity.revision)
                    else -> stringResource(R.string.firmware_unknown_text)
                },
            )
        }
    }
    if (!demo) CheckRow(graph)
    RowPanel {
        Entry(stringResource(R.string.firmware_file), subtitle = stringResource(R.string.firmware_file_text), icon = Icons.File, enabled = connected) { picker.launch(arrayOf("*/*")) }
    }
}

/** "Search now" with the result of the last search. */
@Composable
fun CheckRow(graph: AppGraph) {
    val updates by graph.updates.state.collectAsStateWithLifecycle()
    val running = updates.check == UpdateRepository.Check.RUNNING
    RowPanel {
        Entry(
            stringResource(R.string.check_now), icon = Icons.Search, enabled = !running,
            subtitle = when {
                running -> stringResource(R.string.checking)
                updates.check == UpdateRepository.Check.FAILED -> stringResource(R.string.check_failed)
                updates.lastCheck > 0 -> stringResource(R.string.last_check, DateUtils.getRelativeTimeSpanString(updates.lastCheck, graph.now(), DateUtils.MINUTE_IN_MILLIS))
                else -> stringResource(R.string.never_checked)
            },
            trailing = if (running) ({ CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp) }) else null,
            onClick = { graph.updates.check() },
        )
    }
}

@Composable
private fun ReadyToInstall(firmware: FirmwarePackage, identity: Identity?, live: Live?, connected: Boolean, onCancel: () -> Unit, onInstall: () -> Unit) {
    val low = live != null && live.battery < LOW_BATTERY && !live.charging
    var anyway by remember { mutableStateOf(false) }
    Panel {
        Text(stringResource(R.string.firmware_ready, firmware.version), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Checked(stringResource(R.string.check_model, firmware.header.hardware))
        Checked(stringResource(R.string.check_hash))
        Checked(stringResource(R.string.check_size, Format.size(firmware.size.toLong(), locale())))
    }
    RowPanel {
        Fact(stringResource(R.string.installed), identity?.firmware.orEmpty())
        Fact(stringResource(R.string.new_version), firmware.version)
        if (live != null) Fact(stringResource(R.string.battery), "${live.battery} %")
    }
    if (low) {
        Panel(color = LocalLevels.current.container(Level.ELEVATED)) {
            val ink = LocalLevels.current.text(Level.ELEVATED)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Battery, null, tint = ink)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(stringResource(R.string.battery_low), style = MaterialTheme.typography.titleMedium, color = ink)
                    Text(stringResource(R.string.battery_low_text), style = MaterialTheme.typography.bodyMedium, color = ink)
                }
            }
            if (!anyway) TextButton({ anyway = true }, Modifier.align(Alignment.End)) { Text(stringResource(R.string.continue_anyway), color = ink) }
        }
    }
    Hint(stringResource(R.string.firmware_stay_near), Modifier.padding(horizontal = 6.dp))
    Button(onInstall, Modifier.fillMaxWidth().height(56.dp), enabled = connected && (!low || anyway)) { Text(stringResource(R.string.install), style = MaterialTheme.typography.titleMedium) }
    OutlinedButton(onCancel, Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun Checked(text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Check, null, Modifier.size(20.dp), tint = LocalLevels.current.main(Level.NORMAL))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Sending(s: FirmwareUpdater.State.Sending, onStop: () -> Unit) {
    Column(Modifier.fillMaxWidth().keepScreenOn(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(12.dp))
        ShareRing(s.progress, if (s.interrupted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary, Modifier.size(300.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(s.progress * 100).toInt()} %", style = MaterialTheme.typography.displayMedium)
                Hint("GeigerOS ${s.version}")
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            when {
                s.interrupted -> stringResource(R.string.firmware_interrupted)
                s.secondsLeft == null -> stringResource(R.string.firmware_starting)
                else -> stringResource(R.string.firmware_left, Format.duration(s.secondsLeft!!.toLong()))
            },
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Hint(
            stringResource(R.string.loading_of, Format.size(s.position.toLong(), locale()), Format.size(s.size.toLong(), locale())) +
                if (s.bytesPerSecond > 0) " · ${Format.size(s.bytesPerSecond.toLong(), locale())}/s" else "",
        )
        Spacer(Modifier.height(24.dp))
        Hint(stringResource(R.string.firmware_stay_near), Modifier.padding(horizontal = 12.dp))
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onStop) { Text(stringResource(R.string.cancel)) }
        Box(Modifier.height(8.dp))
    }
}

@Composable
private fun failureText(f: FirmwareUpdater.Failure, identity: Identity?): String = when (f) {
    FirmwareUpdater.Failure.Download -> stringResource(R.string.fail_download)
    FirmwareUpdater.Failure.Connection -> stringResource(R.string.fail_connection)
    FirmwareUpdater.Failure.NoRestart -> stringResource(R.string.fail_no_restart)
    is FirmwareUpdater.Failure.RolledBack -> stringResource(R.string.fail_rolled_back, f.version)
    is FirmwareUpdater.Failure.Device -> stringResource(errorText(f.code))
    is FirmwareUpdater.Failure.Package -> when (f.problem) {
        PackageProblem.NOT_A_PACKAGE -> stringResource(R.string.err_package)
        PackageProblem.DAMAGED -> stringResource(R.string.err_checksum)
        PackageProblem.MODEL -> stringResource(R.string.fail_model, f.hardware.orEmpty(), identity?.hardware.orEmpty())
        PackageProblem.REVISION -> stringResource(R.string.err_revision)
        PackageProblem.APP_TOO_OLD -> stringResource(R.string.fail_app_old)
        PackageProblem.NOT_GEIGEROS -> stringResource(R.string.fail_not_geigeros)
    }
}

/** Release notes are Markdown. The marks for headings, bold text and lists are replaced. */
fun plainNotes(notes: String): String = notes.lines().joinToString("\n") { line ->
    line.replace("**", "").replace("`", "").replace(Regex("^#+\\s*"), "").replace(Regex("^\\s*[-*] "), "•  ")
        .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
}

/** A made-up version for the demo mode, one step higher than the installed one. */
private fun demoPackage(installed: String): ByteArray {
    val parts = installed.split('.').mapNotNull { it.toIntOrNull() }
    val next = "${parts.getOrElse(0) { 2 }}.${parts.getOrElse(1) { 0 } + 1}.0"
    return FirmwarePackage.build(Random(1).nextBytes(1_200_000), DemoDevice.HARDWARE, next)
}

private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(1 shl 16)
    while (out.size() <= limit) {
        val n = read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
