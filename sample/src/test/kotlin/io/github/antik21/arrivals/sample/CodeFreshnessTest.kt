package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.PollResult
import io.github.antik21.arrivals.sample.logic.nextPoll
import io.github.antik21.arrivals.sample.logic.spread
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.present.requestUi
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.runBlocking
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TEN_MINUTES: Duration = Duration.ofMinutes(10)

/** How long a code stays on screen: by the age of its answer, whatever the phone's clock is set to. */
class CodeFreshnessTest {
    private val shop = Shop()
    private val clock = TestClock()
    private var takes: Duration = Duration.ZERO
    private var silent = emptySet<String>()
    private var limited = false
    private var beforeAnswer: () -> Unit = {}
    private var ids = 0
    private val board =
        Board(
            orders = shop,
            notices = shop,
            refunds = NoRefunds,
            known = { shop.known() },
            scan = { orders ->
                clock.advance(takes)
                beforeAnswer()
                val failures =
                    when {
                        limited -> listOf(RpcException.RateLimited(null))
                        silent.isNotEmpty() -> listOf(RpcException.Unreachable("down"))
                        else -> emptyList()
                    }
                ScanReport(emptyList(), orders.map { it.id }.toSet() - silent, emptyList(), silent.isEmpty(), failures)
            },
            factory = OrderFactory(clock),
            time = clock,
            uptime = clock,
            newId = { "o${++ids}" },
        )

    private suspend fun create() = board.create(WALLET, Token.DEVNET_USDC, "10", null)

    private fun request(id: String = "o1"): RequestUi {
        val ledger = (board.state.value as BoardState.Ready).ledger
        return ledger
            .views(clock.instant(), clock.elapsed())
            .first { it.order.id == id }
            .requestUi(clock.instant(), NfcUi.Ready)
    }

    private fun setClockBack(by: Duration) {
        clock.instant -= by
    }

    @Test
    fun aClockSetBackDoesNotBringBackAnOldCode() =
        runBlocking<Unit> {
            create()
            board.poll()
            clock.advance(TEN_MINUTES.plusSeconds(5))
            setClockBack(TEN_MINUTES)

            board.resumed()

            assertNull(request().offeredCode)
            assertEquals(CheckUi.Rechecking, request().check)
        }

    @Test
    fun aClockSetBackDoesNotKeepARequestThatWasNeverChecked() =
        runBlocking<Unit> {
            create()
            clock.advance(TEN_MINUTES)
            setClockBack(TEN_MINUTES)

            assertNull(request().offeredCode)
        }

    @Test
    fun aClockSetForwardDoesNotAgeAnAnswer() =
        runBlocking<Unit> {
            create()
            board.poll()
            clock.instant += Duration.ofMinutes(2)

            assertNotNull(request().offeredCode)
        }

    @Test
    fun comingBackSaysWhetherAnythingWentStale() =
        runBlocking<Unit> {
            create()
            board.poll()
            assertEquals(false, board.resumed())
            clock.advance(TEN_MINUTES)
            assertTrue(board.resumed())
        }

    /** The worst age of the healthy order's answer is just before the next one arrives. */
    @Test
    fun oneDeadOrderDoesNotHideTheOthers() =
        runBlocking<Unit> {
            repeat(2) { create() }
            takes = Duration.ofSeconds(20)
            silent = setOf("o2")
            var failures = 0
            var round = 0
            val hidden = mutableListOf<Int>()
            beforeAnswer = { if (round > 0 && request().offeredCode == null) hidden += round }
            while (round < 8) {
                val result = board.poll()
                failures = if (result.backOff) failures + 1 else 0
                clock.advance(nextPoll(result, failures))
                if (request().offeredCode == null) hidden += round
                round++
            }

            assertEquals(emptyList(), hidden)
            assertNull(request("o2").offeredCode, "the one nobody answers for is still hidden")
        }

    /** With many orders the pauses are long, and a share of them would outgrow what the limit allows for. */
    @Test
    fun theLongestSpreadNeverHidesAHealthyCode() =
        runBlocking<Unit> {
            repeat(300) { create() }
            takes = Duration.ofSeconds(30)
            board.poll()
            var hidden = 0
            beforeAnswer = { if (request().offeredCode == null) hidden++ }
            repeat(3) {
                clock.advance(spread(nextPoll(PollResult(backOff = false, orders = 300), 0), 1.0))
                board.poll()
            }

            assertEquals(0, hidden)
        }

    @Test
    fun aRoundThatBringsNothingBacksOff() =
        runBlocking<Unit> {
            repeat(2) { create() }
            silent = setOf("o1", "o2")
            assertTrue(board.poll().backOff)
            silent = setOf("o2")
            assertEquals(false, board.poll().backOff)
            limited = true
            assertTrue(board.poll().backOff)
        }

    @Test
    fun aRateLimitedRoundDoesNotStretchTheLimit() =
        runBlocking<Unit> {
            repeat(2) { create() }
            takes = Duration.ofSeconds(20)
            limited = true
            silent = setOf("o2")
            board.poll()

            clock.advance(Duration.ofSeconds(11))

            assertNull(request().offeredCode)
        }
}
