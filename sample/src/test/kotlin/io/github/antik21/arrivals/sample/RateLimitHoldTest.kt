package io.github.antik21.arrivals.sample

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What leaving the screens or turning the phone does not get round. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class RateLimitHoldTest : PollingFixture() {
    private fun TestScope.leave(held: AutoCloseable) {
        held.close()
        advanceTimeBy(4_000)
        runCurrent()
    }

    @Test
    fun leavingAndComingBackDoesNotGetAroundARateLimit() =
        runTest {
            result = LIMITED
            val poller = poller()

            repeat(120) {
                val held = poller.acquire()
                advanceTimeBy(1_000)
                leave(held)
            }

            // Rounds at 0, 8, 24, 56 and then a minute apart, as for a screen that stays.
            assertTrue(rounds.size <= 13, "$rounds")
        }

    @Test
    fun whatTheNodeAskedToWaitOutlivesAStop() =
        runTest {
            result = LIMITED.copy(retryAfter = Duration.ofSeconds(90))
            val poller = poller()
            leave(poller.acquire())

            val held = poller.acquire()
            at(89_999)
            assertEquals(listOf(0L), rounds)
            at(90_000)

            assertEquals(listOf(0L, 90_000), rounds)
            held.close()
        }

    @Test
    fun checkAgainOverridesARateLimitAfterAStop() =
        runTest {
            result = LIMITED.copy(retryAfter = Duration.ofSeconds(90))
            val poller = poller()
            leave(poller.acquire())
            val held = poller.acquire()
            at(10_000)

            poller.checkNow()
            runCurrent()

            assertEquals(listOf(0L, 10_000), rounds)
            held.close()
        }

    @Test
    fun withoutARateLimitComingBackChecksAtOnceAndKeepsTheBackOff() =
        runTest {
            val poller = poller()
            leave(longPause(poller))
            rounds.clear()

            val held = poller.acquire()
            at(120_000 + 59_999)
            assertEquals(listOf(120_000L), rounds)
            at(180_000)

            assertEquals(listOf(120_000L, 180_000), rounds)
            held.close()
        }

    @Test
    fun aRotationDuringARoundDoesNotCutTheRateLimitedPauseAfterIt() =
        runTest {
            result = LIMITED
            takes = CALL_TIMEOUT
            val poller = poller()
            val first = poller.acquire()
            at(2_000)
            stale = true

            first.close()
            val second = poller.acquire()
            at(17_999)
            assertEquals(listOf(0L), rounds)
            at(18_000)

            assertEquals(listOf(0L, 18_000), rounds)
            second.close()
        }

    @Test
    fun aRotationDoesNotCutARateLimitedPauseUnderWay() =
        runTest {
            result = LIMITED
            val poller = poller()
            val first = longPause(poller)
            at(126_000)
            stale = true

            first.close()
            val second = poller.acquire()
            at(175_999)
            assertTrue(rounds.isEmpty(), "$rounds")
            at(176_000)

            assertEquals(listOf(176_000L), rounds)
            second.close()
        }
}
