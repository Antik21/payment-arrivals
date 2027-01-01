package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

class ScannerTrafficTest {
    /** One transfer lands between the finalized slot being asked and the account being listed, in every scan. */
    @Test
    fun `steady traffic costs a scan only what is new`() =
        runTest {
            for (history in listOf(5, 600)) {
                val node = FakeNode()
                var slot = 0L

                fun other() = payment("x${++slot}", 1, emptyList(), slot = slot, blockTime = START.epochSecond + slot)
                repeat(history) { node.add(other()) }
                var pending = false
                node.intercept = { method, first ->
                    if (method == "getSignaturesForAddress" && first == MERCHANT_ATA.base58 && pending) {
                        pending = false
                        node.add(other())
                        node.finalizedSlot = slot
                    }
                    null
                }
                val scanner = Scanner(node.client(), MemoryScanStore(), 100)
                node.finalizedSlot = slot
                repeat(4) { scanner.scan(listOf(order())) }

                repeat(100) {
                    pending = true
                    node.calls.clear()
                    scanner.scan(listOf(order()))
                    val read = node.count("getTransaction")
                    assertTrue(read <= 3, "history=$history scan=$it read $read transactions for one new transfer")
                }
            }
        }
}
