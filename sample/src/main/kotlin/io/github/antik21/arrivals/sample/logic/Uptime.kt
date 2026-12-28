package io.github.antik21.arrivals.sample.logic

import java.time.Duration

/** Time since the phone started, sleep included. Nobody can set it, so ages of answers are measured with it. */
fun interface Uptime {
    fun elapsed(): Duration
}
