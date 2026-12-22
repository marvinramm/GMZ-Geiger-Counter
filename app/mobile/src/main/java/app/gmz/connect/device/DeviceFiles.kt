// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.device

import app.gmz.connect.protocol.DeviceException
import app.gmz.connect.protocol.LogFile
import app.gmz.connect.protocol.objects
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Log files on the SD card of the device. */
class DeviceFiles(private val device: DeviceRepository) {
    enum class Failure { CARD, CONNECTION }

    data class State(val loading: Boolean = false, val files: List<LogFile>? = null, val failure: Failure? = null)

    /** An opened log. [text] grows while it is being read. */
    data class Open(val file: LogFile, val text: String = "", val position: Long = 0, val failed: Boolean = false) {
        val complete get() = position >= file.size
        val progress get() = if (file.size == 0L) 1f else (position.toFloat() / file.size).coerceIn(0f, 1f)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _open = MutableStateFlow<Open?>(null)
    val open: StateFlow<Open?> = _open.asStateFlow()
    private var reading: Job? = null

    fun load() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, failure = null) }
        device.scope.launch {
            val session = device.session.value
            _state.value = try {
                if (session == null) throw LinkException(LinkProblem.LOST)
                val all = mutableListOf<LogFile>()
                do {
                    val page = session.request("files", timeout = 10_000) { put("skip", all.size) }
                    val files = page.optJSONArray("files").objects().map { LogFile(it.optString("name"), it.optLong("size")) }
                    all += files
                } while (page.optBoolean("more") && files.isNotEmpty() && all.size < MAX_FILES)
                State(files = all.sortedByDescending { it.name })
            } catch (_: DeviceException) {
                State(failure = Failure.CARD)
            } catch (_: LinkException) {
                State(files = _state.value.files, failure = Failure.CONNECTION)
            }
        }
    }

    fun open(file: LogFile) {
        reading?.cancel()
        _open.value = Open(file)
        reading = device.scope.launch {
            val text = StringBuilder()
            var position = 0L
            var size = file.size
            val done = device.perform { session ->
                do {
                    val part = session.request("file", timeout = 10_000) { put("name", file.name).put("pos", position) }
                    val next = part.optLong("next")
                    size = part.optLong("size", size)
                    text.append(part.optString("text"))
                    if (next <= position) break
                    position = next
                    _open.value = Open(file.copy(size = size), text.toString(), position)
                } while (position < size)
            }
            _open.update { if (done == null) it?.copy(failed = true) else Open(file.copy(size = size), text.toString(), size) }
        }
    }

    fun close() {
        reading?.cancel()
        _open.value = null
    }

    fun delete(file: LogFile) = device.scope.launch {
        device.perform { it.request("file.delete") { put("name", file.name) } } ?: return@launch
        _state.update { s -> s.copy(files = s.files?.filter { it.name != file.name }) }
        device.notify(Notice.FileDeleted)
    }

    fun clear() {
        close()
        _state.value = State()
    }

    private companion object {
        const val MAX_FILES = 1000
    }
}
