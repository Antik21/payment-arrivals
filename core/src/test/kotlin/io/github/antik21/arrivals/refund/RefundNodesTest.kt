package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** One refund or search is several questions; a node that was silent must cost its timeout once. */
class RefundNodesTest {
    private val silent = FakeNode().apply { intercept = { _, _ -> throw IOException("timeout") } }
    private val other = FakeNode()
    private val client = RpcClient(Cluster.DEVNET, silent, listOf(other))

    private fun FakeNode.fails(failing: String) {
        intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == failing } }
    }

    @Test
    fun `building a refund asks a silent node once`() =
        runTest {
            other.fails("getLatestBlockhash")

            assertFailsWith<RpcException.Unreachable> {
                RefundBuilder(client).build(ORDER, PAYMENT, usdc("1"), AlreadyRefunded(usdc("0")), null)
            }

            assertEquals(1, silent.calls.size)
        }

    @Test
    fun `searching for a refund asks a silent node once`() =
        runTest {
            other.add(sent("first"))
            other.fails("getTransaction")

            val query = SentRefundQuery(MERCHANT, USDC, PAYER, usdc("2.5"), MEMO, START, emptySet())
            runCatching { RefundFinder(client).find(query) }

            assertEquals(1, silent.calls.size)
        }
}
