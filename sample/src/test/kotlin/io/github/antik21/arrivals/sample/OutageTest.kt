package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.logic.Faults
import io.github.antik21.arrivals.sample.logic.NetworkStatus
import io.github.antik21.arrivals.sample.logic.NodeFailure
import io.github.antik21.arrivals.sample.logic.PollResult
import io.github.antik21.arrivals.sample.logic.Poller
import io.github.antik21.arrivals.sample.logic.nextPoll
import io.github.antik21.arrivals.sample.logic.returns
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
internal class OutageTest : PollingFixture() {
    @Test
    fun aReturnedNetworkCutsThePauseUnderWay() =
        runTest {
            val held = longPause(poller())
            at(126_000)
            network.lost()
            at(130_000)
            assertTrue(rounds.isEmpty())

            network.back()
            runCurrent()

            assertEquals(listOf(130_000L), rounds)
            held.close()
        }

    @Test
    fun howThingsStandAtSubscriptionIsNotAReturn() =
        runTest {
            val held = longPause(poller())

            at(175_000)

            assertTrue(rounds.isEmpty(), "$rounds")
            held.close()
        }

    @Test
    fun aReturnRightAfterARoundWaitsForTheLeastPause() =
        runTest {
            val held = longPause(poller())
            at(117_000)

            network.lost()
            network.back()
            at(119_999)
            assertTrue(rounds.isEmpty())
            at(120_000)

            assertEquals(listOf(120_000L), rounds)
            held.close()
        }

    @Test
    fun aReturnDuringARoundCutsOnlyThePauseAfterIt() =
        runTest {
            takes = CALL_TIMEOUT
            val held = poller().acquire()
            at(2_000)

            network.lost()
            network.back()
            at(13_999)
            assertEquals(listOf(0L), rounds)
            at(14_000)

            assertEquals(listOf(0L, 14_000), rounds)
            held.close()
        }

    @Test
    fun aRoundStartedAfterTheReturnCoversIt() =
        runTest {
            takes = CALL_TIMEOUT
            val poller = poller()
            val held = poller.acquire()
            at(2_000)
            network.lost()
            network.back()
            poller.checkNow()
            // The new round runs from 2 to 12 s and is followed by its own pause of 8 s.
            at(19_999)
            assertEquals(listOf(0L, 2_000), rounds)
            held.close()
        }

    @Test
    fun aNetworkThatCannotBeWatchedDoesNotStopTheChecks() =
        runTest {
            val broken = NetworkStatus { flow { error("too many callbacks") } }
            Faults.sink = {}
            var polls = 0
            val poller =
                Poller(backgroundScope, jitter = { 0.0 }, returns = broken.returns()) {
                    polls++
                    PollResult(backOff = false, orders = 1)
                }

            val held = poller.acquire()
            advanceTimeBy(8_001)

            assertEquals(3, polls)
            held.close()
        }

    @Test
    fun aNetworkThatFlapsAsksNoMoreOftenThanTheLeastPause() =
        runTest {
            val held = poller().acquire()

            repeat(600) {
                network.lost()
                network.back()
                advanceTimeBy(100)
            }

            assertTrue(rounds.size in 14..16, "${rounds.size} rounds in a minute")
            held.close()
        }

    @Test
    fun aReturnNeverStartsChecksThatNoScreenWants() =
        runTest {
            val poller = poller()
            network.back()
            at(60_000)
            assertTrue(rounds.isEmpty())
            poller.acquire().close()
            at(70_000)
            rounds.clear()
            assertEquals(0, network.listeners)

            network.back()
            at(200_000)

            assertTrue(rounds.isEmpty(), "$rounds")
        }

    @Test
    fun aRefusingNodeKeepsItsPauseWhateverTheNetworkDoes() =
        runTest {
            result = REFUSED
            val held = longPause(poller())
            at(126_000)

            network.lost()
            network.back()
            at(175_999)
            assertTrue(rounds.isEmpty(), "$rounds")
            at(176_000)

            assertEquals(listOf(176_000L), rounds)
            held.close()
        }

    @Test
    fun whatTheNodeAskedToWaitIsWaited() =
        runTest {
            result = REFUSED.copy(retryAfter = Duration.ofSeconds(90))
            val held = poller().acquire()
            at(10_000)

            network.lost()
            network.back()
            at(89_999)
            assertEquals(listOf(0L), rounds)
            at(90_000)

            assertEquals(listOf(0L, 90_000), rounds)
            held.close()
        }

    // Longer than the grace time: the polling stops.

    @Test
    fun aRotationDoesNotGetAroundTheLeastPause() =
        runTest {
            val poller = poller()
            val first = poller.acquire()
            at(1_000)
            stale = true

            first.close()
            val second = poller.acquire()
            at(3_999)
            assertEquals(listOf(0L), rounds)
            at(4_000)

            assertEquals(listOf(0L, 4_000), rounds)
            second.close()
        }

    @Test
    fun aSilentNodeIsAskedAtLeastEveryTwentySecondsWhileARequestWaits() =
        runTest {
            val held = poller().acquire(awaiting = true)

            at(104_000)

            assertEquals(listOf(0L, 8_000, 24_000, 44_000, 64_000, 84_000, 104_000), rounds)
            held.close()
        }

    @Test
    fun opensARequestDuringALongPauseAndItIsCutToTheShorterOne() =
        runTest {
            val poller = poller()
            val history = longPause(poller)
            at(140_000)

            val request = poller.acquire(awaiting = true)
            runCurrent()

            // 24 seconds into the pause, more than the 20 that a waiting request allows.
            assertEquals(listOf(140_000L), rounds)
            request.close()
            history.close()
        }

    @Test
    fun onlySilenceIsAskedAboutSooner() {
        assertEquals(Duration.ofSeconds(20), nextPoll(SILENT, 9, awaited = true))
        assertEquals(Duration.ofSeconds(60), nextPoll(SILENT, 9))
        assertEquals(Duration.ofSeconds(60), nextPoll(REFUSED, 9, awaited = true))
        assertEquals(Duration.ofSeconds(60), nextPoll(SILENT.copy(failure = NodeFailure.Other), 9, awaited = true))
        // With many orders the pace itself is longer than the cap, and stays.
        assertEquals(Duration.ofSeconds(40), nextPoll(SILENT.copy(orders = 99), 9, awaited = true))
    }

    private fun TestScope.roundsInTenMinutes(
        answer: PollResult,
        roundTakes: Long,
        awaiting: Boolean,
    ): Int {
        result = answer
        takes = roundTakes
        rounds.clear()
        val held = poller().acquire(awaiting)
        advanceTimeBy(600_000)
        held.close()
        return rounds.size
    }

    @Test
    fun theRoundsOfTenMinutes() =
        runTest { assertEquals(21, roundsInTenMinutes(SILENT, CALL_TIMEOUT, awaiting = true)) }

    @Test
    fun theRoundsOfTenMinutesWithNoRequestOpen() =
        runTest { assertEquals(11, roundsInTenMinutes(SILENT, CALL_TIMEOUT, awaiting = false)) }

    @Test
    fun theRoundsOfTenMinutesAgainstARefusingNode() =
        runTest { assertEquals(13, roundsInTenMinutes(REFUSED, 0, awaiting = true)) }
}
