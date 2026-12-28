package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.logic.SendFailure
import io.github.antik21.arrivals.sample.logic.sendFailure
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FIRST_CUSTOM_ONE = """{"InstructionError":[0,{"Custom":1}]}"""

/** Told apart by what the node's answer is made of; its English message says nothing. */
class SendFailureTest {
    private data class Case(
        val error: String?,
        val creates: Boolean,
        val expected: SendFailure,
    )

    private fun both(
        error: String?,
        expected: SendFailure,
    ) = listOf(Case(error, false, expected), Case(error, true, expected))

    private val refusals =
        both("AccountNotFound", SendFailure.NoSolForFee) +
            both("InvalidAccountForFee", SendFailure.NoSolForFee) +
            both("InsufficientFundsForFee", SendFailure.NoSolForFee) +
            both("""{"InsufficientFundsForRent":{"account_index":0}}""", SendFailure.NoSolForFee) +
            both("""{ "InsufficientFundsForRent": { "account_index": 0 } }""", SendFailure.NoSolForFee) +
            both("""{"InsufficientFundsForRent":{"account_index":1}}""", SendFailure.Refused) +
            Case(FIRST_CUSTOM_ONE, true, SendFailure.NoSolForFee) +
            Case(FIRST_CUSTOM_ONE, false, SendFailure.NotEnoughTokens) +
            Case("""{"InstructionError":[1,{"Custom":1}]}""", true, SendFailure.NotEnoughTokens) +
            Case("""{"InstructionError":[1,{"Custom":1}]}""", false, SendFailure.Refused) +
            both("""{"InstructionError":[2,{"Custom":1}]}""", SendFailure.Refused) +
            both("""{"InstructionError":[0,{"Custom":17}]}""", SendFailure.Refused) +
            both("""{"InstructionError":[0,"InvalidAccountData"]}""", SendFailure.Refused) +
            both("BlockhashNotFound", SendFailure.Refused) +
            both("{not json", SendFailure.Refused) +
            // The node has it already, or said nothing about the transaction.
            both("AlreadyProcessed", SendFailure.Unconfirmed) +
            both(null, SendFailure.Unconfirmed)

    @Test
    fun aRefusalIsNamedByItsStructure() {
        for (case in refusals) {
            // A message that would mislead a search in the text.
            val error = RpcException.NodeError(-32002, "insufficient funds for fee", case.error)
            assertEquals(case.expected, error.sendFailure(case.creates), "$case")
        }
    }

    @Test
    fun onlyARefusalWithItsReasonSaysTheNodeDidNotTakeIt() {
        fun of(error: RpcException) = error.sendFailure(createsTokenAccount = false)

        assertEquals(SendFailure.Unconfirmed, of(RpcException.Unreachable("timeout")))
        assertEquals(SendFailure.Unconfirmed, of(RpcException.Unreachable("gateway", status = 504)))
        assertEquals(SendFailure.Unconfirmed, of(RpcException.RateLimited(null)))
        assertEquals(SendFailure.Unconfirmed, of(RpcException.Malformed("odd")))
        assertEquals(SendFailure.Unconfirmed, of(RpcException.NodeError(-32603, "Internal error")))
    }
}
