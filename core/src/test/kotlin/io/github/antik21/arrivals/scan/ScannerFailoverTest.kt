package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val HISTORY = "getSignaturesForAddress"
private const val TRANSACTION = "getTransaction"

/** Two nodes of one cluster, of which one fails in some way. */
class ScannerFailoverTest {
    private val first = FakeNode()
    private val second = FakeNode()
    private val store = MemoryScanStore()
    private val order = order()
    private val client = RpcClient(Cluster.DEVNET, first, listOf(second))
    private val scanner = Scanner(client, store, 3)

    private fun onBoth(transaction: FakeTransaction) {
        first.add(transaction)
        second.add(transaction)
    }

    // "p3" lands in a later slot than "p2", so that a node's history can start between them.
    private fun pay(signature: String) =
        payment(signature, 10_000_000, listOf(order.reference), slot = 100 + (signature.drop(1).toLongOrNull() ?: 0))

    private suspend fun scan() = scanner.scan(listOf(order))

    private fun ScanReport.found() = transfers.map { it.signature }.toSet()

    private fun ScanReport.complete() = incompleteOrders.isEmpty()

    private fun FakeNode.silentFor(method: String? = null) {
        intercept = { asked, _ -> if (method == null || asked == method) throw IOException("timeout") else null }
    }

    private fun FakeNode.answers(response: RpcHttpResponse) {
        intercept = { _, _ -> response }
    }

    @Test
    fun `a transaction too large to read holds its order and the cursor, and hides nothing else`() =
        runTest {
            first.add(pay("paid"))
            first.add(pay("huge"))
            first.intercept = { method, asked ->
                if (method == TRANSACTION && asked == "huge") throw RpcException.Malformed("Answer is too large")
                null
            }
            val single = Scanner(RpcClient(Cluster.DEVNET, first), store, 3)

            repeat(3) {
                val report = single.scan(listOf(order))

                assertEquals(setOf("paid"), report.found())
                assertEquals(setOf(order.id), report.incompleteOrders)
            }
            assertEquals("paid", store.histories.getValue(order.reference).cursor)
        }

    @Test
    fun `a bug of a transport reaches the caller of the scan`() =
        runTest {
            first.intercept = { _, _ -> error("broken transport") }

            assertFailsWith<IllegalStateException> { scan() }
        }

    @Test
    fun `a transaction one node hangs on is read from the other`() =
        runTest {
            onBoth(pay("paid"))
            first.silentFor(TRANSACTION)

            val report = scan()

            assertEquals(setOf("paid"), report.found())
            assertTrue(report.complete())
            assertEquals(emptyList(), report.failures)
        }

    @Test
    fun `a silent node is waited for once, and the one that answered is asked first afterwards`() =
        runTest {
            onBoth(pay("paid"))
            first.silentFor()

            assertTrue(scan().complete())
            assertEquals(1, first.calls.size)

            assertTrue(scan().complete())
            assertEquals(1, first.calls.size)
        }

    @Test
    fun `with every node silent a scan waits for each once`() =
        runTest {
            onBoth(pay("paid"))
            scan()
            first.calls.clear()
            second.calls.clear()
            first.silentFor()
            second.silentFor()

            val report = scan()

            assertEquals(1, first.calls.size)
            assertEquals(1, second.calls.size)
            assertEquals(setOf(order.id), report.incompleteOrders)
            assertIs<RpcException.Unreachable>(report.failures.first())
        }

    @Test
    fun `an HTTP error, a rate limit and rubbish move the question to the next node`() =
        runTest {
            onBoth(pay("paid"))
            listOf(
                RpcHttpResponse(503, ""),
                RpcHttpResponse(401, ""),
                RpcHttpResponse(429, "", 1),
                RpcHttpResponse(200, "<html>"),
                FakeNode.rpcError(-32005, "Node is unhealthy"),
                FakeNode.rpcError(-32016, "Minimum context slot has not been reached"),
                FakeNode.answer(kotlinx.serialization.json.JsonNull),
            ).forEach { fault ->
                first.answers(fault)

                val report =
                    Scanner(RpcClient(Cluster.DEVNET, first, listOf(second)), MemoryScanStore(), 3)
                        .scan(listOf(order))

                assertEquals(setOf("paid"), report.found(), "${fault.status} ${fault.body}")
                assertTrue(report.complete(), "${fault.status} ${fault.body}")
            }
        }

    @Test
    fun `an error about the request is not put to another node`() =
        runTest {
            first.answers(FakeNode.rpcError(-32602, "Invalid params"))

            val report = scan()

            assertEquals(setOf(order.id), report.incompleteOrders)
            assertEquals(0, second.calls.size)
        }

    @Test
    fun `a node of another cluster answers nothing and is reported`() =
        runTest {
            val foreign = FakeNode()
            foreign.genesis = "4uhcVJyU9pJkvQyS88uRDiswHXSCkY3zQawwpjk2NsNY"
            foreign.add(pay("fake"))
            onBoth(pay("paid"))
            first.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method != "getGenesisHash" } }
            val client = RpcClient(Cluster.DEVNET, first, listOf(foreign, second))

            val report = Scanner(client, store, 3).scan(listOf(order))

            assertEquals(setOf("paid"), report.found())
            assertEquals(setOf("getGenesisHash"), foreign.calls.map { it.first }.toSet())
            val checked = client.checkNodes()
            assertEquals(3, checked.size)
            assertNull(checked[0])
            assertIs<RpcException.WrongCluster>(checked[1])
            assertNull(checked[2])
        }

    @Test
    fun `a foreign node met on the way is named in the report`() =
        runTest {
            val foreign = FakeNode()
            foreign.genesis = "4uhcVJyU9pJkvQyS88uRDiswHXSCkY3zQawwpjk2NsNY"
            onBoth(pay("paid"))
            val client = RpcClient(Cluster.DEVNET, foreign, listOf(second))

            val report = Scanner(client, store, 3).scan(listOf(order))

            assertEquals(setOf("paid"), report.found())
            assertIs<RpcException.WrongCluster>(report.failures.single())
        }

    @Test
    fun `a rate limited node is not asked again in the scan, and the scan ends when none is left`() =
        runTest {
            (1..5).forEach { onBoth(pay("p$it")) }
            var served = 0
            first.answers(RpcHttpResponse(429, "", 7))
            second.intercept = { _, _ -> RpcHttpResponse(429, "", 3).takeIf { served++ >= 3 } }

            val report = scan()

            assertEquals(1, first.calls.size)
            assertEquals(4, second.calls.size)
            assertEquals(setOf(order.id), report.incompleteOrders)
            val limited = report.failures.filterIsInstance<RpcException.RateLimited>()
            assertEquals(3, limited.single().retryAfter?.seconds)
        }

    /** The second node keeps only what is newer than [kept], and says nothing about having lost the rest. */
    private fun shortHistory(vararg kept: String) {
        second.forgetsQuietly = true
        kept.forEach { second.add(pay(it)) }
        second.firstBlock = kept.minOfOrNull { pay(it).listedSlot } ?: 1_000
        second.firstBlockTime = START.epochSecond + 60
    }

    @Test
    fun `a node with a shorter history cannot close a read the other began`() =
        runTest {
            (1..6).forEach { first.add(pay("p$it")) }
            shortHistory("p5", "p6")
            var pages = 0
            first.intercept = { method, _ -> if (method == HISTORY && ++pages > 1) throw IOException("cut") else null }

            val report = scan()

            assertEquals(setOf(order.id), report.incompleteOrders)
            first.intercept = { _, _ -> null }
            second.intercept = { _, _ -> throw IOException("down") }
            assertEquals((1..6).map { "p$it" }.toSet(), scan().found())
        }

    @Test
    fun `nor can it move a cursor past what it has lost`() =
        runTest {
            first.add(pay("old"))
            scan()
            (1..5).forEach { first.add(pay("p$it")) }
            shortHistory("p3", "p4", "p5")
            first.silentFor()

            val report = scan()

            assertEquals(setOf(order.id), report.incompleteOrders)
            first.intercept = { _, _ -> null }
            second.intercept = { _, _ -> throw IOException("down") }
            assertEquals(setOf("old", "p1", "p2", "p3", "p4", "p5"), scan().found())
        }

    @Test
    fun `a short history that does not know the cursor neither completes nor closes the gap`() =
        runTest {
            first.add(pay("old"))
            scan()
            (1..3).forEach { first.add(pay("p$it")) }
            shortHistory("p2", "p3")
            first.silentFor()

            val report = scan()

            assertEquals(setOf("old", "p2", "p3"), report.found())
            assertEquals(setOf(order.id), report.incompleteOrders)
            first.intercept = { _, _ -> null }
            second.intercept = { _, _ -> throw IOException("down") }
            assertEquals(setOf("old", "p1", "p2", "p3"), scan().found())
        }

    @Test
    fun `a node that has lost the cursor cannot say that nothing is new`() =
        runTest {
            first.add(pay("old"))
            scan()
            first.add(pay("new"))
            shortHistory()
            first.silentFor()

            assertEquals(setOf(order.id), scan().incompleteOrders)
        }

    @Test
    fun `a node that is behind takes nothing back`() =
        runTest {
            first.add(pay("paid"), final = false)
            second.add(pay("paid"), final = false)
            scan()
            first.silentFor()
            second.lagging = { _, _ -> true }

            val report = scan()

            assertEquals(setOf("paid"), report.found())
            assertEquals(setOf(order.id), report.incompleteOrders)
            assertEquals(emptyList(), report.disappeared)
        }
}
