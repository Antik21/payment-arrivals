package io.github.antik21.arrivals

import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.rpc.RpcTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** An in-memory node with the paging, finality and error behaviour of a real one. */
internal class FakeNode : RpcTransport {
    private val chain = mutableListOf<FakeTransaction>()
    private val finalized = mutableSetOf<String>()
    private val indexes = mutableMapOf<FakeTransaction, Int>()
    private var tip = 0L

    var genesis = Cluster.DEVNET.genesisHash
    var finalizedSlot: Long? = null
    var pageCap = Int.MAX_VALUE
    var blockHeight = 1_000L

    /** As validators up to 4.1 do: statuses come from the processed bank whatever is asked. */
    var statusIgnoresCommitment = false
    val calls = mutableListOf<Pair<String, String>>()
    val requests = mutableListOf<JsonObject>()
    val accounts = mutableMapOf<Address, JsonObject>()

    /** Return a response to answer instead of the node, or null to let it through. */
    var intercept: (method: String, first: String) -> RpcHttpResponse? = { _, _ -> null }

    /** Matching requests reach a backend at slot zero, which has no history yet. */
    var lagging: (method: String, options: JsonObject) -> Boolean = { _, _ -> false }

    fun client(): RpcClient = RpcClient(Cluster.DEVNET, this)

    /** Adds a transaction newer than all earlier ones. */
    fun add(
        transaction: FakeTransaction,
        final: Boolean = true,
    ) {
        chain += transaction
        indexes[transaction] = transaction.transactionIndex ?: chain.size
        tip = maxOf(tip, transaction.listedSlot)
        if (final) finalized += transaction.signature
    }

    fun drop(signature: String) {
        chain.removeAll { it.signature == signature }
        finalized -= signature
    }

    fun finalize(signature: String) {
        finalized += signature
    }

    fun count(method: String): Int = calls.count { it.first == method }

    override suspend fun post(body: String): RpcHttpResponse {
        val request = Json.parseToJsonElement(body).jsonObject
        val method = request.getValue("method").jsonPrimitive.content
        val params = request.getValue("params").jsonArray
        val first = (params.firstOrNull() as? JsonPrimitive)?.content.orEmpty()
        calls += method to first
        requests += request
        intercept(method, first)?.let { return it }
        val options = params.lastOrNull() as? JsonObject ?: JsonObject(emptyMap())
        val isFinalized = options.text("commitment") == "finalized"
        val lags = lagging(method, options)
        val slot =
            when {
                lags -> 0L
                isFinalized -> finalizedSlot ?: tip
                else -> tip
            }
        val minimum = options["minContextSlot"]?.jsonPrimitive?.long ?: 0
        if (minimum > slot) return rpcError(-32016, "Minimum context slot has not been reached")
        return when (method) {
            "getGenesisHash" -> {
                answer(JsonPrimitive(genesis))
            }

            "getSignaturesForAddress" -> {
                if (lags) {
                    options.text("until")?.let { rpcError(-32020, "Transaction $it not found") }
                        ?: answer(JsonArray(emptyList()))
                } else {
                    signatures(
                        Address(first),
                        options,
                    )
                }
            }

            "getTransaction" -> {
                answer(chain.firstOrNull { it.signature == first }?.json() ?: JsonNull)
            }

            "getEpochInfo" -> {
                answer(epochInfo(slot))
            }

            "getSignatureStatuses" -> {
                val searched = options["searchTransactionHistory"]?.jsonPrimitive?.boolean == true
                val signatures = params.first().jsonArray.map { it.jsonPrimitive.content }
                answer(
                    statuses(
                        signatures.map { it.takeIf { searched && !lags } },
                        slot,
                        isFinalized && !statusIgnoresCommitment,
                    ),
                )
            }

            "getAccountInfo" -> {
                answer(valueOf(accounts[Address(first)] ?: JsonNull))
            }

            "getLatestBlockhash" -> {
                answer(valueOf(latestBlockhash()))
            }

            else -> {
                error(method)
            }
        }
    }

    private fun JsonObject.text(name: String): String? = this[name]?.jsonPrimitive?.content

    private fun valueOf(value: JsonElement) = buildJsonObject { put("value", value) }

    private fun epochInfo(slot: Long) =
        buildJsonObject {
            put("absoluteSlot", slot)
            put("blockHeight", blockHeight)
        }

    private fun statuses(
        signatures: List<String?>,
        slot: Long,
        onlyFinal: Boolean,
    ) = buildJsonObject {
        putJsonObject("context") { put("slot", slot) }
        putJsonArray("value") {
            signatures.forEach { signature ->
                val found =
                    chain
                        .firstOrNull { it.signature == signature }
                        ?.takeIf { !onlyFinal || (it.signature in finalized && it.listedSlot <= slot) }
                if (found == null) {
                    add(JsonNull)
                } else {
                    addJsonObject {
                        put("slot", found.listedSlot)
                        put("err", found.error())
                        put("confirmationStatus", if (found.signature in finalized) "finalized" else "confirmed")
                    }
                }
            }
        }
    }

    private fun latestBlockhash() =
        buildJsonObject {
            put("blockhash", BLOCKHASH)
            put("lastValidBlockHeight", LAST_VALID_HEIGHT)
        }

    private fun signatures(
        address: Address,
        options: JsonObject,
    ): RpcHttpResponse {
        var from = 0
        var to = chain.size
        options.text("before")?.let { before ->
            to = chain.indexOfFirst { it.signature == before }
            if (to < 0) return rpcError(-32020, "Transaction $before not found")
        }
        options.text("until")?.let { until ->
            from = chain.indexOfFirst { it.signature == until } + 1
            if (from == 0) return rpcError(-32020, "Transaction $until not found")
        }
        val onlyFinal = options.text("commitment") == "finalized"
        val matching =
            chain
                .subList(from, maxOf(from, to))
                .filter { address in it.addresses }
                .filter { !onlyFinal || (it.signature in finalized && it.listedSlot <= (finalizedSlot ?: tip)) }
                .asReversed()
        val limit = minOf(options.getValue("limit").jsonPrimitive.int, pageCap)
        return answer(
            buildJsonArray {
                matching.take(limit).forEach {
                    addJsonObject {
                        put("signature", it.signature)
                        put("slot", it.listedSlot)
                        put("err", it.error())
                        put("memo", it.listedMemo())
                        put("blockTime", it.listedBlockTime?.let(::JsonPrimitive) ?: JsonNull)
                        put("transactionIndex", indexes.getValue(it))
                        put("confirmationStatus", if (it.signature in finalized) "finalized" else "confirmed")
                    }
                }
            },
        )
    }

    companion object {
        const val BLOCKHASH = "EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N"
        const val LAST_VALID_HEIGHT = 4_200L

        fun answer(result: JsonElement): RpcHttpResponse =
            RpcHttpResponse(
                200,
                buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("result", result)
                    put("id", 1)
                }.toString(),
            )

        fun rpcError(
            code: Int,
            message: String,
        ): RpcHttpResponse =
            RpcHttpResponse(
                200,
                buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", 1)
                    putJsonObject("error") {
                        put("code", code)
                        put("message", message)
                    }
                }.toString(),
            )
    }
}
