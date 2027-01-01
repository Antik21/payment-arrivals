package io.github.antik21.arrivals.reconcile

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.scan.ScanReport
import java.time.Instant

/** Reconciles as after a scan that read every order but [incompleteOrderIds]. */
internal fun Reconciler.reconcile(
    orders: List<PaymentOrder>,
    transfers: List<ObservedTransfer>,
    now: Instant,
    incompleteOrderIds: Set<String>,
): ReconciliationResult {
    val complete = orders.map { it.id }.toSet() - incompleteOrderIds
    return reconcile(orders, ScanReport(transfers, complete), now)
}
