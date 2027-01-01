package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val HISTORY = "getSignaturesForAddress"
private const val TRANSACTION = "getTransaction"

/** What is put together from answers of nodes that do not have, or do not give, the same things. */
class ScannerNodeMixTest {
    private val first = FakeNode()
    private val second = FakeNode()
    private val store = MemoryScanStore()
    private val order = order()
    private val newer = order(id = "newer", seed = 40).copy(createdAt = START.plusSeconds(5))
    private val scanner = Scanner(RpcClient(Cluster.DEVNET, first, listOf(second)), store, 3)

    private fun pay(
        signature: String,
        slot: Long,
        of: PaymentOrder = order,
        units: Long = 10_000_000,
    ) = payment(signature, units, listOf(of.reference), slot = slot)

    private suspend fun scan(times: Int = 1): ScanReport {
        var report = scanner.scan(listOf(order, newer))
        repeat(times - 1) { report = scanner.scan(listOf(order, newer)) }
        return report
    }

    private fun ScanReport.found() = transfers.map { it.signature.name }.toSet()

    /** History from [slot] on, begun after the orders were made. */
    private fun FakeNode.startsAt(slot: Long) {
        forgetsQuietly = true
        firstBlock = slot
        firstBlockTime = START.epochSecond + 60
    }

    private fun FakeNode.always(response: RpcHttpResponse) {
        intercept = { method, _ -> response.takeIf { method != "getGenesisHash" } }
    }

    private fun FakeNode.hangsOn(
        method: String,
        subject: String,
    ) {
        intercept = { asked, what -> if (asked == method && what == subject) throw IOException("hang") else null }
    }

    private fun FakeNode.heal() {
        intercept = { _, _ -> null }
    }

    private fun FakeNode.down() {
        intercept = { _, _ -> throw IOException("down") }
    }

    @Test
    fun `a shorter history cannot finish a read, though it knows where the read stands`() =
        runTest {
            listOf(rateLimited(1), null).forEach { fault ->
                val full = FakeNode()
                val short = FakeNode().apply { startsAt(3) }
                (1L..6).forEach {
                    val transaction = pay("p$it", it)
                    full.add(transaction)
                    if (it >= 3) short.add(transaction)
                }
                var pages = 0
                full.intercept = { method, _ ->
                    if (method == HISTORY && ++pages > 1) fault ?: throw IOException("cut") else null
                }
                val scanner = Scanner(RpcClient(Cluster.DEVNET, full, listOf(short)), MemoryScanStore(), 3)

                assertFalse(order.id in scanner.scan(listOf(order)).completeOrderIds)

                full.heal()
                short.down()
                scanner.scan(listOf(order))
                val report = scanner.scan(listOf(order))
                assertEquals((1L..6).map { "p$it" }.toSet(), report.found())
                assertEquals(setOf(order.id), report.completeOrderIds)
            }
        }

    @Test
    fun `a single node whose history begins after the order never completes it`() =
        runTest {
            first.startsAt(3)
            first.add(pay("late", 4))
            val scanner = Scanner(first.client(), store, 3)

            val report = scanner.scan(listOf(order))

            assertEquals(setOf("late"), report.found())
            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(false, report.strayScanComplete)
            assertTrue(report.failures.any { "history starts" in it.message.orEmpty() }, "${report.failures}")
        }

    @Test
    fun `a history that begins before the order is enough`() =
        runTest {
            first.startsAt(3)
            first.firstBlockTime = START.epochSecond - 7200
            first.add(pay("paid", 4))

            val report = Scanner(first.client(), store, 3).scan(listOf(order))

            assertEquals(setOf(order.id), report.completeOrderIds)
            assertEquals(true, report.strayScanComplete)
        }

    @Test
    fun `a node that cannot tell where its history begins completes nothing`() =
        runTest {
            first.add(pay("paid", 4))
            first.intercept = { method, _ ->
                FakeNode.rpcError(-32601, "Method not found").takeIf { method == "getFirstAvailableBlock" }
            }

            val report = Scanner(first.client(), store, 3).scan(listOf(order))

            assertEquals(emptySet(), report.completeOrderIds)
        }

    @Test
    fun `a dead node does not keep a fallback from reading past a cursor it has lost`() =
        runTest {
            first.add(pay("old", 1, units = 1))
            scan()
            second.startsAt(2)
            // Refuses a cursor it does not know, where `startsAt` would ignore it.
            second.forgetsQuietly = false
            second.add(pay("new", 2))
            first.always(RpcHttpResponse(401, ""))

            val report = scan()

            assertContains(report.found(), "new")
            assertFalse(order.id in report.completeOrderIds)
        }

    @Test
    fun `a hanging history gives up its turn whatever the other node said`() =
        runTest {
            listOf(pay("other", 1), pay("paid", 2, newer)).forEach {
                first.add(it)
                second.add(it)
            }
            first.hangsOn(HISTORY, order.reference.base58)
            second.always(rateLimited(1))

            assertEquals(setOf("other", "paid"), scan(times = 6).found())
        }

    @Test
    fun `a hanging transaction is remembered, and what is older is read while the other node is limited`() =
        runTest {
            listOf(pay("real", 1), pay("hangs", 2, units = 1)).forEach {
                first.add(it)
                second.add(it)
            }
            first.hangsOn(TRANSACTION, "hangs")
            second.always(rateLimited(1))

            assertEquals(setOf("real"), scan(times = 4).found())
        }

    @Test
    fun `an impossible slot is not stored and does not poison later requests`() =
        runTest {
            val junk =
                """[{"signature":"junk","slot":9223372036854775807,"err":{},"confirmationStatus":"finalized"}]"""
            var lied = false
            first.intercept = { method, asked ->
                if (method == HISTORY && asked == order.reference.base58 && !lied) {
                    lied = true
                    FakeNode.answer(Json.parseToJsonElement(junk))
                } else {
                    null
                }
            }
            scan()
            listOf(first, second).forEach { it.add(pay("paid", 5)) }

            val report = scan(times = 2)

            assertEquals(setOf("paid"), report.found())
            assertEquals(setOf("newer", order.id), report.completeOrderIds)
        }

    @Test
    fun `a transaction from another block than the listed one is not believed`() =
        runTest {
            first.add(pay("s", 100, units = 1))
            second.add(pay("s", 99), final = false)
            second.add(FakeTransaction("tip", slot = 101))
            first.intercept = { method, _ -> if (method == TRANSACTION) throw IOException("hang") else null }

            val report = scan()

            assertTrue(report.transfers.none { it.confirmation == Confirmation.Finalized }, "${report.transfers}")
        }
}
