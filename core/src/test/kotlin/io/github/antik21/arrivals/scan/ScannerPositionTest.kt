package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val HISTORY = "getSignaturesForAddress"

/** How far each history was read is kept, whatever one node or another cannot do with it. */
class ScannerPositionTest {
    private val full = FakeNode()
    private val short = FakeNode()
    private var store = MemoryScanStore()
    private val order = order()
    private var scanner = scanner()

    private fun scanner() = Scanner(RpcClient(Cluster.DEVNET, full, listOf(short)), store, 2)

    // Every case starts with nothing stored, transfers too.
    private fun forget() {
        full.replaceChain(emptyList())
        short.replaceChain(emptyList())
        store = MemoryScanStore()
        scanner = scanner()
    }

    private fun pay(
        signature: String,
        slot: Long,
        units: Long = 1,
    ) = payment(signature, units, listOf(order.reference), slot = slot)

    private suspend fun scan() = scanner.scan(listOf(order))

    private fun position() = store.histories.getValue(order.reference)

    /** "real" in slot 1, then dust up to [last]; the short node has what is after slot [from]. */
    private fun history(
        last: Long,
        from: Long,
    ) {
        full.add(pay("real", 1, 10_000_000))
        (2..last).forEach {
            val transaction = pay("d$it", it)
            full.add(transaction)
            if (it >= from) short.add(transaction)
        }
        short.startsAt(from)
    }

    private fun FakeNode.startsAt(
        slot: Long,
        secondsAfterOrder: Long = 60,
    ) {
        forgetsQuietly = true
        firstBlock = slot
        firstBlockTime = START.epochSecond + secondsAfterOrder
    }

    /** At most [quota] history pages until [newScan], then [refusal]. */
    private inner class Quota(
        node: FakeNode,
        quota: Int,
        refusal: () -> RpcHttpResponse,
    ) {
        private var pages = 0

        init {
            node.intercept = { method, _ -> if (method == HISTORY && ++pages > quota) refusal() else null }
        }

        fun newScan() {
            pages = 0
        }
    }

    private val refusals: List<() -> RpcHttpResponse> =
        listOf({ RpcHttpResponse(429, "", 1) }, { RpcHttpResponse(503, "") }, { throw IOException("hang") })

    private suspend fun scanUntilComplete(
        vararg quotas: Quota,
        limit: Int = 30,
    ): ScanReport {
        repeat(limit) {
            quotas.forEach { it.newScan() }
            val report = scan()
            if (report.incompleteOrders.isEmpty()) return report
        }
        error("Not complete after $limit scans: ${position()}")
    }

    @Test
    fun `a read a node gives only in parts is not restarted for one that does not know where it stands`() =
        runTest {
            refusals.forEach { refusal ->
                forget()
                history(last = 30, from = 28)
                val quota = Quota(full, 4, refusal)

                val report = scanUntilComplete(quota)

                assertTrue(report.transfers.any { it.signature == "real" })
            }
        }

    @Test
    fun `one failure of the node that has the position deletes neither a resume point nor a cursor`() =
        runTest {
            refusals.forEach { refusal ->
                forget()
                full.intercept = { _, _ -> null }
                history(last = 9, from = 8)
                Quota(full, 2, refusal)
                scan()
                val resume = assertNotNull(position().resume)

                scan()

                assertEquals(resume, position().resume)
                full.intercept = { _, _ -> null }
                scan()
                val cursor = assertNotNull(position().cursor)
                short.replaceChain(emptyList())
                full.intercept = { method, _ -> if (method == HISTORY) refusal() else null }
                scan()
                assertEquals(cursor, position().cursor)
            }
        }

    @Test
    fun `a node that needs several scans reads from the top beside a position only a dead node knows`() =
        runTest {
            (1L..3).forEach { full.add(pay("old$it", it)) }
            scan()
            full.intercept = { _, _ -> RpcHttpResponse(401, "") }
            // Its history begins before the order was made, but after the stored cursor.
            short.startsAt(10, secondsAfterOrder = -7200)
            (10L..19).forEach { short.add(pay("new$it", it)) }
            val quota = Quota(short, 3) { RpcHttpResponse(429, "", 1) }

            val report = scanUntilComplete(quota)

            assertEquals((10L..19).map { "new$it" }.toSet() + (1L..3).map { "old$it" }, report.found())
            assertEquals("new19", position().cursor)
        }

    @Test
    fun `two nodes beside a kept position each get to the end of their own read`() =
        runTest {
            val third = FakeNode()
            val scanner = Scanner(RpcClient(Cluster.DEVNET, full, listOf(short, third)), store, 2)
            full.add(pay("old", 1))
            scanner.scan(listOf(order))
            full.intercept = { _, _ -> RpcHttpResponse(401, "") }
            listOf(short, third).forEach { node ->
                node.startsAt(10, secondsAfterOrder = -7200)
                (10L..29).forEach { node.add(pay("new$it", it)) }
            }
            val quotas =
                listOf(Quota(short, 2) { RpcHttpResponse(429, "", 1) }, Quota(third, 2) { RpcHttpResponse(503, "") })

            var scans = 0
            do {
                quotas.forEach { it.newScan() }
                val report = scanner.scan(listOf(order))
                check(++scans < 20) { "Not complete: ${position()}" }
            } while (report.incompleteOrders.isNotEmpty())

            assertEquals("new29", position().cursor)
        }

    @Test
    fun `beside a kept position only what is new is read again`() =
        runTest {
            history(last = 12, from = 8)
            Quota(full, 2) { RpcHttpResponse(429, "", 1) }
            scan()
            full.intercept = { _, _ -> RpcHttpResponse(429, "", 1) }
            repeat(3) { scan() }
            short.add(pay("new", 20))
            short.calls.clear()

            val report = scan()

            assertContains(report.found(), "new")
            assertContains(report.incompleteOrders, order.id)
            assertEquals(1, short.calls.count { it.first == "getTransaction" })
        }

    @Test
    fun `a node too short to end a read keeps its place and still shows what is new`() =
        runTest {
            val node = FakeNode()
            node.startsAt(3)
            (3L..6).forEach { node.add(pay("p$it", it)) }
            val scanner = Scanner(node.client(), store, 2)
            scanner.scan(listOf(order))
            val resume = assertNotNull(position().resume)
            node.add(pay("new", 9))

            val report = scanner.scan(listOf(order))

            assertContains(report.found(), "new")
            assertContains(report.incompleteOrders, order.id)
            assertEquals(resume, position().resume)
        }

    @Test
    fun `an end only a node that lacks the resume point reports does not close the read`() =
        runTest {
            (1L..6).forEach { full.add(pay("p$it", it)) }
            // Answers "nothing older" to what it does not have, and keeps its history from the start.
            short.forgetsQuietly = true
            short.add(FakeTransaction("tip", slot = 6))
            Quota(full, 1) { RpcHttpResponse(429, "", 1) }

            val report = scan()

            assertContains(report.incompleteOrders, order.id)
        }

    @Test
    fun `a cursor every node has lost still says how far a history must reach`() =
        runTest {
            full.add(pay("kept", 60))
            full.add(pay("cursor", 100))
            val scanner = Scanner(full.client(), store, 2)
            scanner.scan(listOf(order))
            full.drop("cursor")
            full.add(FakeTransaction("tip", slot = 100))
            full.startsAt(50)
            // It says that it does not know the cursor, rather than listing past it.
            full.forgetsQuietly = false

            // The read that replaces it is cut short and goes on in the next scan.
            var pages = 0
            full.intercept = { method, _ -> RpcHttpResponse(429, "", 1).takeIf { method == HISTORY && ++pages == 2 } }
            scanner.scan(listOf(order))
            full.intercept = { _, _ -> null }

            assertEquals(emptySet(), scanner.scan(listOf(order)).incompleteOrders)
        }

    @Test
    fun `a history that begins within an hour before the order is not enough`() =
        runTest {
            listOf(-1800L to false, -5400L to true).forEach { (seconds, enough) ->
                val node = FakeNode()
                node.startsAt(3, seconds)
                node.add(pay("paid", 4))

                val report = Scanner(node.client(), MemoryScanStore(), 2).scan(listOf(order))

                assertEquals(enough, report.incompleteOrders.isEmpty(), "$seconds")
            }
        }

    @Test
    fun `an order read to its end stays so while the node forgets older history`() =
        runTest {
            listOf(false, true).forEach { paid ->
                val node = FakeNode()
                val store = MemoryScanStore()
                if (paid) node.add(pay("partial", 5))
                node.add(FakeTransaction("tip", slot = 10))
                val scanner = Scanner(node.client(), store, 3)
                scanner.scan(listOf(order))
                node.add(FakeTransaction("later", slot = 1_000))
                scanner.scan(listOf(order))
                // The node keeps a day: its history now begins after the order, before the last read.
                node.startsAt(500, secondsAfterOrder = 3600)
                node.add(FakeTransaction("latest", slot = 2_000))

                val report = scanner.scan(listOf(order))

                assertEquals(emptySet(), report.incompleteOrders, "paid=$paid")
                assertEquals(true, report.strayScanComplete)
            }
        }

    @Test
    fun `a node behind cannot move the proven slot past what it has`() =
        runTest {
            val node = FakeNode()
            node.add(FakeTransaction("tip", slot = 1_000))
            node.lagging = { method, _ -> method == HISTORY }
            val scanner = Scanner(node.client(), store, 3)

            val report = scanner.scan(listOf(order))

            assertContains(report.incompleteOrders, order.id)
            assertEquals(0, store.histories[order.reference]?.cursorSlot ?: 0)
        }

    @Test
    fun `one scan reads only so many transactions and the next goes on`() =
        runTest {
            val node = FakeNode()
            (1L..700).forEach { node.add(pay("p$it", it)) }
            val scanner = Scanner(node.client(), store, 100)

            val first = scanner.scan(listOf(order))

            assertEquals(500, node.count("getTransaction"))
            assertContains(first.incompleteOrders, order.id)
            var report = first
            var scans = 1
            while (report.incompleteOrders.isNotEmpty() && scans < 5) {
                val before = node.count("getTransaction")
                report = scanner.scan(listOf(order))
                scans++
                assertTrue(node.count("getTransaction") - before <= 500)
            }
            assertEquals(700, report.transfers.size)
            assertEquals(emptySet(), report.incompleteOrders)
        }

    @Test
    fun `an unfinished read moves no floor`() =
        runTest {
            val node = FakeNode()
            node.add(pay("unread", 5))
            node.add(FakeTransaction("tip", slot = 10))
            node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == "getTransaction" } }
            val scanner = Scanner(node.client(), store, 3)
            scanner.scan(listOf(order))
            node.intercept = { _, _ -> null }
            // The node has since forgotten the payment that was never examined.
            node.startsAt(7, secondsAfterOrder = 60)

            assertContains(scanner.scan(listOf(order)).incompleteOrders, order.id)
        }

    private fun ScanReport.found() = transfers.map { it.signature }.toSet()
}
