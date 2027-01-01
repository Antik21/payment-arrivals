package io.github.antik21.arrivals

import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcTransport
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SECRET = "S3CRET"

class ReviewedSurfaceTest {
    @Test
    fun `a store written on one cluster is neither read nor changed on another`() =
        runTest {
            val node = FakeNode()
            val store = MemoryScanStore()
            val order = order()
            node.add(payment("paid", 10_000_000))
            Scanner(node.client(), store).scan(listOf(order))
            val stored = store.entries.toMap()
            val other = Cluster("other", "https://localhost:1", "5eykt4UsFv8P8NJdTREpY1vzqKqZKvdpKuc147dw2N9d")
            val elsewhere = FakeNode().apply { genesis = other.genesisHash }
            val scanner = Scanner(RpcClient(other, elsewhere), store)

            assertFails { scanner.stored() }
            assertFails { scanner.scan(listOf(order)) }

            assertEquals(stored, store.entries)
            assertTrue(elsewhere.calls.isEmpty())
        }

    @Test
    fun `nothing a foreign transport says reaches an exception`() =
        runTest {
            val transport =
                RpcTransport {
                    throw IOException("Failed to connect to https://host/?api-key=$SECRET", IOException(SECRET))
                }
            val rpc = RpcClient(Cluster.DEVNET, transport)

            val failures = rpc.checkNodes().filterNotNull()
            val report = ScanReport(emptyList(), emptySet(), failures = failures)

            val printed = report.toString() + failures.single().stackTraceToString()
            assertFalse(SECRET in printed, printed)
            assertTrue("IOException" in printed, printed)
        }

    @Test
    fun `refused input is not repeated in the message`() {
        val pasted = "4".repeat(87)
        val refusals =
            listOf(
                assertFails { Address(pasted) },
                assertFails { TokenAmount.parse(pasted + "x", 6) },
                assertFails {
                    io.github.antik21.arrivals.request.TransferRequest
                        .parse("solana:$pasted")
                },
                assertFails {
                    io.github.antik21.arrivals.request.TransferRequest
                        .parse("solana:$MERCHANT?amount=$pasted.")
                },
                assertFails {
                    io.github.antik21.arrivals.request.TransferRequest
                        .parse("solana:$MERCHANT?$pasted=1&$pasted=2")
                },
                assertFails { Cluster("x", "https://localhost", pasted) },
            )

        refusals.forEach { assertFalse(pasted in it.message.orEmpty(), it.message.orEmpty()) }
    }
}
