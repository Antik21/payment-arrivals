package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.Token
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.Base64

/**
 * The few JSON-RPC calls the library needs, at `confirmed` commitment unless a call says otherwise.
 *
 * [transport] is the node of [cluster] to ask; [fallbacks] are further nodes of the **same** cluster. The node that
 * answered last is asked first, and the next one only when it fails: no answer, an HTTP error, a rate limit, an
 * unreadable answer, another cluster, or an error that is about that node rather than the request. Each node has to
 * report the genesis hash of [cluster] before anything else it says is used. A request that fails on every node
 * throws the failure that allows the least: a send that may have happened, then "unknown signature" (only if every
 * configured node said so), then a rate limit.
 *
 * Every call is main-safe with a main-safe [RpcTransport] and throws [RpcException]; nothing is retried on the same
 * node. A transport has its own time limit: with [OkHttpRpcTransport] a request on silent nodes takes at most the
 * sum of their call timeouts.
 */
public class RpcClient private constructor(
    public val cluster: Cluster,
    internal val route: Route,
) {
    public constructor(
        cluster: Cluster,
        transport: RpcTransport = OkHttpRpcTransport(cluster.rpcUrl),
        fallbacks: List<RpcTransport> = emptyList(),
    ) : this(cluster, Route((listOf(transport) + fallbacks).map { Node(it, cluster.genesisHash) }))

    private val reach = NodeReach()

    internal val unanswered: Set<Node> get() = route.unanswered

    internal val unable: Set<Node> get() = route.unable
    internal val unconfirmed: Boolean get() = route.unconfirmed

    internal val unknownToAll: Boolean get() = route.unknownToAll

    internal fun allBut(these: Set<Node>): Set<Node> = route.allBut(these)

    internal fun asksBesides(avoid: Set<Node>): Boolean = route.nodes.any { it !in avoid }

    /** A view for one scan or search: a node that was silent or limited once is not asked again in it. */
    internal fun operation(): RpcClient = RpcClient(cluster, route.operation())

    internal val exhausted: Boolean get() = route.exhausted

    internal val foreignNodes: List<RpcException.WrongCluster> get() = route.foreign

    /**
     * Throws unless some node reports the genesis hash of [cluster]: [RpcException.WrongCluster] when all answer and
     * none does. A node is asked once it is needed, and a positive answer is cached.
     */
    public suspend fun verifyCluster() {
        route.ask { }
    }

    /**
     * Asks every node for its genesis hash, to find a misconfigured fallback before it is needed. One entry per node,
     * [transport] first: null when it serves [cluster], otherwise why it could not be told so. A node that already
     * proved itself is not asked again.
     */
    public suspend fun checkNodes(): List<RpcException?> =
        route.nodes.map {
            try {
                it.verify()
                null
            } catch (e: RpcException) {
                e
            }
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
        val account = requireNotNull(accountInfo(mint)) { "No account at $mint" }
        val owner = account.stringAt("owner")
        require(owner != Programs.TOKEN_2022.base58) { "Token-2022 mints are not supported" }
        require(owner == Programs.TOKEN.base58) { "$mint is not owned by the Token program" }
        val parsed = account.objectAt("data").objectAt("parsed")
        require(parsed.stringAt("type") == "mint") { "$mint is not a mint" }
        val decimals = parsed.objectAt("info").longAt("decimals").takeIf { it in 0..255 } ?: malformed("decimals")
        return Token(mint, decimals.toInt(), symbol)
    }

    internal suspend fun finalizedSlot(): Long =
        route.ask { node -> node.epochInfo().longAt("absoluteSlot").also { node.requireReached(it) } }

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
     * With several nodes the whole question is put to one of them, and to another from the start if that one fails.
     *
     * @throws RpcException when no node can be asked; ask again, it is not an outcome.
     */
    public suspend fun transactionOutcome(
        signature: String,
        lastValidBlockHeight: Long,
    ): TransactionOutcome = route.ask { outcomeAt(it, signature, lastValidBlockHeight) }

    // Everything from one node: a height of one and an absence on another prove nothing together.
    private suspend fun outcomeAt(
        node: Node,
        signature: String,
        lastValidBlockHeight: Long,
    ): TransactionOutcome {
        // The height first: an absence seen before the blockhash died proves nothing.
        val info = node.epochInfo()
        val height = info.longAt("blockHeight")
        val slot = info.longAt("absoluteSlot")
        val answer = node.signatureStatuses(listOf(signature), FINALIZED)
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
     * With several nodes the same bytes go to the next one when one fails. If an earlier node may have taken them, its
     * failure is thrown even when a later one refuses.
     *
     * @throws IllegalArgumentException when the bytes are not a signed transaction; nothing is sent then.
     * @throws RpcException when the node did not accept it or could not be reached.
     */
    public suspend fun sendTransaction(signedTransaction: ByteArray): String {
        val signature = transactionSignature(signedTransaction)
        val encoded = Base64.getEncoder().encodeToString(signedTransaction)
        return route.ask(sends = true) { send(it, encoded, signature) }
    }

    private suspend fun send(
        node: Node,
        encoded: String,
        signature: String,
    ): String {
        val result =
            try {
                node.call("sendTransaction") {
                    add(encoded)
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
    ): StatusAnswer = route.ask { it.signatureStatuses(signatures, commitment) }

    internal suspend fun latestBlockhash(): LatestBlockhash =
        route.ask { node ->
            val result = node.call("getLatestBlockhash") { addJsonObject { put("commitment", COMMITMENT) } }
            val value = result.asObject("blockhash result").objectAt("value")
            val lastValid = value.longAt("lastValidBlockHeight")
            // Heights stay below slots; an absurd one would keep a refund undecided for ever.
            node.requireReached(lastValid - BLOCKHASH_LIFE)
            LatestBlockhash(value.stringAt("blockhash"), lastValid)
        }

    // A node behind `minContextSlot` answers with an error instead of a shorter or empty history.
    internal suspend fun signatures(
        address: Address,
        before: String?,
        until: String?,
        limit: Int,
        minContextSlot: Long = 0,
        floor: HistoryFloor? = null,
        avoid: Set<Node> = emptySet(),
    ): List<SignatureInfo> =
        route.ask(avoid = avoid) { node ->
            val result =
                node.call("getSignaturesForAddress") {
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
            if (entries.isEmpty()) confirmEnd(node, before, floor)
            entries.map(::signatureInfo).also { listed ->
                listed.maxOfOrNull { it.slot }?.let { node.requireReached(it) }
            }
        }

    private suspend fun confirmEnd(
        node: Node,
        before: String?,
        floor: HistoryFloor?,
    ) {
        try {
            before?.takeIf { route.several }?.let { node.requireKnown(it) }
            floor?.let { reach.require(node, it) }
        } catch (e: RpcException) {
            if (e.willNotChange()) route.unable += node
            route.unconfirmed = true
            throw e
        }
    }

    private fun signatureInfo(element: JsonElement): SignatureInfo {
        val entry = element.asObject("signature entry")
        val signature = entry.stringAt("signature")
        // It is stored: a signature of 64 bytes is at most 88 characters.
        if (signature.length > MAX_SIGNATURE) malformed("signature")
        return SignatureInfo(
            signature = signature,
            slot = entry.longAt("slot"),
            failed = (entry["err"] ?: malformed("err")) !is JsonNull,
            finalized = entry.optional("confirmationStatus")?.asString("confirmationStatus") == FINALIZED,
            blockTime = entry.blockTime(),
            transactionIndex = entry.optional("transactionIndex")?.let { entry.longAt("transactionIndex").toInt() },
            memo = entry.optional("memo")?.asString("memo"),
        )
    }

    /**
     * [slot] is where the transaction was listed, 0 for any: the same signature in another block, as on a minority
     * fork, may have delivered something else. [read] is applied on the node that answered, so that an answer it
     * cannot read is asked for elsewhere.
     */
    internal suspend fun <T> transaction(
        signature: String,
        slot: Long,
        avoid: Set<Node> = emptySet(),
        read: suspend (JsonObject) -> T,
    ): T =
        route.ask(avoid = avoid) { node ->
            val result =
                node.call("getTransaction") {
                    add(signature)
                    addJsonObject {
                        put("commitment", COMMITMENT)
                        put("encoding", "jsonParsed")
                        put("maxSupportedTransactionVersion", MAX_TRANSACTION_VERSION)
                        if (slot > 0) put("minContextSlot", slot)
                    }
                }
            val transaction = result.asObject("transaction $signature not available")
            val landed = transaction.longAt("slot")
            if (slot > 0 && landed != slot) malformed("transaction $signature is in another block")
            node.requireReached(landed)
            read(transaction)
        }

    internal companion object {
        const val COMMITMENT = "confirmed"
        const val MAX_SIGNATURE = 88
        const val BLOCKHASH_LIFE = 300
        const val MAX_TRANSACTION_VERSION = 1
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
