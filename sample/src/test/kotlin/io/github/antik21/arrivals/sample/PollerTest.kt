package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.logic.Faults
import io.github.antik21.arrivals.sample.logic.PollResult
import io.github.antik21.arrivals.sample.logic.Poller
import io.github.antik21.arrivals.sample.logic.nextPoll
import io.github.antik21.arrivals.sample.logic.spread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PollerTest {
    @AfterTest
    fun quiet() {
        Faults.sink = {}
    }

    private fun seconds(value: Long) = Duration.ofSeconds(value)

    @Test
    fun thePaceGrowsAfterFailuresAndObeysTheNode() {
        val ok = PollResult(backOff = false, orders = 1)
        assertEquals(seconds(4), nextPoll(ok, 0))
        assertEquals(seconds(8), nextPoll(ok, 1))
        assertEquals(seconds(60), nextPoll(ok, 40))
        assertEquals(seconds(90), nextPoll(ok.copy(retryAfter = seconds(90)), 1))
        assertEquals(Duration.ofMillis(40_400), nextPoll(PollResult(backOff = false, orders = 100), 0))
    }

    @Test
    fun pollsOnlyWhileHeldAndAtOnceWhenAsked() =
        runTest {
            var polls = 0
            var resumed = 0
            val poller =
                Poller(backgroundScope, jitter = { 0.0 }, resumed = {
                    resumed++
                    false
                }) {
                    polls++
                    PollResult(backOff = true, orders = 1)
                }
            runCurrent()
            assertEquals(0, polls)

            val first = poller.acquire()
            val second = poller.acquire()
            runCurrent()
            assertEquals(1, polls)
            assertEquals(1, resumed)
            advanceTimeBy(7_000)
            assertEquals(1, polls)
            poller.checkNow()
            runCurrent()
            assertEquals(2, polls)

            first.close()
            first.close()
            advanceTimeBy(16_001)
            assertEquals(3, polls)
            second.close()
            advanceTimeBy(600_000)
            assertEquals(3, polls)
        }

    @Test
    fun checkAgainDoesNotWaitForAPollThatHangs() =
        runTest {
            var started = 0
            var cancelled = 0
            val poller =
                Poller(backgroundScope, jitter = { 0.0 }) {
                    started++
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled++
                    }
                }
            val held = poller.acquire()
            runCurrent()

            poller.checkNow()
            runCurrent()

            assertEquals(2, started)
            assertEquals(1, cancelled)
            held.close()
        }

    @Test
    fun aScreenThatComesRightBackDoesNotRestartTheRound() =
        runTest {
            var started = 0
            var cancelled = 0
            var resumed = 0
            val poller =
                Poller(backgroundScope, jitter = { 0.0 }, resumed = {
                    resumed++
                    false
                }) {
                    started++
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled++
                    }
                }
            val first = poller.acquire()
            advanceTimeBy(29_000)
            // A rotation: the old screen lets go before the new one takes hold.
            first.close()
            advanceTimeBy(1_000)
            val second = poller.acquire()
            runCurrent()

            assertEquals(1, started)
            assertEquals(0, cancelled)
            // What went stale meanwhile is still marked for checking anew.
            assertEquals(2, resumed)

            second.close()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(1, cancelled)

            poller.acquire()
            runCurrent()
            assertEquals(2, started)
        }

    @Test
    fun whatWentStaleWhileTheGraceTimeStoodStillIsAskedAboutAtOnce() =
        runTest {
            var polls = 0
            var stale = false
            var asleep = 0L
            val now = { Duration.ofMillis(testScheduler.currentTime + asleep) }
            val poller =
                Poller(backgroundScope, jitter = { 0.0 }, resumed = { stale }, now = now) {
                    polls++
                    PollResult(backOff = true, orders = 1)
                }
            val first = poller.acquire()
            runCurrent()
            // A phone asleep counts down neither the grace time nor the pause, however long it lasts.
            first.close()
            asleep = 600_000
            stale = true
            val second = poller.acquire()
            runCurrent()
            assertEquals(2, polls)

            second.close()
            stale = false
            poller.acquire()
            runCurrent()
            assertEquals(2, polls)
        }

    @Test
    fun theSpreadOnlyLengthensAPauseAndByAtMostAQuarterOrFiveSeconds() {
        assertEquals(seconds(4), spread(seconds(4), 0.0))
        assertEquals(seconds(5), spread(seconds(4), 1.0))
        assertEquals(Duration.ofMillis(4_500), spread(seconds(4), 0.5))
        assertEquals(seconds(65), spread(seconds(60), 1.0))
        // What the node asked for is a floor, never cut.
        assertEquals(seconds(120), spread(seconds(120), 0.0))
        assertEquals(seconds(125), spread(seconds(120), 1.0))
    }

    @Test
    fun eachPauseIsDrawnAnew() =
        runTest {
            var polls = 0
            val draws = ArrayDeque(listOf(1.0, 0.0))
            val poller =
                Poller(backgroundScope, jitter = { draws.removeFirstOrNull() ?: 0.0 }) {
                    polls++
                    PollResult(backOff = false, orders = 1)
                }
            val held = poller.acquire()
            advanceTimeBy(4_999)
            assertEquals(1, polls)
            advanceTimeBy(2)
            assertEquals(2, polls)
            advanceTimeBy(4_000)
            assertEquals(3, polls)
            held.close()
        }

    @Test
    fun aPollThatThrowsIsAFailedRoundNotTheEndOfPolling() =
        runTest {
            val thrown =
                ArrayDeque<Throwable>(
                    listOf(IllegalStateException("closed"), ArithmeticException(), CancellationException("not ours")),
                )
            val reported = mutableListOf<Throwable>()
            Faults.sink = reported::add
            var polls = 0
            val poller =
                Poller(backgroundScope, jitter = { 0.0 }) {
                    polls++
                    thrown.removeFirstOrNull()?.let { throw it }
                    PollResult(backOff = false, orders = 1)
                }
            val held = poller.acquire()
            runCurrent()
            // Backed off after each: 8, 16 and 32 seconds.
            advanceTimeBy(7_999)
            assertEquals(1, polls)
            advanceTimeBy(2)
            assertEquals(2, polls)
            advanceTimeBy(16_000)
            assertEquals(3, polls)
            advanceTimeBy(32_000)
            assertEquals(4, polls)
            assertEquals(3, reported.size)
            held.close()
        }
}
