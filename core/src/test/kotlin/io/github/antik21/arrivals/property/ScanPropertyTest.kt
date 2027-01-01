package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.Scanner
import io.github.antik21.arrivals.scan.decode
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

private const val SEEDS = 150
private const val ROUNDS = 15
private const val HEALTHY_SCANS = 12
private const val QUOTA_SEEDS = 600

// Slot, page, the status of the entry it went on from, and the two requests about a node's oldest block.
private const val ENOUGH = 5
private const val QUOTA_SCANS = 200

private class Crash : Exception()

/** R2: faults, lag, restarts, crashes, forks and new arrivals in any order, then a healthy node. */
class ScanPropertyTest {
    private val orders = listOf(order(), order(id = "order-2", seed = 40))

    private class CrashingStore(
        private val store: MemoryScanStore,
        private val random: Random,
        private val hits: Hits,
    ) : ScanStore by store {
        override suspend fun write(changes: Map<String, String?>) {
            val crash = random.nextInt(12) == 0
            if (crash && random.nextBoolean()) {
                hits.hit("crash before write")
                throw Crash()
            }
            store.write(changes)
            val written =
                decode(
                    changes.mapNotNull { (key, value) -> value?.let { key to it } }.toMap(),
                    Cluster.DEVNET.genesisHash,
                )
            if (written.transfers.any { it.confirmation == Confirmation.Dropped }) hits.hit("transfer dropped")
            if (written.histories.values.any { it.gaps.isNotEmpty() }) hits.hit("read left unfinished")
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
            node.intercept = intercept@{ _, _ ->
                when (random.nextInt(25)) {
                    0 -> {
                        rateLimited(1)
                    }

                    1 -> {
                        RpcHttpResponse(503, "")
                    }

                    2 -> {
                        RpcHttpResponse(200, "{")
                    }

                    3 -> {
                        FakeNode.rpcError(-32016, "Minimum context slot has not been reached")
                    }

                    // Half as often as the others: it ends the whole scan.
                    4 -> {
                        if (random.nextBoolean()) return@intercept null
                        hits.hit("request nobody answered")
                        throw IOException("timeout")
                    }

                    else -> {
                        null
                    }
                }
            }
            node.lagging = { _, _ -> random.nextInt(15) == 0 }
            if (unfinalized.isNotEmpty() && random.nextInt(3) > 0) settleOne()
            // A finalized transaction stays on the chain; only the others can go.
            val loose = junk.filter { it in unfinalized }
            if (loose.isNotEmpty() && random.nextInt(3) == 0) node.drop(loose.random(random))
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

        /** What a complete order counts was either finalized or asked about in that scan, so it is on the chain. */
        fun assertNothingGoneCounts(
            report: ScanReport,
            scanned: List<PaymentOrder>,
            seed: Int,
        ) {
            val complete = scanned.filter { it.id in report.completeOrderIds }.map { it.reference }.toSet()
            val gone =
                report.transfers.filter { transfer ->
                    transfer.signature.name !in alive && transfer.accountKeys.any { it in complete }
                }
            assertEquals(emptyList(), gone.map { it.signature.name }, "seed $seed")
        }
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
                val crashing = CrashingStore(store, random, hits)
                var scanner = Scanner(world.node.client(), crashing, pageSize)

                repeat(ROUNDS) {
                    repeat(random.nextInt(0, 4)) {
                        world.addJunk(orders.filter { random.nextBoolean() }.take(1).map { it.reference })
                    }
                    if (random.nextInt(4) == 0) {
                        world.addPayment(orders.random(random).reference.takeIf { random.nextInt(3) > 0 })
                    }
                    world.disturb()
                    if (random.nextInt(5) == 0) scanner = Scanner(world.node.client(), crashing, pageSize)
                    try {
                        world.assertNothingGoneCounts(scanner.scan(orders), orders, seed)
                    } catch (_: Crash) {
                        // The process died around a write, so the next round starts a new scanner.
                        scanner = Scanner(world.node.client(), crashing, pageSize)
                    }
                }

                world.heal()
                val healthy = Scanner(world.node.client(), store, pageSize)
                repeat(HEALTHY_SCANS) { healthy.scan(orders) }
                val report = healthy.scan(orders)

                assertEquals(world.alive, report.transfers.map { it.signature.name }.toSet(), "seed $seed")
                val unsettled = report.transfers.filter { it.confirmation != Confirmation.Finalized }
                assertEquals(emptyList(), unsettled.map { it.signature.name }, "seed $seed")
                assertEquals(orders.map { it.id }.toSet(), report.completeOrderIds, "seed $seed")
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
                "request nobody answered",
            )
        }

    /** A live node that answers a few requests per scan and 429 after them, as a rate limit does to a polling app. */
    @Test
    fun `every finalized payment is found in a bounded number of scans of a few requests each`() =
        runTest(timeout = 10.minutes) {
            val hits = Hits()
            repeat(QUOTA_SEEDS) { seed ->
                val random = Random(seed)
                val many = List(random.nextInt(1, 13)) { order("o$it", seed = 3 + 11 * it) }
                val node = FakeNode()
                var slot = 0L
                val paid = mutableSetOf<String>()

                fun pay(final: Boolean = true) {
                    val name = "p${++slot}"
                    val reference = many.random(random).reference.takeIf { random.nextInt(5) > 0 }
                    node.add(payment(name, 1, listOfNotNull(reference), slot = slot), final)
                    paid += name
                }
                repeat(random.nextInt(0, 15)) { pay() }
                if (random.nextInt(3) == 0) {
                    hits.hit("a node that does not keep the first block")
                    node.firstBlock = 1
                    node.firstBlockTime = START.epochSecond - 86_400
                }
                val quota = random.nextInt(ENOUGH, 14)
                var left = 0
                node.intercept = { method, _ ->
                    rateLimited(1).takeIf { method != "getGenesisHash" && left-- <= 0 }
                }
                val store = MemoryScanStore()
                val pageSize = random.nextInt(1, 5)
                var scanner = Scanner(node.client(), store, pageSize)

                repeat(10) {
                    if (random.nextInt(2) == 0) {
                        val final = random.nextBoolean()
                        if (!final) hits.hit("a payment not final yet")
                        pay(final)
                    }
                    left = quota
                    scanner.scan(many)
                    if (random.nextInt(5) == 0) scanner = Scanner(node.client(), store, pageSize)
                }
                paid.forEach(node::finalize)
                val completed = mutableSetOf<String>()
                var found = emptySet<String>()
                var scans = 0
                while (scans++ < QUOTA_SCANS && (completed.size < many.size || found != paid)) {
                    left = quota
                    val report = scanner.scan(many)
                    completed += report.completeOrderIds
                    found = report.transfers.map { it.signature.name }.toSet()
                }

                assertEquals(paid, found, "seed $seed quota $quota")
                assertEquals(many.map { it.id }.toSet(), completed, "seed $seed quota $quota: never complete")
            }
            hits.assertAll("a node that does not keep the first block", "a payment not final yet")
        }
}
