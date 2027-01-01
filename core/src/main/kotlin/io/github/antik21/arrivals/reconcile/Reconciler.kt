package io.github.antik21.arrivals.reconcile

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.detect.sumSaturating
import io.github.antik21.arrivals.scan.ClosedOrder
import io.github.antik21.arrivals.scan.ScanReport
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

private val CLOCK_TOLERANCE = Duration.ofMinutes(1)

/**
 * Decides what each order's transfers mean.
 *
 * Pure: no I/O and no clock, safe on any thread, and independent of the order of both lists.
 */
public object Reconciler {
    /**
     * A payment is late by the block time, and the chain's clock runs behind the real one: a payment sent shortly
     * after [PaymentOrder.expiresAt] may not be reported as late.
     * Pass every order that is not closed, paid ones included: a transfer of an order that is neither passed nor
     * closed with `Scanner.close` looks stray and may be offered to another order.
     * Only orders in [ScanReport.completeOrderIds] can be told not paid. Every other one, for example one not given
     * to the scan, is [OrderStatus.Unknown] unless the stored transfers cover it.
     * Lateness ([Issue.LatePayment]) compares block times, the chain's clock, with `expiresAt`, set from the
     * device's clock. Check the device against `RpcClient.clusterTime` before trusting it.
     *
     * @throws IllegalArgumentException when two orders share an id or a reference.
     */
    public fun reconcile(
        orders: List<PaymentOrder>,
        report: ScanReport,
        now: Instant,
    ): ReconciliationResult {
        require(orders.distinctBy { it.id }.size == orders.size) { "Duplicate order id" }
        val byReference = orders.associateBy { it.reference }
        require(byReference.size == orders.size) { "Duplicate reference" }

        val all = normalize(report.transfers.filter { it.confirmation != Confirmation.Dropped })
        val bySignature = all.groupBy { it.signature }
        val namedBySignature =
            bySignature.mapValues { (_, parts) ->
                parts.flatMap { it.accountKeys }.mapNotNull { byReference[it] }.distinctBy { it.id }
            }
        // An order passed here is open, whatever was closed before.
        val closedOrders = report.closedOrders.filter { it.reference !in byReference }
        val closed = closedOrders.map { it.reference }.toSet()
        val ofClosed = bySignature.filterValues { parts -> parts.any { part -> part.accountKeys.any { it in closed } } }
        val results =
            orders.sortedBy { it.id }.associate { order ->
                val named =
                    all.filter { transfer -> namedBySignature.getValue(transfer.signature).any { it.id == order.id } }
                val (shared, own) =
                    named.partition {
                        namedBySignature.getValue(it.signature).size > 1 || it.signature in ofClosed.keys
                    }
                val mine = own.filter { it.recipient == order.recipient }
                val ambiguous = shared.map { it.signature }.distinct().map { Issue.Ambiguous(it) }
                order.id to settle(order, mine, ambiguous, named, now, order.id !in report.completeOrderIds)
            }
        val strays =
            all
                .filter { it.signature !in ofClosed.keys }
                .filter { transfer ->
                    val named = namedBySignature.getValue(transfer.signature)
                    named.isEmpty() || named.singleOrNull()?.let { it.recipient != transfer.recipient } == true
                }.map { StrayTransfer(it, candidates(it, orders, results)) }
        return ReconciliationResult(results, strays, uncounted(ofClosed, closedOrders))
    }

    private fun uncounted(
        ofClosed: Map<Signature, List<ObservedTransfer>>,
        closedOrders: List<ClosedOrder>,
    ): List<ClosedPayment> {
        val closed = closedOrders.map { it.reference }.toSet()
        val counted = closedOrders.flatMap { it.counted }.toSet()
        return ofClosed.filterKeys { it !in counted }.values.flatMap { parts ->
            val references =
                parts
                    .flatMap { it.accountKeys }
                    .filter { it in closed }
                    .sortedBy { it.base58 }
                    .toSet()
            parts.map { ClosedPayment(references, it) }
        }
    }

    private fun pays(
        transfer: ObservedTransfer,
        order: PaymentOrder,
    ): Boolean =
        transfer.recipient == order.recipient &&
            transfer.asset == Asset.SplToken(order.token.mint, associated = true) &&
            transfer.amount.decimals == order.token.decimals

    private fun settle(
        order: PaymentOrder,
        mine: List<ObservedTransfer>,
        ambiguous: List<Issue>,
        named: List<ObservedTransfer>,
        now: Instant,
        incomplete: Boolean,
    ): OrderResult {
        val due = order.amount.baseUnits
        val issues = ambiguous.toMutableList()
        var received = 0uL
        var finalized = 0uL
        for (transfer in mine) {
            if (!pays(transfer, order)) {
                issues += Issue.WrongAsset(transfer.signature, transfer.asset, transfer.amount)
                continue
            }
            val amount = transfer.amount.baseUnits
            val covered = received >= due
            // Compared against what was still missing, so the excess stays exact even when the sum saturates.
            val missing = if (covered) 0uL else due - received
            received = listOf(received, amount).sumSaturating { it }
            if (transfer.confirmation == Confirmation.Finalized) {
                finalized = listOf(finalized, amount).sumSaturating { it }
            }
            if (covered) {
                issues += Issue.DuplicatePayment(transfer.signature, transfer.amount)
            } else if (amount > missing) {
                issues += Issue.Overpaid(transfer.signature, TokenAmount(amount - missing, order.token.decimals))
            }
            if (transfer.blockTime?.isAfter(order.expiresAt) == true) issues += Issue.LatePayment(transfer.signature)
        }
        val status =
            when {
                received >= due -> {
                    OrderStatus.Paid(if (finalized >= due) Confirmation.Finalized else Confirmation.Confirmed)
                }

                incomplete -> {
                    OrderStatus.Unknown
                }

                received > 0u -> {
                    OrderStatus.PartiallyPaid(
                        TokenAmount(received, order.token.decimals),
                        TokenAmount(due - received, order.token.decimals),
                    )
                }

                now.isAfter(order.expiresAt) -> {
                    OrderStatus.Expired
                }

                else -> {
                    OrderStatus.AwaitingPayment
                }
            }
        return OrderResult(status, issues, named)
    }

    private fun candidates(
        transfer: ObservedTransfer,
        orders: List<PaymentOrder>,
        results: Map<String, OrderResult>,
    ): List<String> =
        orders
            .filter { order ->
                val result = results.getValue(order.id)
                result.status !is OrderStatus.Paid &&
                    pays(transfer, order) &&
                    !precedes(transfer, order) &&
                    transfer.amount.baseUnits == order.amount.baseUnits - credited(order, result)
            }.map { it.id }
            .sorted()

    // Block time comes from the chain's clock, in whole seconds and usually behind the device's.
    private fun precedes(
        transfer: ObservedTransfer,
        order: PaymentOrder,
    ): Boolean {
        val earliest = order.createdAt.truncatedTo(ChronoUnit.SECONDS) - CLOCK_TOLERANCE
        return transfer.blockTime?.isBefore(earliest) == true
    }

    // Recounted because an Unknown status does not say how much has already arrived.
    private fun credited(
        order: PaymentOrder,
        result: OrderResult,
    ): ULong {
        val ambiguous =
            result.issues
                .filterIsInstance<Issue.Ambiguous>()
                .map { it.signature }
                .toSet()
        return result.transfers
            .filter { it.signature !in ambiguous && pays(it, order) }
            .sumSaturating { it.amount.baseUnits }
    }
}
