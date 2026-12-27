package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val LAST_VALID = 1_000L
private const val SLOT = 9_000L

class TransactionOutcomeTest {
    private val node = FakeNode().apply { add(FakeTransaction("tip", slot = SLOT)) }

    private suspend fun outcome(
        signature: String = "refund",
        height: Long,
    ): TransactionOutcome {
        node.blockHeight = height
        return node.client().transactionOutcome(signature, LAST_VALID)
    }

    /** The node that answers about the signature stands [ahead] slots past the one that gave the height. */
    private suspend fun absentSeenFrom(
        ahead: Long,
        height: Long,
    ): TransactionOutcome {
        node.intercept = { method, _ ->
            val body = """{"context":{"slot":${SLOT + ahead}},"value":[null]}"""
            FakeNode.answer(Json.parseToJsonElement(body)).takeIf { method == "getSignatureStatuses" }
        }
        return outcome(height = height)
    }

    @Test
    fun `an absent signature stays possible until no block can take it`() =
        runTest {
            assertEquals(TransactionOutcome.StillPossible, outcome(height = LAST_VALID - 10))
            assertEquals(TransactionOutcome.StillPossible, outcome(height = LAST_VALID + 1))
            assertEquals(TransactionOutcome.DidNotLand, outcome(height = LAST_VALID + 2))
        }

    @Test
    fun `an absence proves nothing once a status may have left the cache`() =
        runTest {
            assertEquals(TransactionOutcome.DidNotLand, outcome(height = LAST_VALID + 140))
            assertEquals(TransactionOutcome.Undetermined, outcome(height = LAST_VALID + 141))
            assertEquals(TransactionOutcome.Undetermined, outcome(height = LAST_VALID + 4_000_000))
        }

    @Test
    fun `finalized success and failure are known at any time`() =
        runTest {
            node.add(FakeTransaction("done", slot = SLOT))
            node.add(FakeTransaction("failed", slot = SLOT, failed = true))

            for (height in listOf(LAST_VALID - 10, LAST_VALID + 4_000_000)) {
                assertEquals(TransactionOutcome.Landed, outcome("done", height))
                assertEquals(TransactionOutcome.Failed, outcome("failed", height))
            }
        }

    @Test
    fun `a transaction that is only confirmed is still possible`() =
        runTest {
            node.add(FakeTransaction("refund", slot = SLOT), final = false)

            assertEquals(TransactionOutcome.StillPossible, outcome(height = LAST_VALID - 10))
        }

    @Test
    fun `an answer from a node behind the last landing block proves nothing`() =
        runTest {
            val height = LAST_VALID + 50

            assertEquals(TransactionOutcome.DidNotLand, absentSeenFrom(ahead = -48, height = height))
            assertEquals(TransactionOutcome.Undetermined, absentSeenFrom(ahead = -49, height = height))
        }

    @Test
    fun `an answer from a node far ahead proves nothing`() =
        runTest {
            val height = LAST_VALID + 50

            assertEquals(TransactionOutcome.DidNotLand, absentSeenFrom(ahead = 90, height = height))
            assertEquals(TransactionOutcome.Undetermined, absentSeenFrom(ahead = 91, height = height))
        }

    @Test
    fun `asks for a finalized answer with history search`() =
        runTest {
            outcome(height = LAST_VALID)

            assertEquals(
                """[["refund"],{"searchTransactionHistory":true,"commitment":"finalized"}]""",
                node.requests.last()["params"].toString(),
            )
        }

    @Test
    fun `an unreadable node is an error, not an outcome`() =
        runTest {
            for (failing in listOf("getEpochInfo", "getSignatureStatuses")) {
                node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == failing } }

                assertFailsWith<RpcException.Unreachable>(failing) { outcome(height = LAST_VALID + 2) }
            }
        }

    @Test
    fun `another cluster gives no outcome`() =
        runTest {
            node.genesis = Cluster.DEVNET.genesisHash.reversed()

            assertFailsWith<RpcException.WrongCluster> { outcome(height = LAST_VALID + 2) }
        }

    @Test
    fun `a transaction the node sees is possible even after expiry`() =
        runTest {
            node.statusIgnoresCommitment = true
            node.add(FakeTransaction("refund", slot = SLOT), final = false)

            for (height in listOf(LAST_VALID + 50, LAST_VALID + 4_000_000)) {
                assertEquals(TransactionOutcome.StillPossible, outcome(height = height), "$height")
            }
        }
}
