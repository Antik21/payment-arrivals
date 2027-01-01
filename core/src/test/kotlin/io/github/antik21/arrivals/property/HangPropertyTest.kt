package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

private const val SEEDS = 250
private const val ROUNDS = 12
private const val QUIET_SCANS = 120
private const val FOR_EVER = Int.MAX_VALUE

/**
 * R48: requests that are never answered, for ever or for a while, hide nothing but what they ask for, also when
 * the only other node always says it is rate limited.
 */
class HangPropertyTest {
    private val orders = (0..2).map { order(id = "o$it", seed = 40 + 40 * it) }

    private inner class World(
        val random: Random,
        val hits: Hits,
        /** With a second node an unfinished read ends only by a status check, so one must be answered. */
        private val statusMayHang: Boolean,
    ) {
        val node = FakeNode()
        var scan = 0
        var silences = 0

        /** The scan from which a signature, an address or the status check answers again. */
        private val answersFrom = mutableMapOf<String, Int>()

        /** Every payment on the chain, with the addresses that list it. */
        val payments = mutableMapOf<String, List<String>>()

        /** Successful transactions whose request was never answered yet, with the references that list them. */
        val unread = mutableMapOf<String, List<String>>()
        private val unfinalized = mutableListOf<String>()
        private var count = 0

        init {
            node.intercept = { method, first ->
                val subject =
                    when (method) {
                        "getTransaction", "getSignaturesForAddress" -> first
                        "getSignatureStatuses" -> method
                        else -> null
                    }
                if (subject != null && hangs(subject)) {
                    silences++
                    if (method == "getTransaction") hits.hit("transaction nobody answered")
                    throw IOException("timeout")
                }
                if (method == "getTransaction") unread -= first
                null
            }
        }

        fun hangs(subject: String) = (answersFrom[subject] ?: 0) > scan

        fun hangsForEver(subject: String) = answersFrom[subject] == FOR_EVER

        private fun maybeHang(
            subject: String,
            oneIn: Int,
            case: String,
        ) {
            if (random.nextInt(oneIn) > 0) return
            val forEver = random.nextBoolean()
            hits.hit("$case hangs ${if (forEver) "for ever" else "for a while"}")
            answersFrom[subject] = if (forEver) FOR_EVER else scan + random.nextInt(1, 15)
        }

        fun change() {
            node.pageCap = random.nextInt(1, 5)
            repeat(random.nextInt(0, 4)) { add() }
            orders.forEach { if (random.nextInt(60) == 0) maybeHang(it.reference.base58, 1, "reference") }
            if (random.nextInt(30) == 0) maybeHang(MERCHANT_ATA.base58, 1, "token account")
            if (random.nextInt(30) == 0 && statusMayHang) maybeHang("getSignatureStatuses", 1, "status check")
            if (unfinalized.isNotEmpty() && random.nextInt(3) > 0) settle()
        }

        private fun add() {
            val signature = "t${++count}"
            val references = orders.filter { random.nextInt(3) == 0 }.map { it.reference }
            val final = random.nextInt(3) > 0
            val slot = count.toLong()
            var failed = false
            if (random.nextInt(3) == 0) {
                node.add(payment(signature, 10_000_000, references.take(1), slot = slot), final)
                payments[signature] = references.take(1).map { it.base58 } + MERCHANT_ATA.base58
            } else {
                failed = random.nextInt(4) == 0
                node.add(FakeTransaction(signature, extraKeys = references, slot = slot, failed = failed), final)
            }
            if (!failed) unread[signature] = (payments[signature] ?: references.map { it.base58 })
            if (!final) unfinalized += signature
            maybeHang(signature, 4, "a transaction")
        }

        private fun settle() {
            val signature = unfinalized.removeAt(random.nextInt(unfinalized.size))
            if (random.nextInt(5) == 0) {
                node.drop(signature)
                payments -= signature
                unread -= signature
            } else {
                node.finalize(signature)
                // The node finalizes, so a stored transfer has to be read a second time.
                maybeHang(signature, 8, "a second read")
            }
        }

        fun finalizeAll() {
            unfinalized.forEach(node::finalize)
            unfinalized.clear()
        }
    }

    private fun World.check(
        report: ScanReport,
        seed: Int,
    ) {
        val at = "seed $seed, scan $scan"
        assertTrue(silences <= 1, "$at waited for $silences unanswered requests")
        val known = report.transfers.map { it.signature.name }
        assertEquals(known.distinct(), known, at)
        val complete = orders.filter { it.id in report.completeOrderIds }.map { it.reference.base58 }.toSet()
        val hidden = unread.filterValues { listed -> listed.any { it in complete } }
        assertEquals(emptySet(), hidden.keys, "$at: a complete order has an unread transaction")
        val gone =
            report.transfers.filter { transfer ->
                transfer.confirmation != Confirmation.Finalized && transfer.signature.name !in payments &&
                    transfer.accountKeys.any { it.base58 in complete }
            }
        assertEquals(emptyList(), gone.map { it.signature.name }, "$at: a complete order counts a payment that is gone")
    }

    @Test
    fun `what answers becomes known whatever else never does`() =
        runTest(timeout = 5.minutes) {
            val hits = Hits()
            repeat(SEEDS) { seed ->
                val random = Random(seed)
                val world = World(random, hits, statusMayHang = seed % 2 != 0)
                val store = MemoryScanStore()
                val pageSize = random.nextInt(1, 6)
                val limited = FakeNode()
                limited.intercept = { method, _ ->
                    rateLimited(1).takeIf { method != "getGenesisHash" }
                }
                val fallbacks = if (seed % 2 == 0) listOf(limited) else emptyList()
                val client = RpcClient(Cluster.DEVNET, world.node, fallbacks)
                var scanner = Scanner(client, store, pageSize)

                suspend fun scan() {
                    world.scan++
                    world.silences = 0
                    world.check(scanner.scan(orders), seed)
                }
                repeat(ROUNDS) {
                    world.change()
                    if (random.nextInt(10) == 0) scanner = Scanner(client, store, pageSize)
                    scan()
                }
                world.finalizeAll()
                repeat(QUIET_SCANS) { scan() }

                val expected =
                    world.payments
                        .filter { (signature, listed) ->
                            !world.hangsForEver(signature) && listed.any { !world.hangsForEver(it) }
                        }.keys
                val report = scanner.scan(orders)
                val known = report.transfers.associate { it.signature.name to it.confirmation }
                assertEquals(emptySet(), expected - known.keys, "seed $seed: never found")
                // Only a status check can tell that a stored transfer is gone.
                if (!world.hangsForEver("getSignatureStatuses")) {
                    assertEquals(emptySet(), known.keys - world.payments.keys, "seed $seed: found but not on the chain")
                }
                val late = expected.filter { known[it] != Confirmation.Finalized }
                assertEquals(emptyList(), late, "seed $seed: never finalized")
            }
            hits.assertAll(
                "transaction nobody answered",
                "a transaction hangs for ever",
                "a transaction hangs for a while",
                "a second read hangs for ever",
                "reference hangs for ever",
                "token account hangs for ever",
                "status check hangs for ever",
                "status check hangs for a while",
            )
        }
}
