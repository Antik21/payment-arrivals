package io.github.antik21.arrivals.rpc

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException

internal const val FINALIZED = "finalized"
private const val UNSUPPORTED_VERSION = -32015L
private const val TOO_MANY_REQUESTS = 429

private const val MAX_CAUSES = 5

// A transport's message can hold the node's URL with its key, so only types and stack traces are kept.
private fun withoutText(
    error: Throwable,
    depth: Int = 0,
): IOException {
    val cause = error.cause?.takeIf { depth < MAX_CAUSES }?.let { withoutText(it, depth + 1) }
    return IOException(error.javaClass.name, cause).also { it.stackTrace = error.stackTrace }
}

// Backends behind one address are a little apart.
private const val SLOT_SLACK = 150

/** One configured address: what it says counts only after it has reported the genesis hash of the cluster. */
internal class Node(
    private val transport: RpcTransport,
    private val genesisHash: String,
) {
    @Volatile
    private var verified = false

    suspend fun verify() {
        if (verified) return
        val genesis = call("getGenesisHash") {}.asString("genesis hash")
        if (genesis != genesisHash) throw RpcException.WrongCluster(genesis)
        verified = true
    }

    // Slots only grow, so what was once reached stays reached.
    @Volatile
    private var tip = 0L

    fun reached(slot: Long) {
        if (slot > tip) tip = slot
    }

    /** Refuses a slot the chain has not come to: stored, it would be asked for by every later request. */
    suspend fun requireReached(slot: Long) {
        if (slot <= tip + SLOT_SLACK) return
        tip = call("getSlot") { addJsonObject { put("commitment", "confirmed") } }.asNumber("slot").long("slot")
        if (slot > tip + SLOT_SLACK) malformed("slot $slot is in the future")
    }

    /** The oldest slot whose history the node says it has. */
    suspend fun firstAvailableBlock(): Long =
        call("getFirstAvailableBlock") {}.asNumber("first block").long("first block")

    // A block's time never changes, and only the oldest block's is asked for.
    @Volatile
    private var knownTime: Pair<Long, Long>? = null

    suspend fun blockTime(slot: Long): Long {
        knownTime?.takeIf { it.first == slot }?.let { return it.second }
        val time = call("getBlockTime") { add(slot) }.asNumber("block time").long("block time")
        knownTime = slot to time
        return time
    }

    private fun JsonPrimitive.long(what: String): Long = longOrNull ?: malformed(what)

    suspend fun epochInfo(): JsonObject =
        call("getEpochInfo") {
            addJsonObject { put("commitment", FINALIZED) }
        }.asObject("epoch info")

    /** One entry per signature, null when the node has no record of it. */
    suspend fun signatureStatuses(
        signatures: List<String>,
        commitment: String? = null,
    ): StatusAnswer {
        val result =
            call("getSignatureStatuses") {
                addJsonArray { signatures.forEach { add(it) } }
                addJsonObject {
                    put("searchTransactionHistory", true)
                    commitment?.let { put("commitment", it) }
                }
            }.asObject("signature status result")
        val values = result.arrayAt("value")
        if (values.size != signatures.size) malformed("signature statuses")
        return StatusAnswer(
            slot = result.objectAt("context").longAt("slot"),
            statuses = values.map { if (it is JsonNull) null else transactionStatus(it) },
        )
    }

    private fun transactionStatus(value: JsonElement): TransactionStatus {
        val status = value.asObject("signature status")
        val error = status["err"] ?: malformed("err")
        val commitment = status.optional("confirmationStatus")?.asString("confirmationStatus")
        val result =
            when {
                commitment != FINALIZED -> SignatureStatus.Pending
                error is JsonNull -> SignatureStatus.Finalized
                else -> SignatureStatus.Failed
            }
        return TransactionStatus(result, status.longAt("slot"))
    }

    suspend fun call(
        method: String,
        params: JsonArrayBuilder.() -> Unit,
    ): JsonElement {
        val request =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", method)
                putJsonArray("params", params)
            }
        val response =
            try {
                transport.post(request.toString())
            } catch (e: RpcException) {
                throw e
            } catch (e: IOException) {
                throw RpcException.Unreachable("$method failed: ${e.javaClass.name}", withoutText(e))
            }
        val retryAfter = response.retryAfter
        if (response.status == TOO_MANY_REQUESTS) throw RpcException.RateLimited(retryAfter)
        if (response.status !in 200..299) {
            throw RpcException.Unreachable("$method: HTTP ${response.status}", status = response.status)
        }
        val answer =
            try {
                parseJson(response.body).asObject(method)
            } catch (e: SerializationException) {
                malformed("$method is not JSON (${e.javaClass.simpleName})")
            }
        answer.optional("error")?.let {
            val error = it.asObject("error")
            val code = error.longAt("code")
            if (code == TOO_MANY_REQUESTS.toLong()) throw RpcException.RateLimited(retryAfter)
            val message = error.stringAt("message")
            if (code == UNSUPPORTED_VERSION) throw RpcException.UnsupportedTransactionVersion(message)
            throw RpcException.NodeError(code, message, transactionError(error))
        }
        return answer["result"] ?: malformed("$method has no result")
    }

    private fun transactionError(error: JsonObject): String? {
        val reason = (error["data"] as? JsonObject)?.optional("err") ?: return null
        return (reason as? JsonPrimitive)?.content ?: reason.toString()
    }
}
