package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.logic.Ledger
import io.github.antik21.arrivals.sample.logic.OrderView
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.present.suggestedRefund
import java.time.Duration
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private const val PRICE = 10_000_000uL

class ExcessTest {
    private fun view(
        transfers: List<ObservedTransfer>,
        refunds: List<RefundRecord>,
    ): OrderView = Ledger(listOf(order()), transfers, refunds = refunds).views(START, Duration.ZERO).single()

    private fun landed(
        id: Int,
        transfer: ObservedTransfer,
        units: ULong,
        state: RefundState = RefundState.Landed,
    ) = RefundRecord(
        "r$id",
        "o1",
        TransferKey(transfer.signature.base58, transfer.recipient),
        PAYER,
        usdc(units),
        1,
        START,
        state,
    )

    /** Whatever the shop accepts of the app's suggestions, in any order, it returns the excess and no more. */
    @Test
    fun followingTheSuggestionsReturnsExactlyTheExcess() {
        val random = Random(1)
        repeat(2_000) { round ->
            val transfers =
                List(random.nextInt(1, 5)) { i ->
                    transfer(
                        signature = "pay$i",
                        amount = random.nextInt(1, 16).toULong() * 1_000_000u,
                        confirmation = if (random.nextInt(4) == 0) Confirmation.Confirmed else Confirmation.Finalized,
                    ).let { if (random.nextBoolean()) it.copy(blockTime = START + Duration.ofHours(1)) else it }
                }
            val final = transfers.filter { it.confirmation == Confirmation.Finalized }
            val received = transfers.sumOf { it.amount.baseUnits }
            if (received <= PRICE) return@repeat
            val surplus = final.sumOf { it.amount.baseUnits }.let { if (it > PRICE) it - PRICE else 0uL }
            val refunds = mutableListOf<RefundRecord>()
            while (true) {
                val view = view(transfers, refunds)
                val offers =
                    final
                        .map { it to view.suggestedRefund(it, refunds).baseUnits }
                        .filter { it.second > 0u }
                if (offers.isEmpty()) break
                val (from, units) = offers.random(random)
                refunds += landed(refunds.size, from, units)
                assert(refunds.sumOf { it.amount.baseUnits } <= surplus) { "round $round: $transfers" }
            }
            assertEquals(surplus, refunds.sumOf { it.amount.baseUnits }, "round $round: $transfers")
        }
    }

    @Test
    fun anOpenRefundOfOnePaymentIsNotSuggestedAgainFromAnother() {
        val first = transfer(amount = 10_000_000u)
        val second = transfer(signature = PAY2, amount = 10_000_000u)
        val open = listOf(landed(1, first, 10_000_000u, RefundState.Undetermined))

        assertEquals(0uL, view(listOf(first, second), open).suggestedRefund(second, open).baseUnits)
    }
}
