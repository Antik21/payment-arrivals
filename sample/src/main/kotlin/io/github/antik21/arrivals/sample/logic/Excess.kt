package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.Issue

/** The money an order got above its price, in base units. */
data class Excess(
    /** Counting every payment, whatever was returned since; zero when there never was any. */
    val total: ULong,
    /** What of the order is returned or on its way back. */
    val returned: ULong,
    /** Of [total], what is neither returned nor on its way back. */
    val due: ULong,
    /** The same, counting finalized payments only: what may be suggested for return now. */
    val returnable: ULong,
)

/**
 * The excess belongs to the order, not to a transfer: received minus price minus every refund that is settled or
 * open, on any of its transfers. Late payments count, the shop has that money. Transactions naming several orders
 * are credited to none. A payment that is not final may vanish, so it never justifies a suggestion.
 */
fun OrderView.excess(refunds: List<RefundRecord>): Excess {
    val shared =
        result.issues
            .filterIsInstance<Issue.Ambiguous>()
            .map { it.signature }
            .toSet()
    val counted = result.transfers.filter { it.signature !in shared && it.pays(order) }
    val returned =
        refunds
            .filter { it.orderId == order.id && (it.state.isSettled || it.state.isOpen) }
            .fold(0uL) { sum, refund -> sum.plusCapped(refund.amount.baseUnits) }

    fun above(payments: List<ObservedTransfer>): ULong =
        payments
            .fold(0uL) { sum, payment -> sum.plusCapped(payment.amount.baseUnits) }
            .minusToZero(order.amount.baseUnits)
    val total = above(counted)
    val final = above(counted.filter { it.confirmation == Confirmation.Finalized })
    return Excess(total, returned, total.minusToZero(returned), final.minusToZero(returned))
}

/**
 * True when refunding [units] may give back the payment for the order itself: more than the final excess, on an
 * order that has an excess or an earlier refund. A first refund of an order paid exactly is an ordinary one.
 */
fun Excess.isBeyond(units: ULong): Boolean = units > returnable && (total > 0u || returned > 0u)

fun ULong.minusToZero(other: ULong): ULong = if (this > other) this - other else 0uL

private fun ULong.plusCapped(other: ULong): ULong =
    if (ULong.MAX_VALUE - this < other) ULong.MAX_VALUE else this + other
