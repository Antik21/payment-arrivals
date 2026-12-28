package io.github.antik21.arrivals.sample.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList

private val BackStackSaver =
    listSaver<SnapshotStateList<Route>, String>(
        save = { stack -> stack.map { it.encode() } },
        restore = { saved -> saved.mapNotNull(::decodeRoute).ifEmpty { listOf(Route.Setup) }.toMutableStateList() },
    )

@Composable
fun rememberBackStack(start: Route): SnapshotStateList<Route> =
    rememberSaveable(saver = BackStackSaver) { listOf(start).toMutableStateList() }

/** The root stays: leaving it is the system's job, with its own back animation. */
fun MutableList<Route>.pop() {
    if (size > 1) removeAt(lastIndex)
}

/** A second tap during a transition must not stack the same screen twice. */
fun MutableList<Route>.push(route: Route) {
    if (lastOrNull() != route) add(route)
}

fun MutableList<Route>.resetTo(route: Route) {
    add(route)
    while (size > 1) removeAt(0)
}

/** Returns to [route] where it is already below, so that two screens of one order do not pile up. */
fun MutableList<Route>.open(route: Route) {
    val at = indexOf(route)
    if (at < 0) {
        add(route)
    } else {
        while (size > at + 1) removeAt(lastIndex)
    }
}
