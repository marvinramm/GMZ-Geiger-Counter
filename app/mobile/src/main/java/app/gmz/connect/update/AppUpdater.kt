// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Downloads a new version of the app and hands it to Android's installer. The APK must match the published SHA-256
 * and be signed with the same key as the installed app.
 */
class AppUpdater(private val context: Context, private val scope: CoroutineScope, private val source: ReleaseSource) {
    enum class Problem { DOWNLOAD, CHECKSUM, OTHER_APP, SIGNATURE }

    sealed interface State {
        data object Idle : State
        data class Downloading(val version: String, val progress: Float) : State
        data class Ready(val version: String, val apk: File) : State
        data class Failed(val problem: Problem) : State
    }

    private class Rejected(val problem: Problem) : Exception()

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun start(release: Release) {
        if (job?.isActive == true) return
        _state.value = State.Downloading(release.version, 0f)
        job = scope.launch {
            _state.value = try {
                State.Ready(release.version, load(release))
            } catch (e: Rejected) {
                State.Failed(e.problem)
            } catch (_: IOException) {
                State.Failed(Problem.DOWNLOAD)
            }
            (_state.value as? State.Ready)?.let { install(it.apk) }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = State.Idle
    }

    private suspend fun load(release: Release): File {
        val name = Releases.apkName(release.version)
        val asset = release.asset(name) ?: throw Rejected(Problem.DOWNLOAD)
        val sums = release.asset(Releases.SUMS) ?: throw Rejected(Problem.CHECKSUM)
        val expected = Releases.checksum(source.text(sums.url), name) ?: throw Rejected(Problem.CHECKSUM)
        val target = withContext(Dispatchers.IO) {
            File(context.cacheDir, FOLDER).run {
                deleteRecursively()
                mkdirs()
                File(this, name)
            }
        }
        val actual = source.download(asset.url, target, asset.size) { _state.value = State.Downloading(release.version, it) }
        if (actual != expected) {
            target.delete()
            throw Rejected(Problem.CHECKSUM)
        }
        withContext(Dispatchers.IO) { verify(target) }
        return target
    }

    private fun verify(apk: File) {
        val archive = context.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        val problem = when {
            archive == null || archive.packageName != context.packageName -> Problem.OTHER_APP
            certificates(archive).let { it.isEmpty() || it.intersect(certificates(installed())).isEmpty() } -> Problem.SIGNATURE
            else -> return
        }
        apk.delete()
        throw Rejected(problem)
    }

    private fun installed(): PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
    } else {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    }

    private fun certificates(info: PackageInfo): Set<String> {
        val signing = info.signingInfo ?: return emptySet()
        val signatures = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        return signatures.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }.toSet()
    }

    /** If the app may not install others yet, Android's page for that opens first. "Install" continues afterwards. */
    fun install(apk: File) {
        val intent = if (context.packageManager.canRequestPackageInstalls()) {
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(FileProvider.getUriForFile(context, context.packageName + ".files", apk), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private companion object {
        const val FOLDER = "updates"
    }
}
