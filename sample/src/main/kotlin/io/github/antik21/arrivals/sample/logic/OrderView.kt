package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.Issue
import io.github.antik21.arrivals.reconcile.OrderResult
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.scan.ScanReport
import java.time.Duration
import java.time.Instant

enum class Check { First, Rechecking, Current, Retrying, Failed }

/** [status] is the reconciler's answer: for this scan, or for the last complete one while retrying. */
data class OrderView(
    val order: PaymentOrder,
    val status: OrderStatus,
    val check: Check,
    val result: OrderResult,
    val vanished: List<ObservedTransfer>,
    /** Some of [vanished] could not be written down. */
    val unsaved: Boolean = false,
)

data class Ledger(
    val orders: List<PaymentOrder> = emptyList(),
    val transfers: List<ObservedTransfer> = emptyList(),
    val vanished: List<ObservedTransfer> = emptyList(),
    val refunds: List<RefundRecord> = emptyList(),
    val checks: Map<String, CheckState> = emptyMap(),
    val unsaved: List<ObservedTransfer> = emptyList(),
) {
    /** Orders with a complete check in this process, since the last failure and recently enough. */
    private fun complete(up: Duration): Set<String> =
        orders
            .filter { order ->
                checks[order.id].let { it?.checkedAt != null && it.failures == 0 && !it.overdue(up) }
            }.map { it.id }
            .toSet()

    /** [now] is the wall clock, for expiry; [up] is [Uptime], for the age of answers. */
    fun views(
        now: Instant,
        up: Duration,
    ): List<OrderView> {
        val results = Reconciler.reconcile(orders, ScanReport(transfers, complete(up)), now).orders
        return orders.sortedByDescending { it.createdAt }.map { view(it, results.getValue(it.id), now, up) }
    }

    private fun view(
        order: PaymentOrder,
        result: OrderResult,
        now: Instant,
        up: Duration,
    ): OrderView {
        val state = checks[order.id] ?: CheckState()
        val check = check(state, up)
        val known =
            state.known
                ?.takeIf { check == Check.Retrying && it.basis == basis(order) }
                ?.status
                ?.takeUnless { it == OrderStatus.AwaitingPayment && now.isAfter(order.expiresAt) }
        val status = if (result.status is OrderStatus.Paid) result.status else known ?: result.status
        val lost = vanished.filter { order.reference in it.accountKeys }
        return OrderView(order, status, check, result, lost, unsaved.any { order.reference in it.accountKeys })
    }

    private fun check(
        state: CheckState,
        up: Duration,
    ): Check =
        when {
            state.unverifiable(up) -> Check.Failed
            state.checkedAt != null -> if (state.failures == 0) Check.Current else Check.Retrying
            state.freshSince != null -> Check.First
            state.failures == 0 -> Check.Rechecking
            else -> Check.Failed
        }

    fun basis(order: PaymentOrder): Set<String> =
        transfers
            .filter { order.reference in it.accountKeys && it.confirmation != Confirmation.Dropped }
            .map { "${it.signature.base58} ${it.recipient} ${it.asset} ${it.amount.baseUnits}" }
            .toSet()
}

/** What a transfer must be to count for [order]. */
fun ObservedTransfer.pays(order: PaymentOrder): Boolean =
    recipient == order.recipient &&
        asset == Asset.SplToken(order.token.mint, associated = true) &&
        amount.decimals == order.token.decimals

/** What a code for this order asks: the missing part after a part payment, otherwise the whole amount. */
fun OrderView.due(): TokenAmount {
    val partial = status as? OrderStatus.PartiallyPaid
    if (partial != null) return partial.missing
    val shared =
        result.issues
            .filterIsInstance<Issue.Ambiguous>()
            .map { it.signature }
            .toSet()
    val received =
        result.transfers
            .filter { it.signature !in shared && it.pays(order) }
            .fold(0uL) { sum, transfer -> sum + minOf(transfer.amount.baseUnits, order.amount.baseUnits - sum) }
    return if (received < order.amount.baseUnits) {
        TokenAmount(order.amount.baseUnits - received, order.amount.decimals)
    } else {
        order.amount
    }
}
