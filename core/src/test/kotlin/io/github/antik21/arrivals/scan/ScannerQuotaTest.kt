package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A healthy node that serves [quota] requests per scan, as a rate limit per time window does for a polling app. */
class ScannerQuotaTest {
    private suspend fun found(
        count: Int,
        paidAt: Int,
        quota: Int,
        scans: Int,
        firstBlock: Long = 0,
    ): Boolean {
        val orders =
            List(count) { i ->
                val reference =
                    Address.of(ByteArray(32) { if (it == 0) (i / 200).toByte() else (i % 200 + it).toByte() })
                PaymentOrder("o$i", MERCHANT, USDC, usdc("10"), reference, START, START.plusSeconds(600))
            }
        val node = FakeNode()
        node.firstBlock = firstBlock
        node.firstBlockTime = START.epochSecond - 86_400
        node.add(payment("paid", 10_000_000, listOf(orders[paidAt].reference), slot = 10))
        var left = 0
        node.intercept = { method, _ -> if (method != "getGenesisHash" && left-- <= 0) rateLimited(10) else null }
        val scanner = Scanner(node.client(), MemoryScanStore(), 100)
        return (1..scans).any {
            left = quota
            scanner.scan(orders).transfers.isNotEmpty()
        }
    }

    @Test
    fun `a page whose transaction the quota no longer covered keeps its turn`() =
        runTest {
            val stuck = mutableListOf<String>()
            for (quota in listOf(3, 4, 5, 10)) {
                for (count in 1..9) {
                    for (paid in 0 until count) {
                        if (!found(count, paid, quota, 60)) stuck += "quota=$quota orders=$count paid=$paid"
                    }
                }
            }

            assertEquals(emptyList(), stuck)
        }

    @Test
    fun `a history whose end the quota cannot confirm does not stay first for ever`() =
        runTest {
            val stuck = (0 until 6).filterNot { found(6, it, quota = 3, scans = 60, firstBlock = 1) }

            assertEquals(emptyList(), stuck)
        }

    @Test
    fun `the paid one of far more orders than the quota is found`() =
        runTest {
            val cases = listOf(195 to 97, 293 to 97, 293 to 195, 99 to 97)

            assertEquals(emptyList(), cases.filterNot { (count, paid) -> found(count, paid, 100, 60) })
        }

    /**
     * Slot numbers as on a real network, a scan every 300 slots: whether [quota] requests a scan find the payment and
     * complete the order, on a node without its first block and beside a payment that a fork took away.
     */
    private suspend fun served(
        quota: Int,
        pruned: Boolean,
        dropped: Boolean,
        completeToo: Boolean = true,
    ): Boolean {
        val order = order()
        val node = FakeNode()
        var slot = REAL_SLOT
        if (pruned) {
            node.firstBlock = 1
            node.firstBlockTime = START.epochSecond - 86_400
        }
        var left = Int.MAX_VALUE
        node.intercept = { method, _ -> if (method != "getGenesisHash" && left-- <= 0) rateLimited(10) else null }
        val scanner = Scanner(node.client(), MemoryScanStore(), 100)
        if (dropped) {
            node.add(payment("lost", 1, listOf(order.reference), slot = slot), final = false)
            scanner.scan(listOf(order))
            node.drop("lost")
            node.add(payment("filler", 1, emptyList(), slot = slot + 10))
            scanner.scan(listOf(order))
        }
        slot += 300
        node.add(payment("paid", 10_000_000, listOf(order.reference), slot = slot))
        var found = false
        var complete = false
        repeat(60) {
            slot += 300
            node.add(FakeTransaction("other$it", slot = slot))
            left = quota
            val report = scanner.scan(listOf(order))
            found = found || report.transfers.any { it.signature.name == "paid" }
            complete = complete || order.id in report.completeOrderIds
        }
        return found && (complete || !completeToo)
    }

    // The numbers of docs/limits.md and ADR 0025.
    @Test
    fun `the least a scan needs with real slot numbers`() =
        runTest {
            val least =
                listOf(false, true).flatMap { pruned ->
                    listOf(false, true).map { dropped ->
                        Triple(pruned, dropped, (1..12).first { served(it, pruned, dropped) })
                    }
                }

            val documented =
                listOf(
                    Triple(false, false, 3),
                    Triple(false, true, 5),
                    Triple(true, false, 4),
                    Triple(true, true, 5),
                )
            assertEquals(documented, least)
        }

    // The status check goes first, and must not leave the history one request short for ever.
    @Test
    fun `a vanished payment beside does not keep a new one unseen at three requests`() =
        runTest {
            assertTrue(served(quota = 3, pruned = false, dropped = true, completeToo = false))
        }

    // The slot is not compared with `getSlot` when there is no other node, so it must not get into the store.
    @Test
    fun `an absurd finalized slot from the only node is not kept`() =
        runTest {
            val node = FakeNode()
            node.add(payment("paid", 10_000_000, listOf(order().reference), slot = REAL_SLOT))
            node.intercept = { method, _ -> absurdSlot.takeIf { method == "getEpochInfo" } }
            val scanner = Scanner(node.client(), MemoryScanStore(), 100)
            assertTrue(scanner.scan(listOf(order())).completeOrderIds.isEmpty())

            node.intercept = { _, _ -> null }
            val report = scanner.scan(listOf(order()))

            assertEquals(setOf(order().id), report.completeOrderIds)
            assertEquals(1, report.transfers.size)
        }

    @Test
    fun `an absurd finalized slot is asked for elsewhere when there is another node`() =
        runTest {
            val first = FakeNode()
            val second = FakeNode()
            listOf(first, second).forEach {
                it.add(payment("paid", 10_000_000, listOf(order().reference), slot = REAL_SLOT))
            }
            first.intercept = { method, _ -> absurdSlot.takeIf { method == "getEpochInfo" } }
            val scanner = Scanner(RpcClient(Cluster.DEVNET, first, listOf(second)), MemoryScanStore(), 100)

            assertEquals(setOf(order().id), scanner.scan(listOf(order())).completeOrderIds)
        }

    private val absurdSlot = FakeNode.answer(buildJsonObject { put("absoluteSlot", Long.MAX_VALUE / 2) })

    private companion object {
        const val REAL_SLOT = 400_000_000L
    }
}
