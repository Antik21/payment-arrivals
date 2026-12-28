package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.logic.NetworkStatus
import io.github.antik21.arrivals.sample.logic.NodeFailure
import io.github.antik21.arrivals.sample.logic.PollResult
import io.github.antik21.arrivals.sample.logic.Poller
import io.github.antik21.arrivals.sample.logic.returns
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.time.Duration
import kotlin.test.assertEquals

/** As the system does: how things stand is told at once on subscription, changes follow. */
internal class FakeNetwork : NetworkStatus {
    private val words = MutableSharedFlow<Boolean>(1, 64, BufferOverflow.DROP_OLDEST).apply { tryEmit(true) }

    override fun changes() = words

    val listeners get() = words.subscriptionCount.value

    fun lost() = words.tryEmit(false)

    fun back() = words.tryEmit(true)
}

internal val SILENT = PollResult(backOff = true, orders = 1, failure = NodeFailure.Silent)
internal val REFUSED = PollResult(backOff = true, orders = 1, failure = NodeFailure.Refusing)

internal val LIMITED = REFUSED.copy(limited = true)

// What the node's client waits for an answer.
internal const val CALL_TIMEOUT = 10_000L

@OptIn(ExperimentalCoroutinesApi::class)
internal abstract class PollingFixture {
    protected val network = FakeNetwork()
    protected val rounds = mutableListOf<Long>()
    protected var result = SILENT
    protected var takes = 0L
    protected var asleep = 0L
    protected var stale = false
    protected var running = 0

    protected fun TestScope.poller() =
        Poller(
            backgroundScope,
            jitter = { 0.0 },
            resumed = { stale },
            returns = network.returns(),
            now = { Duration.ofMillis(testScheduler.currentTime + asleep) },
        ) {
            check(running++ == 0) { "a second round beside the first" }
            rounds += testScheduler.currentTime
            try {
                delay(takes)
            } finally {
                running--
            }
            result
        }

    protected fun TestScope.at(millis: Long) {
        advanceTimeBy(millis - testScheduler.currentTime)
        runCurrent()
    }

    // Rounds at 0, 8, 24, 56 and, the pause being a minute by then, at 116 s.
    protected fun TestScope.longPause(poller: Poller): AutoCloseable {
        val held = poller.acquire()
        at(116_000)
        assertEquals(listOf(0L, 8_000, 24_000, 56_000, 116_000), rounds)
        rounds.clear()
        return held
    }
}
