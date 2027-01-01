package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.rpc.RpcException
import kotlinx.coroutines.runBlocking
import org.junit.ClassRule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val FEE = 5_000L
private const val NO_ACCOUNT = "AccountNotFound"
private const val NO_FEE = "InsufficientFundsForFee"
private const val BELOW_RENT = """{"InsufficientFundsForRent":{"account_index":0}}"""
private const val NO_TOKEN_ACCOUNT = """{"InstructionError":[0,{"Custom":1}]}"""
private const val SHORT_OF_TOKENS = """{"InstructionError":[0,{"Custom":1}]}"""
private const val SHORT_OF_TOKENS_AFTER_CREATION = """{"InstructionError":[1,{"Custom":1}]}"""

/** What the node says when the wallet that signs a refund has too little SOL; see `RpcException.NodeError`. */
class FeePayerScenarioTest {
    private val rpc by lazy { network.node.client() }
    private val minimum by lazy { network.rent(0) }
    private val tokenAccount by lazy { network.rent(165) }

    @Test
    fun `a fee payer without enough SOL is told apart by the structured error`(): Unit =
        runBlocking {
            assertEquals(NO_ACCOUNT, refusal(createsAccount = false, lamports = 0))
            assertEquals(NO_FEE, refusal(createsAccount = false, lamports = FEE - 1))
            // Exactly the fee may empty the wallet; anything left must reach the rent minimum.
            assertEquals(null, refusal(createsAccount = false, lamports = FEE))
            assertEquals(BELOW_RENT, refusal(createsAccount = false, lamports = FEE + minimum - 1))
            assertEquals(null, refusal(createsAccount = false, lamports = FEE + minimum))
        }

    @Test
    fun `a fee payer that cannot also create the receiver's token account is told apart`(): Unit =
        runBlocking {
            assertEquals(NO_ACCOUNT, refusal(createsAccount = true, lamports = 0))
            assertEquals(NO_FEE, refusal(createsAccount = true, lamports = FEE - 1))
            assertEquals(NO_TOKEN_ACCOUNT, refusal(createsAccount = true, lamports = FEE))
            // Below the minimum already after the fee, so the node stops before the instructions.
            assertEquals(BELOW_RENT, refusal(createsAccount = true, lamports = minimum))
            assertEquals(NO_TOKEN_ACCOUNT, refusal(createsAccount = true, lamports = FEE + tokenAccount - 1))
            assertEquals(null, refusal(createsAccount = true, lamports = FEE + tokenAccount))
            assertEquals(BELOW_RENT, refusal(createsAccount = true, lamports = FEE + tokenAccount + 1))
            assertEquals(null, refusal(createsAccount = true, lamports = FEE + tokenAccount + minimum))
        }

    @Test
    fun `too few tokens are told by the index of the transfer instruction`(): Unit =
        runBlocking {
            val plenty = 10 * FEE + tokenAccount + minimum

            assertEquals(SHORT_OF_TOKENS, refusal(createsAccount = false, plenty, held = 4 * UNIT))
            assertEquals(SHORT_OF_TOKENS_AFTER_CREATION, refusal(createsAccount = true, plenty, held = 4 * UNIT))
        }

    /** The `transactionError` of sending a signed refund from a wallet holding [lamports]; null when accepted. */
    private suspend fun refusal(
        createsAccount: Boolean,
        lamports: Long,
        held: Long? = null,
    ): String? {
        val shop = Shop(network).open()
        val payer = network.wallet()
        network.fund(payer.address, network.usdc, 10 * UNIT)
        val receiver = Keypair().address
        if (!createsAccount) network.fund(receiver, network.usdc, 0)
        val order = shop.order("fee", "5")
        val paid = shop.pay(order, payer)
        val transfer = shop.scanFinalized(paid).transfer(paid)
        val five = TokenAmount.parse("5", network.usdc.decimals)
        val none = AlreadyRefunded(TokenAmount.parse("0", network.usdc.decimals))
        val refund = RefundBuilder(rpc).build(order, transfer, five, none, receiver)
        assertEquals(createsAccount, refund.createsTokenAccount)
        network.node.setLamports(shop.merchant.address, lamports)
        if (held != null) {
            // The shop spends part of what arrived after the refund was built.
            val spent = requireNotNull(network.balance(shop.merchant.address, network.usdc)) - held
            val mint = network.usdc.mint
            val move = Ix.transfer(shop.merchant.address, payer.address, mint, spent, network.usdc.decimals)
            network.send(listOf(move), payer, listOf(shop.merchant))
        }

        val sent = runCatching { rpc.sendTransaction(sign(refund.transaction, listOf(shop.merchant))) }

        val error = sent.exceptionOrNull() ?: return null
        assertIs<RpcException.NodeError>(error)
        assertEquals(-32002L, error.code, error.message)
        println("$createsAccount $lamports ${error.transactionError} | ${error.message?.lineSequence()?.first()}")
        return error.transactionError
    }

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
