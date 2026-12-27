package io.github.antik21.arrivals.sample.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** How often an open refund is asked about: "did not land" can only be proven for about a minute. */
val REFUND_PACE: Duration = Duration.ofSeconds(4)

private val BASE: Duration = Duration.ofSeconds(4)
private val SLOWEST: Duration = Duration.ofSeconds(60)

// The public devnet node allows about four history reads a second.
private val PER_ORDER: Duration = Duration.ofMillis(400)
private const val MAX_DOUBLINGS = 4

fun nextPoll(
    result: PollResult,
    failures: Int,
): Duration {
    val pace = maxOf(BASE, PER_ORDER.multipliedBy(result.orders + 1L))
    val backedOff = minOf(pace.multipliedBy(1L shl minOf(failures, MAX_DOUBLINGS)), maxOf(SLOWEST, pace))
    return maxOf(backedOff, result.retryAfter ?: Duration.ZERO)
}

/**
 * Runs [poll] while at least one screen holds it. Not thread-safe: acquire, close and [checkNow] on one thread.
 */
class Poller(
    private val scope: CoroutineScope,
    private val resumed: () -> Unit = {},
    private val pace: (PollResult, Int) -> Duration = ::nextPoll,
    private val poll: suspend () -> PollResult,
) {
    private val nudge = Channel<Unit>(Channel.CONFLATED)
    private var holders = 0
    private var job: Job? = null

    fun acquire(): AutoCloseable {
        if (holders++ == 0) start()
        var closed = false
        return AutoCloseable {
            if (!closed) {
                closed = true
                if (--holders == 0) job?.cancel()
            }
        }
    }

    fun checkNow() {
        nudge.trySend(Unit)
    }

    private fun start() {
        nudge.tryReceive()
        resumed()
        job =
            scope.launch {
                var failures = 0
                while (isActive) {
                    val round = async { poll() }
                    val asked =
                        select {
                            nudge.onReceive { true }
                            round.onJoin { false }
                        }
                    // "Check again" does not wait for a round that hangs: it starts over.
                    if (asked) {
                        round.cancelAndJoin()
                        continue
                    }
                    val result = round.await()
                    failures = if (result.failed) failures + 1 else 0
                    withTimeoutOrNull(pace(result, failures).toMillis()) { nudge.receive() }
                }
            }
    }
}
