package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SignatureStatusTest {
    private val node = FakeNode()
    private val client = node.client()

    @Test
    fun `reads the finalized block height`() =
        runTest {
            node.blockHeight = 4_321

            assertEquals(4_321, client.blockHeight())
            assertEquals(
                """[{"commitment":"finalized"}]""",
                node.requests.last()["params"].toString(),
            )
        }

    @Test
    fun `tells unknown, pending, finalized and failed apart`() =
        runTest {
            node.add(FakeTransaction("pending"), final = false)
            node.add(FakeTransaction("done"))
            node.add(FakeTransaction("failed", failed = true))
            node.add(FakeTransaction("failing", failed = true), final = false)

            assertEquals(SignatureStatus.Unknown, client.signatureStatus("absent"))
            assertEquals(SignatureStatus.Pending, client.signatureStatus("pending"))
            assertEquals(SignatureStatus.Finalized, client.signatureStatus("done"))
            assertEquals(SignatureStatus.Failed, client.signatureStatus("failed"))
            // Another fork can still execute it successfully, so it must not allow a second refund.
            assertEquals(SignatureStatus.Pending, client.signatureStatus("failing"))
        }

    @Test
    fun `a node behind the block height cannot call a signature unknown`() =
        runTest {
            node.add(FakeTransaction("done", slot = 500))
            client.blockHeight()
            node.lagging = { method, _ -> method == "getSignatureStatuses" }

            val error = assertFailsWith<RpcException.NodeError> { client.signatureStatus("done") }

            assertEquals(-32016L, error.code)
        }

    @Test
    fun `asks nothing of another cluster`() =
        runTest {
            node.genesis = "other"

            assertFailsWith<RpcException.WrongCluster> { client.blockHeight() }
            assertFailsWith<RpcException.WrongCluster> { client.signatureStatus("a") }
            assertEquals(0, node.count("getEpochInfo") + node.count("getSignatureStatuses"))
        }

    @Test
    fun `a malformed status is never unknown`() =
        runTest {
            listOf(
                """{}""",
                """{"context":{"slot":1}}""",
                """{"context":{"slot":1},"value":[]}""",
                """{"context":{"slot":1},"value":[{}]}""",
                """{"context":{"slot":1},"value":["finalized"]}""",
                """{"value":[null]}""",
            ).forEach { result ->
                node.intercept = { method, _ ->
                    RpcHttpResponse(200, """{"result":$result}""").takeIf { method == "getSignatureStatuses" }
                }

                assertFailsWith<RpcException.Malformed>(result) { client.signatureStatus("a") }
            }
        }
}
