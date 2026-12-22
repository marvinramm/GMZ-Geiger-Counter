// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.ui.AppRoot
import app.gmz.connect.ui.GmzTheme
import app.gmz.connect.ui.Route
import app.gmz.connect.util.Language

class MainActivity : ComponentActivity() {
    private var requested by mutableStateOf<Route?>(null)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as GmzApp).graph
        if (savedInstanceState == null) {
            read(intent)
            graph.device.restore()
            graph.updates.checkAtStart(graph::announceUpdates)
        }
        setContent {
            val app by graph.prefs.app.collectAsStateWithLifecycle()
            GmzTheme(app.dynamicColor) { AppRoot(graph, requested = requested, onRequestDone = { requested = null }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    /** Notifications about updates lead to the right page. */
    private fun read(intent: Intent) {
        requested = when (intent.getStringExtra(EXTRA_ROUTE)) {
            "firmware" -> Route.FIRMWARE
            "app-update" -> Route.APP
            else -> null
        }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}
