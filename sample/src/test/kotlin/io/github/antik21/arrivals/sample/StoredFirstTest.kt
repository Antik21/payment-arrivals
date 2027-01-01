package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.Check
import io.github.antik21.arrivals.sample.model.text
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class StoredFirstTest {
    private val clock = TestClock()

    @Test
    fun whatIsStoredIsShownBeforeAnyScanAndStillAsUnchecked() =
        runBlocking<Unit> {
            val shop = Shop()
            shop.add(order())
            val board =
                Board(
                    orders = shop,
                    notices = shop,
                    refunds = NoRefunds,
                    scan = { error("No scan before this") },
                    known = { ScanReport(listOf(transfer()), emptySet()) },
                    factory = OrderFactory(clock),
                    time = clock,
                    uptime = clock,
                    newId = { "o2" },
                )

            board.load()

            val view = (board.state.value as BoardState.Ready).ledger.views(clock.instant(), clock.elapsed()).single()
            assertEquals(Check.Rechecking, view.check)
            assertEquals(OrderStatus.Paid::class, view.status::class)
        }

    @Test
    fun everyRefusalOfTheLibraryHasItsOwnWords() {
        val words = RefundException.Reason.entries.map { it.text() }

        assertEquals(words.size, words.toSet().size)
        words.forEach { assertNotEquals(R.string.refusal_other, it) }
    }
}
