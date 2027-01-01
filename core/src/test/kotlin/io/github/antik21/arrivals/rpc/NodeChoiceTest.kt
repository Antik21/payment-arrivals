package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.rateLimited
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val STATUSES = "getSignatureStatuses"
private const val SEND = "sendTransaction"

/** The calls that decide what happened to money, with two nodes. */
class NodeChoiceTest {
    private val first = FakeNode()
    private val second = FakeNode()
    private val client = RpcClient(Cluster.DEVNET, first, listOf(second))

    private val signed = byteArrayOf(1) + ByteArray(64) { 7 } + byteArrayOf(1, 2, 3)
    private val signature = transactionSignature(signed)

    private fun FakeNode.silentFor(method: String) {
        intercept = { asked, _ -> if (asked == method) throw IOException("timeout") else null }
    }

    private fun FakeNode.on(
        method: String,
        response: RpcHttpResponse,
    ) {
        intercept = { asked, _ -> response.takeIf { asked == method } }
    }

    private fun accepted() = FakeNode.answer(kotlinx.serialization.json.JsonPrimitive(signature.base58))

    @Test
    fun `height and status come from one node, and the whole question starts again on the other`() =
        runTest {
            first.blockHeight = 5_000
            second.blockHeight = 100
            first.silentFor(STATUSES)

            val outcome = client.transactionOutcome(signature, lastValidBlockHeight = 4_900)

            // The first node's height with the second's silence about the signature would read as never landed.
            assertEquals(TransactionOutcome.StillPossible, outcome)
            assertEquals(1, second.count("getEpochInfo"))
        }

    @Test
    fun `a node that is behind cannot turn a doubt into never landed`() =
        runTest {
            first.silentFor("getEpochInfo")
            second.blockHeight = 5_000
            // The node's own tip, far ahead of the slot its lagging backend answers about.
            second.add(FakeTransaction("tip", slot = 10_000))
            second.lagging = { method, _ -> method == STATUSES }

            assertEquals(TransactionOutcome.StillPossible, client.transactionOutcome(signature, 4_900))
        }

    @Test
    fun `the same bytes go to the next node when one does not answer`() =
        runTest {
            first.silentFor(SEND)
            second.on(SEND, accepted())

            assertEquals(signature, client.sendTransaction(signed))

            val sent = second.requests.single { it.getValue("method").toString() == "\"$SEND\"" }
            assertEquals(true, Base64.getEncoder().encodeToString(signed) in sent.toString())
        }

    @Test
    fun `a refusal after silence still reads as maybe sent`() =
        runTest {
            listOf(
                FakeNode.rpcError(-32002, "Blockhash not found"),
                FakeNode.rpcError(-32005, "Node is unhealthy"),
                rateLimited(1),
            ).forEach { refusal ->
                val client = RpcClient(Cluster.DEVNET, first, listOf(second))
                first.silentFor(SEND)
                second.on(SEND, refusal)

                assertFailsWith<RpcException.Unreachable> { client.sendTransaction(signed) }
            }
        }

    @Test
    fun `a refusal of the transaction itself is not shopped around`() =
        runTest {
            first.on(SEND, FakeNode.rpcError(-32002, "Transaction simulation failed"))

            assertFailsWith<RpcException.NodeError> { client.sendTransaction(signed) }

            assertEquals(0, second.count(SEND))
        }

    @Test
    fun `when no node answers the rate limit is what the caller hears`() =
        runTest {
            first.silentFor("getEpochInfo")
            second.on("getEpochInfo", rateLimited(9))

            val error = assertFailsWith<RpcException.RateLimited> { client.transactionOutcome(signature, 1) }

            assertEquals(9, error.retryAfter?.seconds)
        }
}
