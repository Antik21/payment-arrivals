package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.reconcile.ReconciliationResult
import io.github.antik21.arrivals.scan.CloseRefusal.Reason
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CloseTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store
    private val paid = fixture.order
    private val next = order(id = "order-2", seed = 40)

    private fun scanner(over: ScanStore = store) = Scanner(node.client(), over)

    private suspend fun seen(orders: List<PaymentOrder> = listOf(paid)): ReconciliationResult =
        Reconciler.reconcile(orders, scanner().stored(), START)

    private suspend fun after(): ReconciliationResult =
        Reconciler.reconcile(listOf(next), fixture.scan(listOf(next)), START)

    private fun ReconciliationResult.closedNames() = closedPayments.map { it.transfer.signature.name }

    /** Makes the next scan read every history again, as after an entry no version can read. */
    private fun readAgain() {
        store.entries["history:broken"] = "?"
    }

    @Test
    fun `the payment counted at closing never shows again, a further one does, under its order`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan(listOf(paid, next))
            val result = scanner().close(listOf(paid), seen())
            node.add(payment("twice", 10_000_000, slot = 101))
            readAgain()

            val later = after()

            assertEquals(CloseResult(listOf(paid), emptyList()), result)
            assertEquals(listOf("twice"), later.closedNames())
            assertEquals(listOf(paid.reference), later.closedPayments.flatMap { it.references })
            assertEquals(emptyList(), later.strayTransfers)
        }

    @Test
    fun `a further payment is settled by closing again with a result that shows it`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan()
            scanner().close(listOf(paid), seen())
            node.add(payment("twice", 10_000_000, slot = 101))
            assertEquals(listOf("twice"), after().closedNames())

            val again = scanner().close(listOf(paid), seen())

            assertEquals(listOf(paid), again.closed)
            readAgain()
            assertEquals(emptyList(), after().closedNames())
        }

    @Test
    fun `a result that saw the transfer only confirmed closes nothing, whatever it finalized as`() =
        runTest {
            for (landed in listOf(10_000_000L, 1_000_000L)) {
                store.entries.clear()
                node.replaceChain(listOf(payment("one", 10_000_000) to false))
                fixture.scan()
                val seen = seen()
                node.replaceChain(listOf(payment("one", landed, slot = 101) to true))
                fixture.scan()

                val result = scanner().close(listOf(paid), seen)

                assertEquals(listOf(CloseRefusal(paid, Reason.ResultOutOfDate)), result.refused, "$landed")
            }
        }

    @Test
    fun `a result that shows another amount than the store holds closes nothing`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan()
            val stored = scanner().stored()
            val more = stored.transfers.map { it.copy(amount = usdc("11")) }
            val other = ScanReport(more, emptySet(), emptyList())

            val result = scanner().close(listOf(paid), Reconciler.reconcile(listOf(paid), other, START))

            assertEquals(listOf(CloseRefusal(paid, Reason.ResultOutOfDate)), result.refused)
        }

    @Test
    fun `what was counted is remembered by the keys alone, whatever a later format writes`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan()
            scanner().close(listOf(paid), seen())
            store.entries.keys
                .toList()
                .forEach { store.entries[it] = """{"v":99}""" }

            assertEquals(emptyList(), after().closedNames())
        }

    @Test
    fun `closing again changes nothing`() =
        runTest {
            node.add(payment("one", 10_000_000))
            fixture.scan()
            val seen = seen()
            scanner().close(listOf(paid), seen)
            val entries = store.entries.toMap()

            assertEquals(CloseResult(listOf(paid), emptyList()), scanner().close(listOf(paid), seen))

            assertEquals(entries, store.entries.toMap())
        }

    /** Fails the write after [whole] ones, having applied [part] changes of it. */
    private fun failing(
        whole: Int,
        part: Int,
    ): ScanStore =
        object : ScanStore by store {
            private var writes = 0

            override suspend fun write(changes: Map<String, String?>) {
                if (writes++ < whole) return store.write(changes)
                store.write(changes.entries.take(part).associate { it.key to it.value })
                throw IOException("disk full")
            }
        }

    @Test
    fun `a close cut short at any change can be done again and loses nothing`() =
        runTest {
            for (whole in 0..1) {
                for (part in 0..3) {
                    store.entries.clear()
                    node.replaceChain(listOf(payment("one", 10_000_000) to true))
                    fixture.scan()
                    val seen = seen()

                    assertFailsWith<IOException> { scanner(failing(whole, part)).close(listOf(paid), seen) }
                    scanner().close(listOf(paid), seen)
                    readAgain()

                    assertEquals(emptyList(), after().closedNames(), "after $whole writes and $part changes")
                }
            }
        }

    @Test
    fun `an order with a transfer that is not finalized is not closed`() =
        runTest {
            node.add(payment("one", 10_000_000), final = false)
            fixture.scan(listOf(paid, next))
            val entries = store.entries.toMap()

            val result = scanner().close(listOf(paid, next), seen(listOf(paid, next)))

            assertEquals(CloseResult(listOf(next), listOf(CloseRefusal(paid, Reason.NotFinalized))), result)
            assertEquals(entries - "history:${next.reference}", store.entries.filterKeys { it in entries })
            assertEquals(false, store.entries.keys.any { it.startsWith("closed:${paid.reference}") })
        }

    @Test
    fun `a payment the result does not show yet keeps its order open`() =
        runTest {
            fixture.scan()
            val before = seen()
            node.add(payment("one", 10_000_000))
            fixture.scan()

            val refused = scanner().close(listOf(paid), before)
            val closed = scanner().close(listOf(paid), seen())

            assertEquals(listOf(CloseRefusal(paid, Reason.ResultOutOfDate)), refused.refused)
            assertEquals(listOf(paid), closed.closed)
        }

    @Test
    fun `a payment that vanished since the result keeps its order open, and its notice survives closing`() =
        runTest {
            node.add(payment("gone", 10_000_000), final = false)
            node.add(payment("later", 1, references = emptyList(), slot = 500))
            fixture.scan()
            val before = seen()
            node.drop("gone")
            node.finalizedSlot = 500
            fixture.scan()

            val refused = scanner().close(listOf(paid), before)
            val closed = scanner().close(listOf(paid), seen())

            assertEquals(listOf(CloseRefusal(paid, Reason.ResultOutOfDate)), refused.refused)
            assertEquals(listOf(paid), closed.closed)
            assertEquals(listOf("gone"), scanner().stored().disappeared.map { it.signature.name })

            // Kept and asked about: should it return, nobody has counted it.
            // Where it was, which the token account was read past: only its kept entry finds it.
            node.add(payment("gone", 10_000_000))
            assertEquals(listOf("gone"), after().closedNames())
        }

    @Test
    fun `closing one order keeps the notice about another`() =
        runTest {
            node.add(payment("both", 10_000_000, listOf(paid.reference, next.reference), slot = 10), final = false)
            node.finalizedSlot = 5
            fixture.scan(listOf(paid, next))
            node.drop("both")
            node.add(payment("later", 1, emptyList(), slot = 20))
            node.finalizedSlot = null
            fixture.scan(listOf(paid, next))

            assertEquals(listOf(paid), scanner().close(listOf(paid), seen(listOf(paid, next))).closed)

            assertEquals(listOf("both"), fixture.scan(listOf(next)).disappeared.map { it.signature.name })
        }

    @Test
    fun `a payment first read after its order closed shows under it, and closing again settles it`() =
        runTest {
            fixture.scan(listOf(paid, next))
            scanner().close(listOf(paid), seen(listOf(paid, next)))
            node.add(payment("late", 10_000_000, blockTime = START.epochSecond + 10_000))

            val later = after()
            assertEquals(listOf("late"), later.closedNames())
            assertEquals(emptyList(), later.strayTransfers)

            val again = scanner().close(listOf(paid), seen())
            assertEquals(listOf(paid), again.closed)
            assertEquals(listOf(paid), scanner().close(listOf(paid), seen()).closed)
            assertEquals(emptyList(), after().closedNames())
        }

    /** A third order keeps the token account read after both named ones are closed. */
    private suspend fun oneTransferNamingTwoClosedOrders(): suspend () -> ReconciliationResult {
        val third = order(id = "order-3", seed = 80)
        val all = listOf(paid, next, third)
        fixture.scan(all)
        scanner().close(listOf(paid, next), seen(all))
        node.add(payment("both", 10_000_000, listOf(paid.reference, next.reference)))
        return { Reconciler.reconcile(listOf(third), fixture.scan(listOf(third)), START) }
    }

    @Test
    fun `one transfer naming two closed orders is one entry, so one refund`() =
        runTest {
            val later = oneTransferNamingTwoClosedOrders()

            val entry = later().closedPayments.single()

            assertEquals(setOf(paid.reference, next.reference), entry.references)
            assertEquals("both", entry.transfer.signature.name)
        }

    @Test
    fun `closing either of the two orders again settles that entry`() =
        runTest {
            for (again in listOf(paid, next)) {
                store.entries.clear()
                node.replaceChain(emptyList())
                val later = oneTransferNamingTwoClosedOrders()
                later()

                assertEquals(listOf(again), scanner().close(listOf(again), seen(listOf(again))).closed)

                assertEquals(emptyList(), later().closedPayments, "closed ${again.id} again")
            }
        }

    @Test
    fun `closing both orders again settles that entry`() =
        runTest {
            val later = oneTransferNamingTwoClosedOrders()
            later()

            val both = listOf(paid, next)
            assertEquals(both, scanner().close(both, seen(both)).closed)

            assertEquals(emptyList(), later().closedPayments)
        }

    @Test
    fun `an order nothing arrived for closes`() =
        runTest {
            fixture.scan()

            assertEquals(listOf(paid), scanner().close(listOf(paid), seen()).closed)
        }

    @Test
    fun `an order the result does not know is a mistake of the caller`() =
        runTest {
            assertFailsWith<IllegalArgumentException> { scanner().close(listOf(paid), seen(listOf(next))) }
        }
}
