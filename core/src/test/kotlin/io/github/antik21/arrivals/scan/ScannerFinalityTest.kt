package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

private val CONFIRMED = OrderStatus.Paid(Confirmation.Confirmed)
private val FINALIZED = OrderStatus.Paid(Confirmation.Finalized)

class ScannerFinalityTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store
    private val order = fixture.order

    private fun pending() = node.add(payment("real", 10_000_000), final = false)

    @Test
    fun `tracks finality without passing the payment early`() =
        runTest {
            pending()

            assertEquals(CONFIRMED, fixture.status(fixture.scan()))
            assertEquals(null, store.cursor(order.reference))

            node.finalize("real")
            assertEquals(FINALIZED, fixture.status(fixture.scan()))
            assertEquals("real", store.cursor(order.reference))
        }

    @Test
    fun `a signature that vanishes before finality moves the order back`() =
        runTest {
            pending()
            fixture.scan()
            node.drop("real")

            val report = fixture.scan()

            assertEquals(listOf("real"), report.disappeared.map { it.signature.name }.distinct())
            assertEquals(OrderStatus.AwaitingPayment, fixture.status(report))
            assertEquals(emptyList(), report.transfers)
            assertEquals(setOf(Confirmation.Dropped), store.transfers().map { it.confirmation }.toSet())
        }

    @Test
    fun `keeps a missing transfer until finality has passed its slot`() =
        runTest {
            pending()
            fixture.scan()
            node.drop("real")
            node.finalizedSlot = 99

            val early = fixture.scan()
            assertEquals(CONFIRMED, fixture.status(early))
            assertEquals(emptyList(), early.disappeared)

            node.finalizedSlot = 100
            assertEquals(OrderStatus.AwaitingPayment, fixture.status(fixture.scan()))
        }

    @Test
    fun `a node behind a stored transfer is not believed about it`() =
        runTest {
            pending()
            fixture.scan()
            node.lagging = { method, _ -> method == "getSignaturesForAddress" }

            val report = fixture.scan()

            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(CONFIRMED, fixture.status(report))
            assertEquals(emptyList(), report.disappeared)
        }

    @Test
    fun `a node behind the listing cannot answer for its transaction`() =
        runTest {
            pending()
            node.lagging = { method, _ -> method == "getTransaction" }

            val report = fixture.scan()

            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(emptyList(), report.transfers)
        }

    @Test
    fun `a failure that is not final yet takes nothing away`() =
        runTest {
            pending()
            fixture.scan()
            node.drop("real")
            node.add(payment("real", 10_000_000, failed = true), final = false)

            val report = fixture.scan()

            assertEquals(CONFIRMED, fixture.status(report))
            assertEquals(emptyList(), report.disappeared)
        }

    @Test
    fun `a transaction that failed after a fork is removed`() =
        runTest {
            pending()
            fixture.scan()
            node.drop("real")
            node.add(payment("real", 10_000_000, failed = true))

            val report = fixture.scan()

            assertEquals(OrderStatus.AwaitingPayment, fixture.status(report))
        }

    @Test
    fun `a lagging node cannot take finality back`() =
        runTest {
            node.add(payment("real", 10_000_000))
            fixture.scan()
            store.entries.keys.removeAll { it.startsWith("history:") }
            node.drop("real")
            pending()

            assertEquals(FINALIZED, fixture.status(fixture.scan()))
        }

    @Test
    fun `a failed listing removes nothing`() =
        runTest {
            pending()
            fixture.scan()
            node.intercept = { method, _ ->
                if (method == "getSignaturesForAddress") RpcHttpResponse(503, "") else null
            }

            val report = fixture.scan()

            assertEquals(emptyList(), report.disappeared)
            assertEquals(CONFIRMED, fixture.status(report))
        }

    @Test
    fun `a transfer of an order no longer passed is still followed to removal`() =
        runTest {
            pending()
            fixture.scan()
            node.drop("real")

            val report = fixture.scan(emptyList())

            assertEquals(listOf("real"), report.disappeared.map { it.signature.name }.distinct())
        }

    @Test
    fun `a transfer to a wallet no longer passed is still followed to finality`() =
        runTest {
            pending()
            fixture.scan()
            node.finalize("real")

            val report = fixture.scan(listOf(order(id = "elsewhere", seed = 80, recipient = PAYER)))

            assertEquals(emptyList(), report.disappeared)
            assertEquals(listOf(Confirmation.Finalized), report.transfers.map { it.confirmation })
            assertEquals(MERCHANT, report.transfers.single().recipient)
        }

    @Test
    fun `takes the block time from the listing when the transaction has none`() =
        runTest {
            val listed = START.epochSecond + 30
            val rows = listOf(Row(MERCHANT_ATA, MERCHANT, "0", "10000000"), Row(PAYER_ATA, PAYER, "10000000", "0"))
            node.add(
                FakeTransaction("a", rows, listOf(order.reference), blockTime = null, listedBlockTime = listed),
            )

            assertEquals(
                Instant.ofEpochSecond(listed),
                fixture
                    .scan()
                    .transfers
                    .single()
                    .blockTime,
            )
        }

    @Test
    fun `positions transfers by the transaction index`() =
        runTest {
            val rows = listOf(Row(MERCHANT_ATA, MERCHANT, "0", "1"))
            node.add(FakeTransaction("a", rows, listOf(order.reference), transactionIndex = 17))
            node.add(FakeTransaction("b", rows, listOf(order.reference), transactionIndex = 23))

            val positions = fixture.scan().transfers.associate { it.signature.name to it.position }

            assertEquals(mapOf("a" to 17, "b" to 23), positions)
        }
}
