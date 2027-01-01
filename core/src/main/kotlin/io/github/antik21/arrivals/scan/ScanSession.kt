package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.Listing
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.detect.detectTransfers
import io.github.antik21.arrivals.rpc.Node
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import io.github.antik21.arrivals.rpc.SignatureStatus
import io.github.antik21.arrivals.rpc.TransactionStatus

/** What the reads of one scan share: the rate limit, failures and transactions already examined. */
internal const val MAX_TRANSACTIONS = 500

private const val LONGEST_PASS = 6

/** How many more times an address that stays silent gives up its turn without having been asked first. */
internal class Silence {
    private var times = 0
    private var left = 0

    fun again() {
        times = minOf(times + 1, LONGEST_PASS)
        left = 1 shl times
    }

    fun passOver(): Boolean = (left > 0).also { if (it) left-- }
}

internal class ScanSession(
    val rpc: RpcClient,
    private val recipients: Set<Address>,
    val ledger: Ledger,
    val pageSize: Int,
    private val unanswered: Unanswered,
    /** Addresses that left a node silent with nothing read before them. */
    val silences: MutableMap<Address, Silence>,
) {
    val failures = mutableListOf<RpcException>()

    /** Addresses with a stored transfer whose second read failed. */
    val unread = mutableSetOf<Address>()

    /** Signatures whose status this scan learned from the node. */
    val checked = mutableSetOf<String>()

    /** A transaction request ended the scan; it is remembered, so the next one does not wait for it there. */
    var lostTransaction = false
        private set
    private val examined = mutableMapOf<String, List<ObservedTransfer>>()
    private var fetched = 0

    /** Transactions a node gave; [fetched] counts the asking too. */
    var received = 0
        private set
    private var ceiling = MAX_TRANSACTIONS

    /** History pages this scan asked for, and got. */
    var asked = 0
    var answered = 0
    private var proven: Long? = null
    private var halt: RpcException? = null

    /** Once every node was silent or rate limited, this scan asks nothing more. */
    val stopped: Boolean get() = halt != null

    /** The history read under way has had its share of transactions; what is left of it goes on later. */
    val full: Boolean get() = fetched >= ceiling

    /**
     * Lets the next history read [share] transactions. Each one may be held as long as the scan, so all of them
     * together stay within a limit.
     */
    fun allow(share: Int) {
        ceiling = minOf(MAX_TRANSACTIONS, fetched + share)
    }

    /** The share of one of [reads] histories, so that a long one cannot keep the others from being looked at. */
    fun share(reads: Int): Int = maxOf(1, MAX_TRANSACTIONS / maxOf(1, reads))

    /**
     * A slot finalized before anything of this scan was listed: a history read to its end is complete up to it,
     * since a node behind it is refused. 0 when no node told.
     */
    suspend fun finalizedSlot(): Long =
        proven ?: (request { rpc.finalizedSlot() }.getOrNull() ?: 0).also { proven = it }

    val silent: Boolean get() = halt is RpcException.Unreachable

    suspend fun <T> request(block: suspend () -> T): Result<T> {
        halt?.let { return Result.failure(it) }
        return try {
            Result.success(block())
        } catch (e: RpcException) {
            if (rpc.exhausted) halt = e
            failures += e
            Result.failure(e)
        }
    }

    private suspend fun <T> transaction(
        signature: String,
        slot: Long,
        avoided: Set<Node>,
        block: suspend () -> T,
    ): T? {
        if (stopped) return null
        val result = request(block)
        val silent = rpc.unanswered
        when {
            result.isSuccess -> unanswered.forget(signature)

            silent.isNotEmpty() -> unanswered.add(signature, slot, silent)

            // An error without the silent nodes says nothing about whether they would answer now.
            !stopped && avoided.isEmpty() -> unanswered.forget(signature)
        }
        return result.getOrNull()
    }

    /**
     * A transaction of a history or a stored one. A node that gave it no answer is not asked again until
     * [retryUnanswered] does, whatever the others say about it.
     */
    private suspend fun <T> read(
        signature: String,
        slot: Long,
        block: suspend (avoid: Set<Node>) -> T,
    ): T? {
        val avoid = unanswered.silentAbout(signature)
        if (stopped || !rpc.asksBesides(avoid)) return null
        val result = transaction(signature, slot, avoid) { block(avoid) }
        if (result == null && silent) lostTransaction = true
        return result
    }

    /** Asks every node for one remembered transaction; after an answer the next read examines it. */
    suspend fun retryUnanswered() {
        val (signature, waiting) = unanswered.next ?: return
        transaction(signature, waiting.slot, emptySet()) { rpc.transaction(signature, waiting.slot) { } }
    }

    /** Re-reads a transaction whose signature the node knows; a failure to read it changes nothing. */
    suspend fun reexamine(
        stored: List<ObservedTransfer>,
        found: TransactionStatus,
    ) {
        val old = stored.first()
        val finalized = found.status == SignatureStatus.Finalized
        val confirmation = if (finalized) Confirmation.Finalized else Confirmation.Confirmed
        val signature = old.signature.base58
        val listing = Listing(signature, old.position, confirmation, old.foundVia.first())
        val transfers =
            read(signature, found.slot) { avoid ->
                rpc.transaction(signature, found.slot, avoid) { json ->
                    detectTransfers(json, listing, recipients)
                        .map { it.copy(blockTime = it.blockTime ?: old.blockTime) }
                }
            }
        if (transfers == null) {
            stored.forEach { unread += it.foundVia }
            return
        }
        examined[signature] = transfers
        ledger.record(signature, finalized, transfers)
    }

    /** Returns false when the transaction could not be examined. */
    suspend fun examine(
        entry: SignatureInfo,
        via: Address,
        position: Int,
    ): Boolean {
        val confirmation = if (entry.finalized) Confirmation.Finalized else Confirmation.Confirmed
        val known = examined[entry.signature]
        val found =
            when {
                // Read in one block and listed in another: two forks, so neither is believed.
                known != null && known.any { it.slot != entry.slot } -> {
                    return false
                }

                known != null -> {
                    known.map { it.seenAgain(via, confirmation, position) }
                }

                entry.failed -> {
                    unanswered.forget(entry.signature)
                    emptyList()
                }

                else -> {
                    fetched++
                    read(entry.signature, entry.slot) { avoid ->
                        val listing = Listing(entry.signature, position, confirmation, via)
                        rpc.transaction(entry.signature, entry.slot, avoid) { json ->
                            detectTransfers(json, listing, recipients)
                                .map { it.copy(blockTime = it.blockTime ?: entry.blockTime) }
                        }
                    }?.also { received++ } ?: return false
                }
            }
        examined[entry.signature] = found
        ledger.record(entry.signature, entry.finalized, found)
        return true
    }

    private fun ObservedTransfer.seenAgain(
        via: Address,
        confirmation: Confirmation,
        position: Int,
    ): ObservedTransfer =
        copy(
            foundVia = foundVia + via,
            confirmation = maxOf(this.confirmation, confirmation),
            position = minOf(this.position, position),
        )
}
