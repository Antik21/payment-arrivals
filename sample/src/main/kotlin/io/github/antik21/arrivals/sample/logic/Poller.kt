package io.github.antik21.arrivals.sample.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.random.Random

/** How often an open refund is asked about: "did not land" can only be proven for about a minute. */
val REFUND_PACE: Duration = Duration.ofSeconds(4)

private val BASE: Duration = Duration.ofSeconds(4)
private val SLOWEST: Duration = Duration.ofSeconds(60)

// While a request waits for its payment: asking a silent node costs a timeout and one light request.
private val SLOWEST_AWAITED_SILENT: Duration = Duration.ofSeconds(20)

// The public devnet node allows about four history reads a second.
private val PER_ORDER: Duration = Duration.ofMillis(400)
private const val MAX_DOUBLINGS = 4

// Longer than a configuration change takes, too short to matter in the background.
private val STOP_GRACE: Duration = Duration.ofSeconds(3)

fun nextPoll(
    result: PollResult,
    failures: Int,
    awaited: Boolean = false,
): Duration {
    val pace = maxOf(BASE, PER_ORDER.multipliedBy(result.orders + 1L))
    val slowest = if (awaited && result.failure == NodeFailure.Silent) SLOWEST_AWAITED_SILENT else SLOWEST
    val backedOff = minOf(pace.multipliedBy(1L shl minOf(failures, MAX_DOUBLINGS)), maxOf(slowest, pace))
    return maxOf(backedOff, result.retryAfter ?: Duration.ZERO)
}

// Devices that started together must not keep asking a node together. Only ever longer: floors stay floors.
private val SPREAD_MOST: Duration = Duration.ofSeconds(5)
private const val SPREAD_SHARE = 4L

/** [pause] made longer by [draw], a number from 0 to 1, of a quarter of it, and by five seconds at most. */
fun spread(
    pause: Duration,
    draw: Double,
): Duration {
    val most = minOf(pause.dividedBy(SPREAD_SHARE), SPREAD_MOST)
    return pause.plusMillis((most.toMillis() * draw).toLong())
}

/** Runs while the app is on screen. Whatever fails leaves the refund open, and the next round asks again. */
fun refundWatch(
    scope: CoroutineScope,
    resolve: suspend () -> Unit,
) = Poller(scope, pace = { _, _, _ -> REFUND_PACE }) {
    resolve()
    PollResult(backOff = false)
}

/**
 * Runs [poll] while at least one screen holds it, and [STOP_GRACE] longer: a rotation does not cut a round.
 * Not thread-safe: acquire, close and [checkNow] on one thread.
 */
class Poller(
    private val scope: CoroutineScope,
    private val resumed: () -> Boolean = { false },
    private val pace: (PollResult, Int, Boolean) -> Duration = ::nextPoll,
    private val jitter: () -> Double = Random::nextDouble,
    private val returns: Flow<Unit> = emptyFlow(),
    private val now: () -> Duration = { Duration.ofNanos(System.nanoTime()) },
    private val poll: suspend () -> PollResult,
) {
    private val nudge = Channel<Unit>(Channel.CONFLATED)
    private val hurry = Channel<Unit>(Channel.CONFLATED)
    private val back = Channel<Unit>(Channel.CONFLATED)
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private var holders = 0
    private var awaiting = 0

    // These two outlive a stop: leaving and coming back gets round neither a back-off nor a rate limit.
    private var failures = 0
    private var notBefore: Duration? = null
    private var job: Job? = null
    private var stopping: Job? = null

    /** True while a screen waits for a payment. */
    val awaited get() = awaiting > 0

    fun acquire(awaiting: Boolean = false): AutoCloseable {
        if (awaiting && this.awaiting++ == 0) changed.trySend(Unit)
        if (holders++ == 0) begin()
        var closed = false
        return AutoCloseable {
            if (!closed) {
                closed = true
                if (awaiting) this.awaiting--
                if (--holders == 0) stopLater()
            }
        }
    }

    fun checkNow() {
        nudge.trySend(Unit)
    }

    private fun begin() {
        val running = stopping?.isActive == true
        stopping?.cancel()
        if (!running) {
            start()
        } else if (resumed()) {
            // A sleeping phone counts down neither the grace time nor the pause. A round under way is not cut.
            hurry.trySend(Unit)
        }
    }

    private fun stopLater() {
        stopping =
            scope.launch {
                delay(STOP_GRACE.toMillis())
                job?.cancel()
            }
    }

    private fun start() {
        job?.cancel()
        nudge.tryReceive()
        hurry.tryReceive()
        resumed()
        job =
            scope.launch {
                // Listens only while polling: a return of the network shortens a pause, it starts nothing.
                launch { answerOrNull { returns.collect { back.trySend(Unit) } } }
                waitOut()
                while (isActive) {
                    // What came back before this round began is covered by it.
                    back.tryReceive()
                    // Whatever a round throws, the next one still runs: only the pause grows.
                    val round = async { answerOrNull { poll() } ?: PollResult(backOff = true) }
                    val asked =
                        select {
                            nudge.onReceive { true }
                            round.onJoin { false }
                        }
                    // "Check again" does not wait for a round that hangs: it starts over.
                    if (asked) {
                        notBefore = null
                        round.cancelAndJoin()
                        continue
                    }
                    val result = round.await()
                    failures = if (result.backOff) failures + 1 else 0
                    pause(result)
                }
            }
    }

    // What is left of a rate limit that a stop interrupted.
    private suspend fun waitOut() {
        while (true) {
            val left = (notBefore ?: return) - now()
            if (left <= Duration.ZERO) return
            // Woken by the phone, it only counts again: its sleep is part of the wait.
            val asked =
                withTimeoutOrNull(left.toMillis()) {
                    select<Boolean> {
                        nudge.onReceive { true }
                        hurry.onReceive { false }
                    }
                } ?: return
            if (asked) return
        }
    }

    // Cut short, it still lasts as long as after no failure. A rate limit is cut by "Check again" alone.
    private suspend fun pause(result: PollResult) {
        val ended = now()
        val draw = jitter()
        var early = false
        while (true) {
            val full = if (early) pace(result, 0, false) else pace(result, failures, awaited)
            val until = ended + spread(full, draw)
            notBefore = until.takeIf { result.limited }
            val left = until - now()
            if (left <= Duration.ZERO) return
            val woke =
                withTimeoutOrNull(left.toMillis()) {
                    select {
                        nudge.onReceive { Wake.Now }
                        hurry.onReceive { Wake.Early }
                        back.onReceive { Wake.Back }
                        changed.onReceive { Wake.Recount }
                    }
                }
            when (woke) {
                null -> {
                    return
                }

                Wake.Now -> {
                    notBefore = null
                    return
                }

                Wake.Early -> {
                    early = early || !result.limited
                }

                // A node that refused is left alone for as long as before, whatever the phone's network does.
                Wake.Back -> {
                    early = early || result.failure != NodeFailure.Refusing
                }

                // The loop counts the pause again.
                Wake.Recount -> {}
            }
        }
    }

    private enum class Wake { Now, Early, Back, Recount }
}
