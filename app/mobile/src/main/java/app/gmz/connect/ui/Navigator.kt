// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.ExperimentalTransitionApi
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class Route {
    CONNECT, LIVE, DOSE, MEASURE, DEVICE,
    COUNT, CALIBRATION, RECORDINGS, LOGS, LOG,
    SET_MEASURE, SET_ALARM, SET_DISPLAY, SET_GENERAL, WIFI, INFO, FIRMWARE,
    APP, LICENSES;

    val isTab get() = this in TABS

    companion object {
        val TABS = listOf(LIVE, DOSE, MEASURE, DEVICE)
    }
}

/** A simple back stack. The first entry is the start page. */
@Stable
class Navigator(start: List<Route>) {
    private val stack = mutableStateListOf<Route>().apply { addAll(start) }
    val current get() = stack.last()
    val previous get() = stack.getOrNull(stack.size - 2)
    val depth get() = stack.size

    fun open(route: Route) {
        if (route != current) stack.add(route)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Back from any tab leads to the first one, then out of the app. */
    fun select(tab: Route) {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (tab != stack[0]) stack.add(tab)
    }

    companion object {
        val Saver = listSaver<Navigator, String>(save = { n -> n.stack.map { it.name } }, restore = { Navigator(it.map(Route::valueOf)) })
    }
}

@Composable
fun rememberNavigator(vararg start: Route): Navigator = rememberSaveable(saver = Navigator.Saver) { Navigator(start.toList()) }

/** Shows the current page and lets the back gesture pull it aside. */
@OptIn(ExperimentalTransitionApi::class)
@Composable
fun NavigationHost(nav: Navigator, modifier: Modifier = Modifier, content: @Composable (Route) -> Unit) {
    val state = remember(nav) { SeekableTransitionState(nav.current) }
    val transition = rememberTransition(state, label = "pages")
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    // Read by the animation: the direction depends on which way the stack has changed
    val order = remember(nav) { mutableMapOf<Route, Int>() }
    order[nav.current] = nav.depth

    LaunchedEffect(nav.current) { if (state.currentState != nav.current || state.targetState != nav.current) state.animateTo(nav.current) }

    PredictiveBackHandler(enabled = nav.depth > 1) { events ->
        val before = nav.previous
        try {
            events.collect { event -> if (before != null) state.seekTo(event.progress.coerceIn(0f, 1f), before) }
            nav.back()
        } catch (e: CancellationException) {
            scope.launch { state.animateTo(nav.current) }
            throw e
        }
    }
    transition.AnimatedContent(modifier, transitionSpec = { spec(order) }) { route ->
        holder.SaveableStateProvider(route.name) { content(route) }
    }
}

private fun AnimatedContentTransitionScope<Route>.spec(order: Map<Route, Int>): ContentTransform {
    if (initialState.isTab && targetState.isTab) return fadeIn(tween(220, 60)) + scaleIn(tween(260), 0.98f) togetherWith fadeOut(tween(120))
    val forward = (order[targetState] ?: 0) > (order[initialState] ?: 0)
    val slide = tween<androidx.compose.ui.unit.IntOffset>(320)
    return if (forward) {
        slideInHorizontally(slide) { it / 5 } + fadeIn(tween(260)) togetherWith slideOutHorizontally(slide) { -it / 10 } + fadeOut(tween(200))
    } else {
        fadeIn(tween(260)) + slideInHorizontally(slide) { -it / 10 } togetherWith
            slideOutHorizontally(slide) { it / 5 } + fadeOut(tween(220)) + scaleOut(tween(320), 0.92f)
    }
}
