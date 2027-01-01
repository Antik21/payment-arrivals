package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.payment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScannerNoticeTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store

    private fun ScanReport.gone() = disappeared.map { it.signature.name }

    /** A payment seen when only confirmed, which the chain then has nothing of. */
    private suspend fun vanish() {
        node.add(payment("gone", 10_000_000), final = false)
        node.add(payment("later", 1, references = emptyList(), slot = 500))
        fixture.scan()
        node.drop("gone")
        node.finalizedSlot = 500
    }

    @Test
    fun `a payment that vanished is reported by every scan until it is acknowledged`() =
        runTest {
            vanish()

            assertEquals(listOf("gone"), fixture.scan().gone())
            assertEquals(listOf("gone"), fixture.scan().gone())
            val scanner = Scanner(node.client(), store)
            assertEquals(listOf("gone"), scanner.stored().gone())

            scanner.acknowledge(scanner.stored().disappeared)

            assertEquals(emptyList(), fixture.scan().gone())
            assertEquals(emptyList(), scanner.stored().gone())
        }

    @Test
    fun `a scan cancelled after its write loses no notice`() =
        runTest {
            vanish()
            val cancelled =
                object : ScanStore by store {
                    override suspend fun write(changes: Map<String, String?>) {
                        store.write(changes)
                        throw CancellationException("screen closed")
                    }
                }

            assertFailsWith<CancellationException> { Scanner(node.client(), cancelled).scan(listOf(fixture.order)) }

            assertEquals(listOf("gone"), fixture.scan().gone())
        }

    @Test
    fun `a payment that returns takes its notice back`() =
        runTest {
            vanish()
            fixture.scan()

            node.add(payment("gone", 10_000_000, slot = 501))
            node.finalizedSlot = 501
            val report = fixture.scan()

            assertEquals(emptyList(), report.gone())
            assertEquals(true, report.transfers.any { it.signature.name == "gone" })
        }
}
