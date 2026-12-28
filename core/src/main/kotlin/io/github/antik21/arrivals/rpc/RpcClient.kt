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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.Base64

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

    internal suspend fun finalizedSlot(): Long = epochInfo().longAt("absoluteSlot")

    private suspend fun epochInfo(): JsonObject =
        call("getEpochInfo") {
            addJsonObject { put("commitment", FINALIZED) }
        }.asObject("epoch info")

    /**
     * What became of a transaction that was sent, or may have been: a refund above all.
     *
     * [signature] is that of the signed bytes ([transactionSignature]), [lastValidBlockHeight] that of the blockhash
     * in them. The answer is about exactly that transaction: if a wallet replaced the blockhash, or signed and sent
     * without returning the bytes or the signature, treat the outcome as [TransactionOutcome.Undetermined].
     *
     * [TransactionOutcome.DidNotLand] is answered only while every node still has the transaction in its status
     * cache had it landed: until about 140 blocks, roughly a minute, after [lastValidBlockHeight]. Ask every few
     * seconds until the answer is final, and store it. [TransactionOutcome.Undetermined] means that window has
     * passed: later an absence proves nothing, as a node may have lost or failed to read that history. A node that
     * answers from too far behind or ahead of the one that gave the height yields [TransactionOutcome.StillPossible].
     * A node stuck as a whole answers by where it stopped: possible before the blockhash died there, not landed
     * inside the window, undetermined after it. This rests on the node being a validator's RPC with the usual status
     * cache.
     *
     * Agave up to at least 4.1 ignores the `finalized` asked for here and answers from its processed bank. What is
     * final is still told apart by the answer itself; a newer context only shortens the window of
     * [TransactionOutcome.DidNotLand], by the blocks between processed and finalized.
     *
     * @throws RpcException when the node cannot be asked; ask again, it is not an outcome.
     */
    public suspend fun transactionOutcome(
        signature: String,
        lastValidBlockHeight: Long,
    ): TransactionOutcome {
        verifyCluster()
        // The height first: an absence seen before the blockhash died proves nothing.
        val info = epochInfo()
        val height = info.longAt("blockHeight")
        val slot = info.longAt("absoluteSlot")
        val answer = signatureStatuses(listOf(signature), FINALIZED)
        val found = answer.statuses.single()?.status
        // Blocks never outnumber slots, so these bound the height of the node that answered.
        val lowest = height - maxOf(0, slot - answer.slot)
        val highest = height + maxOf(0, answer.slot - slot)
        // A block one above the last valid height can still hold it.
        val lastLanding = lastValidBlockHeight + 1
        return when {
            found == SignatureStatus.Finalized -> {
                TransactionOutcome.Landed
            }

            found == SignatureStatus.Failed -> {
                TransactionOutcome.Failed
            }

            // A node that sees it, even short of finality, must not let anyone call it not sent.
            found != null || height <= lastLanding -> {
                TransactionOutcome.StillPossible
            }

            // No later answer can vouch either: the height only grows.
            height > lastValidBlockHeight + CACHED_AFTER_LAST_VALID -> {
                TransactionOutcome.Undetermined
            }

            // This node was behind or too far ahead to vouch; another answer still may.
            lowest <= lastLanding || highest > lastValidBlockHeight + CACHED_AFTER_LAST_VALID -> {
                TransactionOutcome.StillPossible
            }

            else -> {
                TransactionOutcome.DidNotLand
            }
        }
    }

    /**
     * Sends a transaction signed elsewhere and returns its signature. Preflight is on. Bytes already processed
     * count as sent, so sending the same bytes again is the safe retry; a second signed transaction is not.
     *
     * An exception, a timeout above all, does not mean the transaction was not sent: learn what happened with
     * [transactionOutcome], using [transactionSignature] of these bytes. This also holds after a refused retry, for
     * example once the blockhash has died.
     *
     * @throws IllegalArgumentException when the bytes are not a signed transaction; nothing is sent then.
     * @throws RpcException when the node did not accept it or could not be reached.
     */
    public suspend fun sendTransaction(signedTransaction: ByteArray): String {
        val signature = transactionSignature(signedTransaction)
        verifyCluster()
        val result =
            try {
                call("sendTransaction") {
                    add(Base64.getEncoder().encodeToString(signedTransaction))
                    addJsonObject {
                        put("encoding", "base64")
                        put("preflightCommitment", COMMITMENT)
                    }
                }
            } catch (e: RpcException.NodeError) {
                val processed = e.code == PREFLIGHT_FAILURE && ALREADY_PROCESSED in e.message.orEmpty()
                if (processed) return signature
                throw e
            }
        if (result.asString("signature") != signature) malformed("another signature was returned")
        return signature
    }

    /** One entry per signature, null when the node has no record of it. */
    internal suspend fun signatureStatuses(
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
                memo = entry.optional("memo")?.asString("memo"),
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
        if (response.status !in 200..299) {
            throw RpcException.Unreachable("$method: HTTP ${response.status}", status = response.status)
        }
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
            throw RpcException.NodeError(code, message, transactionError(error))
        }
        return answer["result"] ?: malformed("$method has no result")
    }

    private fun transactionError(error: JsonObject): String? {
        val reason = (error["data"] as? JsonObject)?.optional("err") ?: return null
        return (reason as? JsonPrimitive)?.content ?: reason.toString()
    }

    private companion object {
        const val COMMITMENT = "confirmed"
        const val FINALIZED = "finalized"
        const val MAX_TRANSACTION_VERSION = 1
        const val UNSUPPORTED_VERSION = -32015L
        const val SLOT_NOT_REACHED = -32016L
        const val TOO_MANY_REQUESTS = 429
        const val PREFLIGHT_FAILURE = -32002L
        const val ALREADY_PROCESSED = "already been processed"

        // A status is cached for 300 blocks and lands at most 150 before the last valid height; 10 are spare.
        const val CACHED_AFTER_LAST_VALID = 140L
    }
}

// Year 9999; anything outside is nonsense that would otherwise surface as a date exception later.
internal const val MAX_UNIX_SECONDS = 253_402_300_799L

internal fun JsonObject.blockTime(): Instant? {
    if (optional("blockTime") == null) return null
    val seconds = longAt("blockTime")
    if (seconds !in 0..MAX_UNIX_SECONDS) malformed("blockTime")
    return Instant.ofEpochSecond(seconds)
}

internal class SignatureInfo(
    val signature: String,
    val slot: Long,
    val failed: Boolean,
    val finalized: Boolean,
    val blockTime: Instant?,
    val transactionIndex: Int?,
    val memo: String?,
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
