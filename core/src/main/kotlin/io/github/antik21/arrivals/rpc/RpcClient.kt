package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.Token
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
 * Every call is main-safe with a main-safe [RpcTransport]: answers are read on [dispatcher], which [io.github.antik21.arrivals.scan.Scanner]
 * and the refund classes built on this client use too. Failures are [RpcException]; nothing is retried on the same
 * node. A transport has its own time limit: with [OkHttpRpcTransport] a request on silent nodes takes at most the
 * sum of their call timeouts.
 */
public class RpcClient private constructor(
    public val cluster: Cluster,
    internal val route: Route,
    internal val dispatcher: CoroutineDispatcher,
) {
    public constructor(
        cluster: Cluster,
        transport: RpcTransport = OkHttpRpcTransport(cluster.rpcUrl),
        fallbacks: List<RpcTransport> = emptyList(),
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(cluster, Route((listOf(transport) + fallbacks).map { Node(it, cluster.genesisHash) }), dispatcher)

    override fun toString(): String = "RpcClient(cluster=$cluster, nodes=${route.nodes.size})"

    private val reach = NodeReach()

    internal val unanswered: Set<Node> get() = route.unanswered
    internal val unconfirmed: Boolean get() = route.unconfirmed

    internal val unknownToAll: Boolean get() = route.unknownToAll

    internal fun asksBesides(avoid: Set<Node>): Boolean = route.nodes.any { it !in avoid }

    /** A view for one scan or search: a node that was silent or limited once is not asked again in it. */
    internal fun operation(): RpcClient = RpcClient(cluster, route.operation(), dispatcher)

    internal val exhausted: Boolean get() = route.exhausted

    internal val foreignNodes: List<RpcException.WrongCluster> get() = route.foreign

    /**
     * Throws unless some node reports the genesis hash of [cluster]: [RpcException.WrongCluster] when all answer and
     * none does. A node is asked once it is needed, and a positive answer is cached.
     */
    public suspend fun verifyCluster() {
        withContext(dispatcher) { route.ask { } }
    }

    /**
     * Asks every node for its genesis hash, to find a misconfigured fallback before it is needed. One entry per node,
     * [transport] first: null when it serves [cluster], otherwise why it could not be told so. A node that already
     * proved itself is not asked again.
     */
    public suspend fun checkNodes(): List<RpcException?> =
        withContext(dispatcher) {
            route.nodes.map {
                try {
                    it.verify()
                    null
                } catch (e: RpcException) {
                    e
                }
            }
        }

    /**
     * Reads a mint from chain.
     *
     * @throws MintException when there is no mint of the classic Token program at [mint].
     * @throws RpcException when the node cannot say or serves another cluster.
     */
    public suspend fun loadToken(
        mint: Address,
        symbol: String,
    ): Token = withContext(dispatcher) { readToken(mint, symbol) }

    /**
     * Tells what is at [address], to judge an address before money is sent to it. Only [AddressKind.Wallet] is safe as
     * a receiving address, and even that only says what exists now: it cannot prove that somebody holds the key.
     *
     * What [offlineAddressKind] can answer takes no request.
     *
     * @throws RpcException when the node cannot say or serves another cluster.
     */
    public suspend fun addressKind(address: Address): AddressKind = withContext(dispatcher) { kindOf(address) }

    /**
     * The chain's own clock, the Clock sysvar, to the second: the one block times are on. One request once the cluster
     * has been verified.
     *
     * It is the validators' estimate, not the real time: a stake-weighted median of their votes, allowed to drift from
     * the expected pace of an epoch. It can lag the real time, or run ahead, and a lagging node answers with an older
     * one still. Normally it is within seconds.
     *
     * @throws RpcException when the node cannot say or serves another cluster.
     */
    public suspend fun clusterTime(): Instant = withContext(dispatcher) { chainTime() }

    // With one node nothing is checked here: a page names this slot as `minContextSlot` before it is stored.
    internal suspend fun finalizedSlot(): Long =
        route.ask { node ->
            node.epochInfo().longAt("absoluteSlot").also { if (route.several) node.requireReached(it) }
        }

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
        signature: Signature,
        lastValidBlockHeight: Long,
    ): TransactionOutcome = withContext(dispatcher) { route.ask { it.outcome(signature.base58, lastValidBlockHeight) } }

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
    public suspend fun sendTransaction(signedTransaction: ByteArray): Signature =
        withContext(dispatcher) {
            val signature = transactionSignature(signedTransaction)
            val encoded = Base64.getEncoder().encodeToString(signedTransaction)
            route.ask(sends = true) { it.send(encoded, signature.base58) }
            signature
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
    // [doubted]: [before] may be on a fork the node has left, and its empty answer would read as the end.
    internal suspend fun signatures(
        address: Address,
        before: String?,
        limit: Int,
        minContextSlot: Long = 0,
        floor: HistoryFloor? = null,
        doubted: Boolean = false,
    ): List<SignatureInfo> =
        route.ask { node ->
            val result =
                node.call("getSignaturesForAddress") {
                    add(address.base58)
                    addJsonObject {
                        put("commitment", COMMITMENT)
                        put("limit", limit)
                        before?.let { put("before", it) }
                        if (minContextSlot > 0) put("minContextSlot", minContextSlot)
                    }
                }
            val entries = result as? JsonArray ?: malformed("signature list")
            node.reached(minContextSlot)
            if (entries.isEmpty()) confirmEnd(node, before?.takeIf { doubted || route.several }, floor)
            entries.map(::signatureInfo).also { listed ->
                listed.maxOfOrNull { it.slot }?.let { node.requireReached(it) }
            }
        }

    private suspend fun confirmEnd(
        node: Node,
        listedFrom: String?,
        floor: HistoryFloor?,
    ) {
        try {
            listedFrom?.let { node.requireKnown(it) }
            floor?.let { requireReach(node, it) }
        } catch (e: RpcException) {
            route.unconfirmed = true
            throw e
        }
    }

    private suspend fun requireReach(
        node: Node,
        floor: HistoryFloor,
    ) {
        val start = reach.startAfter(node, floor) ?: return
        throw RpcException.NodeError(HISTORY_TOO_SHORT, "The node's history starts at slot $start, too late")
    }

    private fun signatureInfo(element: JsonElement): SignatureInfo {
        val entry = element.asObject("signature entry")
        val signature = entry.stringAt("signature")
        if (!isSignature(signature)) malformed("signature")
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
        const val BLOCKHASH_LIFE = 300
        const val MAX_TRANSACTION_VERSION = 1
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
