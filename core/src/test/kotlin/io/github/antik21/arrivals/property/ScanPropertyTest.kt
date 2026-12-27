package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.ScanUpdate
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val SEEDS = 150
private const val ROUNDS = 15
private const val HEALTHY_SCANS = 12

private class Crash : Exception()

/** How often each hard case happened, so that a change of the generator cannot quietly stop producing it. */
private class Hits {
    private val counts = mutableMapOf<String, Int>()

    fun hit(case: String) {
        counts.merge(case, 1, Int::plus)
    }

    fun assertAll(vararg cases: String) {
        cases.forEach { assertTrue((counts[it] ?: 0) >= SEEDS / 10, "$it happened too rarely: $counts") }
    }
}

/** R2: faults, lag, restarts, crashes, forks and new arrivals in any order, then a healthy node. */
class ScanPropertyTest {
    private val orders = listOf(order(), order(id = "order-2", seed = 40))

    private class CrashingStore(
        private val store: MemoryScanStore,
        private val random: Random,
        private val hits: Hits,
    ) : ScanStore by store {
        override suspend fun apply(update: ScanUpdate) {
            val crash = random.nextInt(12) == 0
            if (crash && random.nextBoolean()) {
                hits.hit("crash before write")
                throw Crash()
            }
            store.apply(update)
            if (update.saved.any { it.confirmation == Confirmation.Dropped }) hits.hit("transfer dropped")
            if (update.histories.values.any { it.resume != null }) hits.hit("read left unfinished")
            if (crash) {
                hits.hit("crash after write")
                throw Crash()
            }
        }
    }

    private class World(
        val random: Random,
        private val hits: Hits,
    ) {
        val node = FakeNode()

        /** Payments that are on the chain now; the only ones that may count at the end. */
        val alive = mutableSetOf<String>()
        private val junk = mutableListOf<String>()
        private val unfinalized = mutableListOf<String>()
        private val forked = mutableListOf<String>()
        private var slot = 0L
        private var payments = 0

        fun addJunk(references: List<Address>) {
            val signature = "junk${++slot}"
            val failed = random.nextBoolean()
            val final = random.nextInt(4) > 0
            val keys =
                if (random.nextInt(3) == 0) {
                    hits.hit("junk naming the token account")
                    references + MERCHANT_ATA
                } else {
                    references
                }
            node.add(FakeTransaction(signature, extraKeys = keys, slot = slot, failed = failed), final)
            junk += signature
            if (!final) unfinalized += signature
        }

        fun addPayment(reference: Address?) {
            if (reference == null) hits.hit("payment without reference")
            land("pay${++payments}", reference)
        }

        private fun land(
            signature: String,
            reference: Address?,
        ) {
            val final = random.nextBoolean()
            node.add(payment(signature, 10_000_000, listOfNotNull(reference), slot = ++slot), final)
            alive += signature
            if (!final) unfinalized += signature
        }

        private fun settleOne() {
            val signature = unfinalized.removeFirst()
            if (signature in alive && random.nextInt(3) == 0) {
                hits.hit("payment dropped by a fork")
                node.drop(signature)
                alive -= signature
                forked += signature
            } else {
                node.finalize(signature)
            }
        }

        fun disturb() {
            node.pageCap = random.nextInt(1, 5)
            node.intercept = { _, _ ->
                when (random.nextInt(25)) {
                    0 -> RpcHttpResponse(429, "", 1)
                    1 -> RpcHttpResponse(503, "")
                    2 -> RpcHttpResponse(200, "{")
                    3 -> FakeNode.rpcError(-32016, "Minimum context slot has not been reached")
                    else -> null
                }
            }
            node.lagging = { _, _ -> random.nextInt(15) == 0 }
            if (unfinalized.isNotEmpty() && random.nextInt(3) > 0) settleOne()
            if (junk.isNotEmpty() && random.nextInt(3) == 0) node.drop(junk.random(random))
            if (forked.isNotEmpty() && random.nextInt(4) == 0) {
                hits.hit("forked payment lands again")
                land(forked.removeFirst(), orders.random(random).reference)
            }
        }

        fun heal() {
            node.intercept = { _, _ -> null }
            node.lagging = { _, _ -> false }
            node.pageCap = Int.MAX_VALUE
            unfinalized.forEach(node::finalize)
        }

        private val orders = listOf(order(), order(id = "order-2", seed = 40))
    }

    @Test
    fun `exactly the payments on the chain are found once the node is healthy again`() =
        runTest {
            val hits = Hits()
            repeat(SEEDS) { seed ->
                val random = Random(seed)
                val world = World(random, hits)
                val store = MemoryScanStore()
                val pageSize = random.nextInt(1, 6)

                repeat(ROUNDS) {
                    repeat(random.nextInt(0, 4)) {
                        world.addJunk(orders.filter { random.nextBoolean() }.take(1).map { it.reference })
                    }
                    if (random.nextInt(4) == 0) {
                        world.addPayment(orders.random(random).reference.takeIf { random.nextInt(3) > 0 })
                    }
                    world.disturb()
                    try {
                        Scanner(world.node.client(), CrashingStore(store, random, hits), pageSize).scan(orders)
                    } catch (_: Crash) {
                        // The process died around a write; the next round starts a new scanner.
                    }
                }

                world.heal()
                val scanner = Scanner(world.node.client(), store, pageSize)
                repeat(HEALTHY_SCANS) { scanner.scan(orders) }
                val report = scanner.scan(orders)

                assertEquals(world.alive, report.transfers.map { it.signature }.toSet(), "seed $seed")
                val unsettled = report.transfers.filter { it.confirmation != Confirmation.Finalized }
                assertEquals(emptyList(), unsettled.map { it.signature }, "seed $seed")
                assertEquals(emptySet(), report.incompleteOrders, "seed $seed")
                assertTrue(report.strayScanComplete, "seed $seed")
            }
            hits.assertAll(
                "crash before write",
                "crash after write",
                "transfer dropped",
                "read left unfinished",
                "junk naming the token account",
                "payment without reference",
                "payment dropped by a fork",
                "forked payment lands again",
            )
        }
}
