package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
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

private const val SEEDS = 300

// Every schedule that ever broke an invariant of ADR 0025; run them whatever the number above.
private val FAILED_ONCE =
    listOf(533, 991, 1211, 1561, 2667, 2783, 2915, 2960) + listOf(41, 50, 129, 220, 294, 402) +
        listOf(687, 3060, 3445, 4629, 5302, 8943)
private const val ROUNDS = 14
private const val STEADY_SCANS = 300

/**
 * Two or three nodes that differ in how much history they keep, how far behind they are and which fork they are
 * on, and that fail, all of it from the first scan on. Then one of them holds still, if only for a page of
 * history a scan: one with the whole history while the others go on as before, or one with less of it while the
 * others are gone for good.
 */
class FailoverPropertyTest {
    private val orders = listOf(order(), order(id = "order-2", seed = 40))

    @Test
    fun `nothing unread looks unpaid and one steady node is enough to find everything`() =
        runTest(timeout = 5.minutes) {
            val hits = Hits()
            (((0 until SEEDS) + FAILED_ONCE).distinct()).forEach { seed ->
                val random = Random(seed)
                val chain = TestChain(random, orders)
                val nodes = List(random.nextInt(2, 4)) { UnsteadyNode(chain, random, hits) }
                val store = MemoryScanStore()
                val client = RpcClient(Cluster.DEVNET, nodes[0].node, nodes.drop(1).map { it.node })
                val pageSize = random.nextInt(1, 4)
                var scanner = Scanner(client, store, pageSize)

                repeat(ROUNDS) {
                    chain.grow()
                    nodes.forEach {
                        it.change()
                        it.newScan()
                    }
                    check(scanner.scan(orders), chain, seed)
                    if (random.nextInt(8) == 0) scanner = Scanner(client, store, pageSize)
                }
                chain.settle()
                nodes.forEach { it.change() }
                val steady = nodes[random.nextInt(nodes.size)]
                val from = chain.payments.random(random).takeIf { random.nextInt(3) == 0 }
                steady.holdStill(from)
                if (from != null) {
                    hits.hit("only a short history is left")
                    nodes.filter { it !== steady }.forEach { it.die() }
                }
                var report: ScanReport? = null
                repeat(STEADY_SCANS) {
                    nodes.forEach { it.newScan() }
                    val next = scanner.scan(orders).also { check(it, chain, seed) }
                    report = next
                }
                // Whether one scan can vouch for an order depends on the node's share; every read must end though.
                if (from ==
                    null
                ) {
                    assertEquals(emptyList(), store.histories.values.flatMap { it.gaps }, "seed $seed")
                }
                val finalized = report!!.transfers.filter { it.confirmation == Confirmation.Finalized }
                assertEquals(
                    emptySet(),
                    // What was before the orders need not be read.
                    chain.payments
                        .filter { it.time > START.epochSecond && it.slot >= (from?.slot ?: 0) }
                        .map { it.signature }
                        .toSet() -
                        finalized.map { it.signature.name }.toSet(),
                    "seed $seed: never found",
                )
            }
            hits
                .assertAll(
                    "short history",
                    "behind",
                    "fork",
                    "429",
                    "503",
                    "401",
                    "silent",
                    "only a short history is left",
                    "a few pages a scan",
                )
        }

    private fun check(
        report: ScanReport,
        chain: TestChain,
        seed: Int,
    ) {
        val real = chain.payments.associateBy { it.signature }
        report.transfers.filter { it.confirmation == Confirmation.Finalized }.forEach {
            val payment = real.getValue(it.signature.name)
            assertEquals(payment.slot, it.slot, "seed $seed: ${it.signature.name} finalized in a block it is not in")
            assertEquals(payment.units, it.amount.baseUnits.toLong(), "seed $seed: ${it.signature.name}")
        }
        val known =
            report.transfers
                .filter { it.confirmation != Confirmation.Dropped }
                .map { it.signature.name }
                .toSet()
        val result =
            Reconciler.reconcile(orders, report, START.plusSeconds(10_000))
        orders.forEach { order ->
            // A node may honestly be behind by the newest payments, never by older ones.
            val old = chain.old.filter { order.reference in it.references }.map { it.signature }
            val status = result.orders.getValue(order.id).status
            if (order.id in report.completeOrderIds) {
                assertEquals(emptyList(), old - known, "seed $seed: ${order.id} is complete without these")
            }
            if (status == OrderStatus.AwaitingPayment || status == OrderStatus.Expired) {
                // A payment naming both orders is credited to neither.
                val own = chain.old.filter { it.references == listOf(order.reference) }
                assertTrue(
                    own.isEmpty(),
                    "seed $seed: ${order.id} is $status, paid by ${own.map { it.signature }}",
                )
            }
        }
    }
}
