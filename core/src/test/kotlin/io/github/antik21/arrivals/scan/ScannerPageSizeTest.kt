package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.rpc.TOO_LARGE
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

private const val HISTORY = "getSignaturesForAddress"

/** A page over the size limit is asked for in smaller ones, whatever another node answers meanwhile. */
class ScannerPageSizeTest {
    private val full = FakeNode()
    private val short = FakeNode()
    private val order = order()

    private fun pay(
        signature: String,
        slot: Long,
    ) = payment(signature, 1, listOf(order.reference), slot = slot)

    @Test
    fun `a page too large to take is asked for in smaller ones`() =
        runTest {
            val node = FakeNode()
            (1L..20).forEach { node.add(pay("p$it", it)) }
            node.intercept = { method, _ ->
                val limit =
                    node.requests
                        .last()["params"]
                        ?.jsonArray
                        ?.getOrNull(1)
                        ?.jsonObject
                        ?.get("limit")
                if (method == HISTORY && limit!!.jsonPrimitive.int > 3) {
                    throw RpcException.Malformed("$TOO_LARGE: by this node's measure")
                } else {
                    null
                }
            }

            val report = Scanner(node.client(), MemoryScanStore(), 100).scan(listOf(order))

            assertEquals(20, report.transfers.size)
            assertEquals(setOf(order.id), report.completeOrderIds)
        }

    @Test
    fun `a page too large on one node is asked for smaller though the other refuses`() =
        runTest {
            listOf(429, 503).forEach { refusal ->
                (1L..20).forEach { full.add(pay("p$it", it)) }
                tooLargeAbove(full, 3)
                short.intercept =
                    { method, _ -> RpcHttpResponse(refusal, "", Duration.ofSeconds(1)).takeIf { method == HISTORY } }

                val report =
                    Scanner(RpcClient(Cluster.DEVNET, full, listOf(short)), MemoryScanStore(), 100)
                        .scan(listOf(order))

                assertEquals(20, report.transfers.size, "$refusal")
                assertEquals(emptyList(), report.failures)
                full.replaceChain(emptyList())
            }
        }

    private fun tooLargeAbove(
        node: FakeNode,
        most: Int,
    ) {
        node.intercept = { method, _ ->
            val options =
                node.requests
                    .last()["params"]
                    ?.jsonArray
                    ?.getOrNull(1)
            val limit =
                options
                    ?.jsonObject
                    ?.get("limit")
                    ?.jsonPrimitive
                    ?.int
            if (method == HISTORY && limit!! > most) {
                throw RpcException.Malformed("$TOO_LARGE: by this node's measure")
            }
            null
        }
    }
}
