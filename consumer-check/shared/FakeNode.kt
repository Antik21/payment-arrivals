package consumer

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.rpc.RpcTransport

/** A node that knows one finalized payment. */
class FakeNode(
    private val reference: Address,
    private val payer: Address,
    private val payerAccount: Address,
    private val merchant: Address,
    private val merchantAccount: Address,
    private val mint: Address,
    private val units: Long,
    private val blockTime: Long,
) : RpcTransport {
    private val signature = "5".repeat(87) + "1"

    /** What a server needs to answer as this node does. */
    val query: String get() = "reference=$reference&units=$units&blockTime=$blockTime"

    override suspend fun post(body: String): RpcHttpResponse {
        val method = requireNotNull(Regex("\"method\":\"(\\w+)\"").find(body)).groupValues[1]
        val result =
            when (method) {
                "getGenesisHash" -> "\"${Cluster.DEVNET.genesisHash}\""
                "getSignaturesForAddress" -> listing(body)
                "getTransaction" -> transaction()
                "getFirstAvailableBlock" -> "0"
                "getBlockTime" -> "${blockTime - 86_400}"
                "getSlot" -> "5000"
                "getEpochInfo" -> """{"absoluteSlot":5000,"blockHeight":1000}"""
                "getSignatureStatuses" -> """{"context":{"slot":5000},"value":[null]}"""
                "getAccountInfo" -> """{"value":null}"""
                "getLatestBlockhash" -> """{"value":{"blockhash":"$BLOCKHASH","lastValidBlockHeight":4200}}"""
                else -> error("Unexpected $method")
            }
        return RpcHttpResponse(200, """{"jsonrpc":"2.0","id":1,"result":$result}""")
    }

    private fun listing(body: String): String {
        val paid = listOf(reference, merchantAccount).any { "\"$it\"" in body }
        // Nothing is older or newer than the one signature.
        if (!paid || "\"$signature\"" in body) return "[]"
        return """[{"signature":"$signature","slot":100,"err":null,"memo":null,"blockTime":$blockTime,""" +
            """"transactionIndex":0,"confirmationStatus":"finalized"}]"""
    }

    private fun transaction(): String {
        val keys = listOf(payer, payerAccount, merchantAccount, reference, merchant)
        val accounts =
            keys.joinToString(",") { """{"pubkey":"$it","signer":${it == payer},"source":"transaction"}""" }
        val lamports = keys.joinToString(",") { "0" }
        val before = balances(1_000_000_000, 0)
        val after = balances(1_000_000_000 - units, units)
        return """{"slot":100,"blockTime":$blockTime,"meta":{"err":null,"innerInstructions":[],""" +
            """"preBalances":[$lamports],"postBalances":[$lamports],""" +
            """"preTokenBalances":$before,"postTokenBalances":$after},""" +
            """"transaction":{"signatures":["$signature"],"message":{"instructions":[],"accountKeys":[$accounts]}}}"""
    }

    private fun balances(
        paid: Long,
        received: Long,
    ): String = "[${balance(1, payer, paid)},${balance(2, merchant, received)}]"

    private fun balance(
        index: Int,
        owner: Address,
        amount: Long,
    ): String =
        """{"accountIndex":$index,"mint":"$mint","owner":"$owner",""" +
            """"uiTokenAmount":{"amount":"$amount","decimals":6}}"""

    private companion object {
        const val BLOCKHASH = "EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N"
    }
}
