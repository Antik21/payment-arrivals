package io.github.antik21.arrivals.reconcile

import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.scan.ScanFixture
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ClosedOrderTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store
    private val paid = fixture.order
    private val next = order(id = "order-2", seed = 40)

    private fun scanner() = Scanner(node.client(), store)

    private suspend fun close() =
        scanner().close(listOf(paid), Reconciler.reconcile(listOf(paid, next), scanner().stored(), START))

    @Test
    fun `the payment of a closed order is never offered to another order`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan(listOf(paid, next))

            close()

            val result = Reconciler.reconcile(listOf(next), fixture.scan(listOf(next)), START)
            assertEquals(emptyList(), result.strayTransfers)
            assertEquals(emptyList(), result.closedPayments)
            assertEquals(emptyList(), store.transfers())
        }

    @Test
    fun `a transfer that names an open order too is kept and still credits nobody`() =
        runTest {
            node.add(payment("both", 10_000_000, references = listOf(paid.reference, next.reference)))
            fixture.scan(listOf(paid, next))

            close()

            val result = Reconciler.reconcile(listOf(next), scanner().stored(), START)
            assertEquals(
                listOf<Issue>(Issue.Ambiguous(store.transfers().single().signature)),
                result.orders.getValue(next.id).issues,
            )
            assertEquals(emptyList(), result.strayTransfers)
            assertEquals(emptyList(), result.closedPayments)
        }

    @Test
    fun `an order passed again is open again`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan()
            close()

            val report = fixture.scan()

            assertEquals(OrderStatus.Paid::class, fixture.status(report)::class)
        }
}
