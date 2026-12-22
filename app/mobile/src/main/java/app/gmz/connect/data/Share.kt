// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File

/** Hands texts and files to other apps. */
object Share {
    fun text(context: Context, text: String) = send(context, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))

    /** The file must be in one of the folders of res/xml/file_paths.xml. */
    fun file(context: Context, file: File, type: String = "text/csv") {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        send(context, Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Writes a temporary file and shares it. The byte order mark lets spreadsheets recognise UTF-8. */
    fun content(context: Context, name: String, content: String, type: String = "text/csv") {
        val folder = File(context.cacheDir, "shared").apply {
            deleteRecursively()
            mkdirs()
        }
        val file = File(folder, name.replace('/', '_'))
        file.writeText(if (type == "text/csv") "\uFEFF$content" else content)
        file(context, file, type)
    }

    fun open(context: Context, url: String) = start(context, Intent(Intent.ACTION_VIEW, url.toUri()))

    private fun send(context: Context, intent: Intent) = start(context, Intent.createChooser(intent, null))

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) { // e.g. no browser
        }
    }
}
