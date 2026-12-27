package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.logic.PollResult
import io.github.antik21.arrivals.sample.logic.Poller
import io.github.antik21.arrivals.sample.logic.nextPoll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PollerTest {
    private fun seconds(value: Long) = Duration.ofSeconds(value)

    @Test
    fun thePaceGrowsAfterFailuresAndObeysTheNode() {
        val ok = PollResult(failed = false, orders = 1)
        assertEquals(seconds(4), nextPoll(ok, 0))
        assertEquals(seconds(8), nextPoll(ok, 1))
        assertEquals(seconds(60), nextPoll(ok, 40))
        assertEquals(seconds(90), nextPoll(ok.copy(retryAfter = seconds(90)), 1))
        assertEquals(Duration.ofMillis(40_400), nextPoll(PollResult(failed = false, orders = 100), 0))
    }

    @Test
    fun pollsOnlyWhileHeldAndAtOnceWhenAsked() =
        runTest {
            var polls = 0
            var resumed = 0
            val poller =
                Poller(backgroundScope, resumed = { resumed++ }) {
                    polls++
                    PollResult(failed = true, orders = 1)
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
                Poller(backgroundScope) {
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
}
