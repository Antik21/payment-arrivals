package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.TimeSource
import java.time.Duration
import java.time.Instant

/** Spares the shared public node: often while something about a refund may still be new, rarely afterwards. */
class Pace(
    private val time: TimeSource,
    private val freshFor: Duration,
    private val fresh: Duration,
    private val late: Duration,
) {
    private val ran = mutableMapOf<String, Instant>()

    fun due(
        key: String,
        since: Instant,
    ): Boolean {
        val last = ran[key] ?: return true
        val now = time.now()
        val pace = if (Duration.between(since, now) < freshFor) fresh else late
        return Duration.between(last, now) >= pace
    }

    fun ran(key: String) {
        ran[key] = time.now()
    }
}
