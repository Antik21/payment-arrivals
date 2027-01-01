package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.present.requestUi
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.runBlocking
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** An answer is as old as the round that got it, not as the moment the round ended. */
class BoardStaleTest {
    private val shop = Shop()
    private val clock = TestClock()
    private var takes: Duration = Duration.ZERO
    private var silent = emptySet<String>()
    private var ids = 0
    private val board =
        Board(
            orders = shop,
            notices = shop,
            refunds = NoRefunds,
            known = { shop.known() },
            scan = { orders ->
                clock.advance(takes)
                val down = silent.takeIf { it.isNotEmpty() }?.let { listOf(RpcException.Unreachable("down")) }
                ScanReport(
                    emptyList(),
                    orders.map { it.id }.toSet() - silent,
                    emptyList(),
                    silent.isEmpty(),
                    down.orEmpty(),
                )
            },
            factory = OrderFactory(clock),
            time = clock,
            uptime = clock,
            newId = { "o${++ids}" },
        )

    private suspend fun twoOrders() {
        repeat(2) { board.create(WALLET, Token.DEVNET_USDC, "10", null) }
    }

    private fun request(id: String = "o1"): RequestUi {
        val ledger = (board.state.value as BoardState.Ready).ledger
        return ledger
            .views(clock.instant(), clock.elapsed())
            .first { it.order.id == id }
            .requestUi(clock.instant(), NfcUi.Ready)
    }

    private suspend fun round(
        seconds: Long,
        silent: Set<String> = emptySet(),
    ) {
        takes = Duration.ofSeconds(seconds)
        this.silent = silent
        board.poll()
    }

    @Test
    fun anAnswerFromBeforeTheNodeWentSilentIsNotFreshWhenTheRoundEnds() =
        runBlocking<Unit> {
            twoOrders()
            round(0)
            clock.advance(Duration.ofSeconds(4))

            // Longer than any limit, so that only the start of the round makes the answer too old.
            round(90, silent = setOf("o2"))

            assertEquals(CheckUi.Failed, request().check)
            assertEquals(OrderStatusUi.Unknown, request().shownStatus)
            assertNull(request().offeredCode)
        }

    @Test
    fun aRoundWithAFailureDoesNotKeepTheStretchedLimit() =
        runBlocking<Unit> {
            twoOrders()
            round(20)
            clock.advance(Duration.ofSeconds(4))
            round(1, silent = setOf("o1", "o2"))
            assertNotNull(request().offeredCode)

            clock.advance(Duration.ofSeconds(10))

            assertNull(request().offeredCode)
        }

    @Test
    fun aHealthySlowNodeKeepsTheCodeThroughTheNextRound() =
        runBlocking<Unit> {
            twoOrders()
            round(25)
            clock.advance(Duration.ofSeconds(4 + 25 + 15))

            assertNotNull(request().offeredCode)
            assertEquals(CheckUi.Current, request().check)
        }
}
