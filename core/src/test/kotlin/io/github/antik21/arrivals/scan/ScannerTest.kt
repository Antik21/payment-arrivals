package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.nameOf
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.reference
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val ORDER = order()

class ScannerTest {
    private val node = FakeNode()
    private val store = MemoryScanStore()
    private val scanner = Scanner(node.client(), store, pageSize = 3)

    private suspend fun scan() = scanner.scan(listOf(ORDER))

    private fun status(report: ScanReport): OrderStatus =
        Reconciler
            .reconcile(listOf(ORDER), report, START)
            .orders
            .getValue(ORDER.id)
            .status

    private fun paid(confirmation: Confirmation) = OrderStatus.Paid(confirmation)

    @Test
    fun `walks every page and remembers where it stopped`() =
        runTest {
            (1..10).forEach { node.add(payment("p$it", 1_000_000, slot = it.toLong())) }

            val first = scan()
            val fetched = node.count("getTransaction")
            val second = scan()

            assertEquals(10, first.transfers.size)
            assertEquals(paid(Confirmation.Finalized), status(first))
            assertEquals("p10", store.cursor(ORDER.reference))
            assertEquals("p10", store.cursor(MERCHANT_ATA))
            assertEquals(10, fetched)
            assertEquals(fetched, node.count("getTransaction"))
            assertEquals(first.transfers.toSet(), second.transfers.toSet())
        }

    @Test
    fun `junk under the reference hides nothing`() =
        runTest {
            node.add(payment("failed", 10_000_000, failed = true))
            node.add(FakeTransaction("empty", extraKeys = listOf(ORDER.reference)))
            node.add(payment("broken", 1))
            node.add(payment("real", 10_000_000))
            node.intercept = { method, first ->
                if (method == "getTransaction" &&
                    first == "broken"
                ) {
                    FakeNode.rpcError(-32015, "Transaction version (2) is not supported")
                } else {
                    null
                }
            }

            val report = scan()

            assertEquals(paid(Confirmation.Finalized), status(report))
            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(
                listOf("broken"),
                store.histories
                    .getValue(ORDER.reference)
                    .unread
                    .map { nameOf(it.signature) },
            )
        }

    @Test
    fun `a failed read leaves the order unknown until a later scan succeeds`() =
        runTest {
            node.add(payment("real", 10_000_000))
            node.intercept = { method, _ ->
                if (method == "getTransaction") FakeNode.answer(JsonNull) else null
            }

            val failed = scan()
            node.intercept = { _, _ -> null }

            assertEquals(OrderStatus.Unknown, status(failed))
            assertIs<RpcException.Malformed>(failed.failures.first())
            assertEquals(
                listOf("real"),
                store.histories
                    .getValue(ORDER.reference)
                    .unread
                    .map { nameOf(it.signature) },
            )
            assertEquals(paid(Confirmation.Finalized), status(scan()))
        }

    @Test
    fun `a rate limit stops the scan and keeps the progress`() =
        runTest {
            (1..3).forEach { node.add(payment("p$it", 1_000_000, slot = it.toLong())) }
            node.intercept = { method, first ->
                if (method == "getTransaction" && first == "p1") rateLimited(5) else null
            }

            val report = scan()

            assertEquals(OrderStatus.Unknown, status(report))
            assertEquals(2, report.transfers.size)
            assertEquals(
                "p2",
                store.histories[ORDER.reference]
                    ?.gaps
                    ?.single()
                    ?.bottom
                    ?.signature
                    ?.let(::nameOf),
            )
            assertEquals(false, report.strayScanComplete)
            assertEquals(Duration.ofSeconds(5), (report.failures.single() as RpcException.RateLimited).retryAfter)
            assertEquals("p1", node.calls.last().second)
        }

    @Test
    fun `a history that cannot be listed or parsed is unknown`() =
        runTest {
            node.intercept = { method, _ ->
                if (method == "getSignaturesForAddress") RpcHttpResponse(200, "not json") else null
            }

            assertEquals(OrderStatus.Unknown, status(scan()))
        }

    @Test
    fun `another cluster makes everything unknown`() =
        runTest {
            node.genesis = "other"

            val report = scan()

            assertEquals(OrderStatus.Unknown, status(report))
            assertIs<RpcException.WrongCluster>(report.failures.single())
        }

    @Test
    fun `finds an order reference that came through a lookup table`() =
        runTest {
            val rows = listOf(Row(MERCHANT_ATA, MERCHANT, "0", "10000000"))
            node.add(FakeTransaction("lut", rows, lookupKeys = listOf(ORDER.reference)))

            assertEquals(paid(Confirmation.Finalized), status(scan()))
        }

    @Test
    fun `picks up transfers without a reference from the token account`() =
        runTest {
            node.add(payment("manual", 10_000_000, references = emptyList()))

            val report = scan()
            val result = Reconciler.reconcile(listOf(ORDER), report, START)

            assertEquals(listOf(ORDER.id), result.strayTransfers.single().candidateOrderIds)
            assertEquals(OrderStatus.AwaitingPayment, result.orders.getValue(ORDER.id).status)
        }

    @Test
    fun `finds another asset under the reference and fetches each transaction once`() =
        runTest {
            node.add(
                FakeTransaction(
                    "sol",
                    extraKeys = listOf(reference(1)),
                    lamports = mapOf(MERCHANT to (0L to 5L)),
                ),
            )
            node.add(payment("usdc", 10_000_000))

            val report = scan()

            assertEquals(2, report.transfers.size)
            assertEquals(2, node.count("getTransaction"))
        }
}
