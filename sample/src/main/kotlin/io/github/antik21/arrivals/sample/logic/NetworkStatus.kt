package io.github.antik21.arrivals.sample.logic

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** Whether the phone has a network that reaches the internet. */
fun interface NetworkStatus {
    /** How things stand, at once, then true for each network that starts to work and false when none does. */
    fun changes(): Flow<Boolean>
}

// The first word is how things stand, not a return: the system says "connected" to whoever subscribes.
fun NetworkStatus.returns(): Flow<Unit> = changes().drop(1).filter { it }.map { }
