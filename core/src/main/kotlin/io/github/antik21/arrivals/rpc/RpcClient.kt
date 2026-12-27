package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.Token
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * The few JSON-RPC calls the library needs, at `confirmed` commitment unless a call says otherwise.
 *
 * Every call is main-safe with a main-safe [RpcTransport] and throws [RpcException]; nothing is retried here.
 */
public class RpcClient(
    public val cluster: Cluster,
    private val transport: RpcTransport = OkHttpRpcTransport(cluster.rpcUrl),
) {
    @Volatile
    private var clusterVerified = false

    // The newest slot `blockHeight` answered for: an older node cannot vouch that a signature is absent.
    @Volatile
    private var heightSlot = 0L

    /** Throws [RpcException.WrongCluster] unless the node reports the genesis hash of [cluster]. Cached once true. */
    public suspend fun verifyCluster() {
        if (clusterVerified) return
        val genesis = call("getGenesisHash") {}.asString("genesis hash")
        if (genesis != cluster.genesisHash) throw RpcException.WrongCluster(genesis)
        clusterVerified = true
    }

    /**
     * Reads a mint from chain.
     *
     * @throws IllegalArgumentException when it is missing, not a mint, or not owned by the classic Token program
     * (Token-2022 is refused).
     */
    public suspend fun loadToken(
        mint: Address,
        symbol: String,
    ): Token {
        verifyCluster()
        val account = requireNotNull(accountInfo(mint)) { "No account at $mint" }
        val owner = account.stringAt("owner")
        require(owner != Programs.TOKEN_2022.base58) { "Token-2022 mints are not supported" }
        require(owner == Programs.TOKEN.base58) { "$mint is not owned by the Token program" }
        val parsed = account.objectAt("data").objectAt("parsed")
        require(parsed.stringAt("type") == "mint") { "$mint is not a mint" }
        val decimals = parsed.objectAt("info").longAt("decimals").takeIf { it in 0..255 } ?: malformed("decimals")
        return Token(mint, decimals.toInt(), symbol)
    }

    /** The finalized block height: a later one never goes back, so a blockhash it has passed is dead. */
    public suspend fun blockHeight(): Long {
        verifyCluster()
        val info = epochInfo()
        val height = info.longAt("blockHeight")
        heightSlot = maxOf(heightSlot, info.longAt("absoluteSlot"))
        return height
    }

    internal suspend fun finalizedSlot(): Long = epochInfo().longAt("absoluteSlot")

    private suspend fun epochInfo(): JsonObject =
        call("getEpochInfo") {
            addJsonObject { put("commitment", FINALIZED) }
        }.asObject("epoch info")

    /**
     * Looks [signature] up, history included. A node that keeps no old history can answer
     * [SignatureStatus.Unknown] for an old transaction.
     *
     * After [blockHeight], an [SignatureStatus.Unknown] from a node behind that answer is refused with
     * [RpcException.NodeError], so call them in that order on one client.
     */
    public suspend fun signatureStatus(signature: String): SignatureStatus {
        verifyCluster()
        val answer = signatureStatuses(listOf(signature))
        answer.statuses.single()?.let { return it.status }
        if (answer.slot < heightSlot) throw RpcException.NodeError(SLOT_NOT_REACHED, "Node is behind slot $heightSlot")
        return SignatureStatus.Unknown
    }

    /** One entry per signature, null when the node has no record of it. */
    internal suspend fun signatureStatuses(signatures: List<String>): StatusAnswer {
        val result =
            call("getSignatureStatuses") {
                addJsonArray { signatures.forEach { add(it) } }
                addJsonObject { put("searchTransactionHistory", true) }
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

    internal suspend fun accountInfo(address: Address): JsonObject? {
        val result =
            call("getAccountInfo") {
                add(address.base58)
                addJsonObject {
                    put("encoding", "jsonParsed")
                    put("commitment", COMMITMENT)
                }
            }.asObject("account info result")
        return result.optional("value")?.asObject("account")
    }

    internal suspend fun latestBlockhash(): LatestBlockhash {
        val result = call("getLatestBlockhash") { addJsonObject { put("commitment", COMMITMENT) } }
        val value = result.asObject("blockhash result").objectAt("value")
        return LatestBlockhash(value.stringAt("blockhash"), value.longAt("lastValidBlockHeight"))
    }

    // A node behind `minContextSlot` answers with an error instead of a shorter or empty history.
    internal suspend fun signatures(
        address: Address,
        before: String?,
        until: String?,
        limit: Int,
        minContextSlot: Long = 0,
    ): List<SignatureInfo> {
        val result =
            call("getSignaturesForAddress") {
                add(address.base58)
                addJsonObject {
                    put("commitment", COMMITMENT)
                    put("limit", limit)
                    before?.let { put("before", it) }
                    until?.let { put("until", it) }
                    if (minContextSlot > 0) put("minContextSlot", minContextSlot)
                }
            }
        val entries = result as? JsonArray ?: malformed("signature list")
        return entries.map { element ->
            val entry = element.asObject("signature entry")
            SignatureInfo(
                signature = entry.stringAt("signature"),
                slot = entry.longAt("slot"),
                failed = (entry["err"] ?: malformed("err")) !is JsonNull,
                finalized = entry.optional("confirmationStatus")?.asString("confirmationStatus") == FINALIZED,
                blockTime = entry.blockTime(),
                transactionIndex = entry.optional("transactionIndex")?.let { entry.longAt("transactionIndex").toInt() },
            )
        }
    }

    internal suspend fun transaction(
        signature: String,
        minContextSlot: Long = 0,
    ): JsonObject {
        val result =
            call("getTransaction") {
                add(signature)
                addJsonObject {
                    put("commitment", COMMITMENT)
                    put("encoding", "jsonParsed")
                    put("maxSupportedTransactionVersion", MAX_TRANSACTION_VERSION)
                    if (minContextSlot > 0) put("minContextSlot", minContextSlot)
                }
            }
        return result.asObject("transaction $signature not available")
    }

    private suspend fun call(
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
                throw RpcException.Unreachable("$method failed: ${e.message}", e)
            }
        val retryAfter = response.retryAfterSeconds?.let(Duration::ofSeconds)
        if (response.status == TOO_MANY_REQUESTS) throw RpcException.RateLimited(retryAfter)
        if (response.status !in 200..299) throw RpcException.Unreachable("$method: HTTP ${response.status}")
        val answer =
            try {
                Json.parseToJsonElement(response.body).asObject(method)
            } catch (e: SerializationException) {
                malformed("$method is not JSON (${e.javaClass.simpleName})")
            }
        answer.optional("error")?.let {
            val error = it.asObject("error")
            val code = error.longAt("code")
            if (code == TOO_MANY_REQUESTS.toLong()) throw RpcException.RateLimited(retryAfter)
            val message = error.stringAt("message")
            if (code == UNSUPPORTED_VERSION) throw RpcException.UnsupportedTransactionVersion(message)
            throw RpcException.NodeError(code, message)
        }
        return answer["result"] ?: malformed("$method has no result")
    }

    private companion object {
        const val COMMITMENT = "confirmed"
        const val FINALIZED = "finalized"
        const val MAX_TRANSACTION_VERSION = 1
        const val UNSUPPORTED_VERSION = -32015L
        const val SLOT_NOT_REACHED = -32016L
        const val TOO_MANY_REQUESTS = 429
    }
}

// Year 9999; anything outside is nonsense that would otherwise surface as a date exception later.
private const val MAX_BLOCK_TIME = 253_402_300_799L

internal fun JsonObject.blockTime(): Instant? {
    if (optional("blockTime") == null) return null
    val seconds = longAt("blockTime")
    if (seconds !in 0..MAX_BLOCK_TIME) malformed("blockTime")
    return Instant.ofEpochSecond(seconds)
}

internal class SignatureInfo(
    val signature: String,
    val slot: Long,
    val failed: Boolean,
    val finalized: Boolean,
    val blockTime: Instant?,
    val transactionIndex: Int?,
)

internal class StatusAnswer(
    val slot: Long,
    val statuses: List<TransactionStatus?>,
)

internal class TransactionStatus(
    val status: SignatureStatus,
    val slot: Long,
)

internal class LatestBlockhash(
    val blockhash: String,
    val lastValidBlockHeight: Long,
)

internal const val UNKNOWN_SIGNATURE = -32020L
