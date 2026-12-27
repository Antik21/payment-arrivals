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
    fun `tells absent, pending, finalized and failed apart`() =
        runTest {
            node.add(FakeTransaction("pending"), final = false)
            node.add(FakeTransaction("done"))
            node.add(FakeTransaction("failed", failed = true))
            node.add(FakeTransaction("failing", failed = true), final = false)

            val answer = client.signatureStatuses(listOf("absent", "pending", "done", "failed", "failing"))

            // A failure that is not final can still succeed on another fork.
            val expected =
                listOf(
                    null,
                    SignatureStatus.Pending,
                    SignatureStatus.Finalized,
                    SignatureStatus.Failed,
                    SignatureStatus.Pending,
                )
            assertEquals(expected, answer.statuses.map { it?.status })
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

                assertFailsWith<RpcException.Malformed>(result) { client.signatureStatuses(listOf("a")) }
            }
        }
}
