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
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

private val LENGTHS = listOf(0, 90, 499, 501, 2000, 5000)

/** What one order's history has, however long, does not keep a payment of another one unseen. */
class ScannerShareTest {
    private val busy = order(id = "busy", seed = 3)
    private val other = order(id = "other", seed = 90)
    private val flooded = order(id = "flooded", seed = 40)
    private val orders = listOf(busy, flooded, other)
    private var store = MemoryScanStore()
    private var slot = 0L

    // Two long histories: one alone would go to the back after its turn and leave the next scan to the others.
    private fun dust(
        count: Int,
        vararg nodes: FakeNode,
    ) = repeat(count) {
        listOf(busy, flooded).forEach { order ->
            val transaction = FakeTransaction("j${++slot}", extraKeys = listOf(order.reference), slot = slot)
            nodes.forEach { it.add(transaction) }
        }
    }

    private fun pay(vararg nodes: FakeNode) {
        val transaction = payment("new", 10_000_000, listOf(other.reference), slot = ++slot)
        nodes.forEach { it.add(transaction) }
    }

    // Every scan looks at every order: waiting for a turn would do for two scans, not for one.
    private suspend fun assertSeenByTheNextScan(
        scanner: Scanner,
        message: String,
    ) {
        repeat(2) { round ->
            val transfers = scanner.scan(orders).transfers
            assertTrue(transfers.any { it.signature == "new" }, "$message, scan $round")
        }
    }

    private fun forEveryCase(
        lengths: List<Int> = LENGTHS,
        case: suspend (length: Int, scans: Int) -> Unit,
    ) = runTest(timeout = 5.minutes) {
        lengths.forEach { length ->
            (1..4).forEach { scans ->
                slot = 0
                store = MemoryScanStore()
                case(length, scans)
            }
        }
    }

    private suspend fun assertEverythingIsReadInTheEnd(scanner: Scanner) {
        repeat(120) { if (scanner.scan(orders).incompleteOrders.isEmpty()) return }
        error("Never complete: ${store.histories.values}")
    }

    @Test
    fun `a long history leaves room for the other orders`() =
        forEveryCase { length, scans ->
            val node = FakeNode()
            val scanner = Scanner(node.client(), store, 100)
            dust(length, node)
            repeat(scans) { scanner.scan(orders) }
            pay(node)

            assertSeenByTheNextScan(scanner, "history of $length after $scans")
        }

    @Test
    fun `a read beside a position the node no longer reaches leaves room too`() =
        forEveryCase { length, scans ->
            val node = FakeNode()
            val scanner = Scanner(node.client(), store, 100)
            dust(1, node)
            scanner.scan(orders)
            dust(length + 1, node)
            node.firstBlock = 2
            node.firstBlockTime = START.epochSecond + 60
            node.forgetsQuietly = true
            // Long enough for the stored position to fail and the read from the top to begin.
            repeat(length / 500 + scans) { scanner.scan(orders) }
            pay(node)

            assertSeenByTheNextScan(scanner, "history of $length after $scans")
        }

    @Test
    fun `a second node reading from the top leaves room for the other orders`() =
        forEveryCase(LENGTHS.filter { it > 0 }) { length, scans ->
            val first = FakeNode()
            val second = FakeNode()
            val scanner = Scanner(RpcClient(Cluster.DEVNET, first, listOf(second)), store, 100)
            dust(length, first, second)
            assertEverythingIsReadInTheEnd(scanner)
            first.intercept = { _, _ -> RpcHttpResponse(401, "") }
            second.drop(store.histories.getValue(busy.reference).cursor!!)
            repeat(scans) { scanner.scan(orders) }
            pay(second)

            assertSeenByTheNextScan(scanner, "history of $length after $scans")
            assertEverythingIsReadInTheEnd(scanner)
        }

    @Test
    fun `a long history is worked off with what the others leave`() =
        runTest {
            val node = FakeNode()
            val scanner = Scanner(node.client(), store, 100)
            dust(1200, node)

            scanner.scan(orders)

            // The reference and the token account list the same transactions, which are read once.
            assertEquals(500, node.count("getTransaction"))
            assertEverythingIsReadInTheEnd(scanner)
            assertEquals(2400, node.count("getTransaction"))
        }

    @Test
    fun `a payment among a flood is still found`() =
        runTest {
            val node = FakeNode()
            val scanner = Scanner(node.client(), store, 100)
            pay(node)
            dust(1500, node)

            repeat(5) { scanner.scan(orders) }

            assertContains(scanner.scan(orders).transfers.map { it.signature }, "new")
        }

    @Test
    fun `an address served only beside its position goes to the back`() =
        runTest {
            val first = FakeNode()
            val second = FakeNode()
            val scanner = Scanner(RpcClient(Cluster.DEVNET, first, listOf(second)), store, 100)
            dust(1, first, second)
            scanner.scan(orders)
            // Asked after another address, so only what it used can move it.
            val state = store.histories.getValue(busy.reference)
            store.histories[busy.reference] = state.copy(readOrder = 100)
            first.intercept = { _, _ -> RpcHttpResponse(401, "") }
            second.drop(state.cursor!!)
            // Too short to end a read, so the side read takes no place of the stored one.
            second.firstBlock = 1_000
            second.firstBlockTime = START.epochSecond + 60

            scanner.scan(orders)

            assertTrue(store.histories.getValue(busy.reference).readOrder > 100)
        }
}
