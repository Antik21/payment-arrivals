package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.RpcException

/**
 * The outcome of one scan, and what [io.github.antik21.arrivals.reconcile.Reconciler] takes.
 *
 * [completeOrderIds] are the orders whose histories were read to the end and whose stored transfers were all checked.
 * Only of these can it be said that something was not paid. Each was read at some moment of the scan, so it is known
 * as of the start of the scan at best.
 *
 * [transfers] is everything stored that counts as arrived. [disappeared] were seen before finality and stopped
 * counting, so their orders move back. Each is repeated in every report, also after a restart, until
 * [Scanner.acknowledge] or until it returns.
 * [closedOrders] are those closed with [Scanner.close]; the reconciler never calls transfers under their references
 * stray.
 * [strayScanComplete] is false when transfers without a reference may be missing. [failures] explain what is missing.
 */
public class ScanReport(
    transfers: List<ObservedTransfer>,
    completeOrderIds: Set<String>,
    disappeared: List<ObservedTransfer> = emptyList(),
    public val strayScanComplete: Boolean = false,
    failures: List<RpcException> = emptyList(),
    closedOrders: Set<ClosedOrder> = emptySet(),
) {
    public val transfers: List<ObservedTransfer> = transfers.toList()
    public val completeOrderIds: Set<String> = completeOrderIds.toSet()
    public val disappeared: List<ObservedTransfer> = disappeared.toList()
    public val failures: List<RpcException> = failures.toList()
    public val closedOrders: Set<ClosedOrder> = closedOrders.toSet()

    override fun equals(other: Any?): Boolean =
        other is ScanReport &&
            transfers == other.transfers &&
            completeOrderIds == other.completeOrderIds &&
            disappeared == other.disappeared &&
            strayScanComplete == other.strayScanComplete &&
            failures == other.failures &&
            closedOrders == other.closedOrders

    override fun hashCode(): Int =
        listOf(transfers, completeOrderIds, disappeared, strayScanComplete, failures, closedOrders).hashCode()

    override fun toString(): String =
        "ScanReport(transfers=${transfers.size}, completeOrderIds=$completeOrderIds, " +
            "disappeared=${disappeared.size}, strayScanComplete=$strayScanComplete, failures=$failures, " +
            "closedOrders=${closedOrders.size})"
}
