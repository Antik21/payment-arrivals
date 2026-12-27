package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.rpc.RpcHttpResponse

/** A node, a store and one order, shared by the scanner tests. */
internal class ScanFixture(
    private val pageSize: Int = 3,
) {
    val node = FakeNode()
    val store = MemoryScanStore()
    val order = order()

    /** A new scanner each time: everything that matters must live in the store. */
    suspend fun scan(orders: List<PaymentOrder> = listOf(order)): ScanReport =
        Scanner(node.client(), store, pageSize).scan(orders)

    fun status(
        report: ScanReport,
        orders: List<PaymentOrder> = listOf(order),
        id: String = order.id,
    ): OrderStatus =
        Reconciler
            .reconcile(orders, report.transfers, START, report.incompleteOrders)
            .orders
            .getValue(id)
            .status

    /** The ATA history also shows a payment, so tests of the reference history must ask which one delivered it. */
    fun foundByReference(
        report: ScanReport,
        reference: Address = order.reference,
    ): Boolean = report.transfers.any { reference in it.foundVia }

    /** Answers 429 once [requests] history and transaction reads were served. */
    fun limit(requests: Int) {
        var left = requests
        node.intercept = { method, _ ->
            val counted = method == "getSignaturesForAddress" || method == "getTransaction"
            if (counted && left-- <= 0) RpcHttpResponse(429, "", 10) else null
        }
    }

    /** Successful transactions under [order]'s reference that pay nothing, so each must be fetched. */
    fun flood(
        count: Int,
        slot: Long = 200,
    ) {
        repeat(count) {
            node.add(FakeTransaction("junk$slot-$it", extraKeys = listOf(order.reference), slot = slot + it))
        }
    }
}
