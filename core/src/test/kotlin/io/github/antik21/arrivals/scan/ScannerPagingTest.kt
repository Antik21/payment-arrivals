package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.nameOf
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private val PAID = OrderStatus.Paid(Confirmation.Finalized)

class ScannerPagingTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store
    private val order = fixture.order

    @Test
    fun `finds a payment under a flood larger than one scan's budget`() =
        runTest {
            node.add(payment("real", 10_000_000, slot = 1))
            fixture.flood(40)

            var scans = 0
            do {
                fixture.limit(8)
                val report = fixture.scan()
                if (report.transfers.isEmpty()) assertEquals(OrderStatus.Unknown, fixture.status(report))
                assertTrue(++scans < 20, "no progress")
            } while (!fixture.foundByReference(report))

            assertEquals(PAID, fixture.status(fixture.scan()))
            val fetched = node.calls.filter { it.first == "getTransaction" }.map { it.second }
            assertEquals(41, fetched.distinct().size)
            assertTrue(fetched.size <= 41 + 2 * scans, "read again from the start")
        }

    @Test
    fun `signatures arriving during a long read are not skipped`() =
        runTest {
            fixture.flood(10)
            fixture.limit(5)
            fixture.scan()
            node.add(payment("new", 10_000_000, slot = 500))

            var report: ScanReport
            var scans = 0
            do {
                fixture.limit(5)
                report = fixture.scan()
                assertTrue(++scans < 20, "no progress")
            } while (order.id !in report.completeOrderIds)

            assertEquals(PAID, fixture.status(report))
        }

    @Test
    fun `a payment already found counts while the read is unfinished`() =
        runTest {
            fixture.flood(10)
            node.add(payment("real", 10_000_000, slot = 500))
            fixture.limit(2)

            val report = fixture.scan()

            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(PAID, fixture.status(report))
        }

    @Test
    fun `reads newest orders first, then the least recently read`() =
        runTest {
            val newer = order(id = "newer", seed = 50).copy(createdAt = START.plusSeconds(1))
            val both = listOf(order, newer)

            fun listed() = node.calls.filter { it.first == "getSignaturesForAddress" }.map { it.second }
            fixture.limit(1)
            fixture.scan(both)
            assertEquals(newer.reference.base58, listed().first())

            node.calls.clear()
            fixture.limit(1)
            fixture.scan(both)
            assertEquals(order.reference.base58, listed().first())
        }

    @Test
    fun `more orders than the budget do not starve the oldest`() =
        runTest {
            val newer =
                (1..45).map { order(id = "n$it", seed = it + 1).copy(createdAt = START.plusSeconds(it.toLong())) }
            val all = newer + order
            node.add(payment("real", 10_000_000))

            fixture.limit(40)
            fixture.scan(all)
            fixture.limit(40)
            val report = fixture.scan(all)

            assertTrue(fixture.foundByReference(report))
            assertEquals(PAID, fixture.status(report, all))
        }

    @Test
    fun `a flooded history does not starve another order`() =
        runTest {
            val other = order(id = "other", seed = 70)
            fixture.flood(100)
            node.add(payment("other-pay", 10_000_000, references = listOf(other.reference), slot = 1))
            val both = listOf(order.copy(createdAt = START.plusSeconds(1)), other)

            fixture.limit(10)
            fixture.scan(both)
            fixture.limit(10)
            val report = fixture.scan(both)

            assertTrue(fixture.foundByReference(report, other.reference))
            assertEquals(PAID, fixture.status(report, both, other.id))
        }

    @Test
    fun `reads on past a page the node capped`() =
        runTest {
            (1..5).forEach { node.add(payment("p$it", 2_000_000, slot = it.toLong())) }
            node.pageCap = 2

            assertEquals(5, fixture.scan().transfers.size)
        }

    @Test
    fun `a node behind the read cannot end it`() =
        runTest {
            node.add(payment("real", 10_000_000, slot = 1))
            fixture.flood(3)
            node.lagging = { _, options -> "before" in options }

            val report = fixture.scan()

            assertEquals(emptySet(), report.completeOrderIds)
            node.lagging = { _, _ -> false }
            assertEquals(PAID, fixture.status(fixture.scan()))
        }

    @Test
    fun `a history whose newest entry the node dropped is still read`() =
        runTest {
            node.add(FakeTransaction("dust", extraKeys = listOf(order.reference)))
            fixture.scan()
            node.drop("dust")
            node.add(payment("real", 10_000_000))

            val report = fixture.scan()

            assertEquals(PAID, fixture.status(report))
            assertEquals(setOf(order.id), report.completeOrderIds)
        }

    @Test
    fun `an unknown resume point is not the end, the stretch is read again from the top`() =
        runTest {
            node.add(payment("real", 10_000_000, slot = 1))
            fixture.flood(5)
            fixture.limit(2)
            fixture.scan()
            val before =
                store.histories
                    .getValue(order.reference)
                    .gaps
                    .single()
                    .bottom
                    .signature
            node.drop(nameOf(before))
            node.intercept = { _, _ -> null }

            val report = fixture.scan()

            assertEquals(emptyList(), store.histories.getValue(order.reference).gaps)
            assertEquals(PAID, fixture.status(report))
        }

    @Test
    fun `a newer transaction version keeps the order unknown and says why`() =
        runTest {
            node.add(payment("v2", 10_000_000))
            node.intercept = { method, _ ->
                if (method == "getTransaction") {
                    io.github.antik21.arrivals.FakeNode
                        .rpcError(-32015, "Transaction version (2) is not supported")
                } else {
                    null
                }
            }

            val report = fixture.scan()

            assertEquals(OrderStatus.Unknown, fixture.status(report))
            assertIs<RpcException.UnsupportedTransactionVersion>(report.failures.first())
        }

    /** A history read to the end once, then a second read that a rate limit interrupts. */
    private suspend fun interrupted(): ScanFixture {
        val fixture = ScanFixture()
        fixture.node.add(payment("old", 1, slot = 1))
        fixture.scan()
        fixture.flood(8)
        fixture.limit(4)
        fixture.scan()
        assertTrue(
            fixture.store.histories
                .getValue(fixture.order.reference)
                .gaps
                .isNotEmpty(),
        )
        fixture.node.intercept = { _, _ -> null }
        return fixture
    }

    @Test
    fun `an unknown resume point keeps what was read before`() =
        runTest {
            val fixture = interrupted()
            var pages = 0
            fixture.node.intercept = { method, first ->
                if (method == "getSignaturesForAddress" && first == fixture.order.reference.base58) {
                    if (++pages == 1) FakeNode.rpcError(-32020, "not found") else rateLimited(1)
                } else {
                    null
                }
            }

            fixture.scan()

            assertEquals("old", fixture.store.cursor(fixture.order.reference))
        }

    @Test
    fun `the scan that finishes a read also reads what arrived meanwhile`() =
        runTest {
            val fixture = interrupted()
            fixture.node.add(payment("new", 10_000_000, slot = 500))

            val report = fixture.scan()

            assertEquals(
                true,
                report.transfers.any { it.signature.name == "new" && fixture.order.reference in it.foundVia },
            )
            assertEquals(setOf(order.id), report.completeOrderIds)
        }
}
