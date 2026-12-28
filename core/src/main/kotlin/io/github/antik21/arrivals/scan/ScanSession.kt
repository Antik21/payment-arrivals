package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.Listing
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.detect.detectTransfers
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import io.github.antik21.arrivals.rpc.SignatureStatus
import io.github.antik21.arrivals.rpc.TransactionStatus

/** What the reads of one scan share: the rate limit, failures and transactions already examined. */
internal class ScanSession(
    val rpc: RpcClient,
    private val recipients: Set<Address>,
    val ledger: Ledger,
    val pageSize: Int,
    private val unanswered: Unanswered,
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
    private var halt: RpcException? = null

    /** A rate limit or a request nobody answered ends the requests of this scan. */
    val stopped: Boolean get() = halt != null

    val silent: Boolean get() = halt is RpcException.Unreachable

    suspend fun <T> request(block: suspend () -> T): Result<T> {
        halt?.let { return Result.failure(it) }
        return try {
            Result.success(block())
        } catch (e: RpcException) {
            val unanswered = e is RpcException.Unreachable && e.status == null
            if (e is RpcException.RateLimited || unanswered) halt = e
            failures += e
            Result.failure(e)
        }
    }

    private suspend fun <T> transaction(
        signature: String,
        slot: Long,
        block: suspend () -> T,
    ): T? {
        if (stopped) return null
        val result = request(block)
        if (silent) {
            unanswered.add(signature, slot)
        } else if (!stopped) {
            unanswered.forget(signature)
        }
        return result.getOrNull()
    }

    /** A transaction of a history or a stored one: not asked while it waits for its turn in [retryUnanswered]. */
    private suspend fun <T> read(
        signature: String,
        slot: Long,
        block: suspend () -> T,
    ): T? {
        if (stopped || signature in unanswered) return null
        val result = transaction(signature, slot, block)
        if (silent) lostTransaction = true
        return result
    }

    /** Asks for one remembered transaction; after any answer the next read examines it. */
    suspend fun retryUnanswered() {
        val (signature, slot) = unanswered.next ?: return
        transaction(signature, slot) { rpc.transaction(signature, slot) }
    }

    /** Re-reads a transaction whose signature the node knows; a failure to read it changes nothing. */
    suspend fun reexamine(
        stored: List<ObservedTransfer>,
        found: TransactionStatus,
    ) {
        val old = stored.first()
        val finalized = found.status == SignatureStatus.Finalized
        val confirmation = if (finalized) Confirmation.Finalized else Confirmation.Confirmed
        val listing = Listing(old.signature, old.position, confirmation, old.foundVia.first())
        val transfers =
            read(old.signature, found.slot) {
                detectTransfers(rpc.transaction(old.signature, found.slot), listing, recipients)
                    .map { it.copy(blockTime = it.blockTime ?: old.blockTime) }
            }
        if (transfers == null) {
            stored.forEach { unread += it.foundVia }
            return
        }
        examined[old.signature] = transfers
        ledger.record(old.signature, finalized, transfers)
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
                known != null -> {
                    known.map { it.seenAgain(via, confirmation, position) }
                }

                entry.failed -> {
                    unanswered.forget(entry.signature)
                    emptyList()
                }

                else -> {
                    read(entry.signature, entry.slot) {
                        val listing = Listing(entry.signature, position, confirmation, via)
                        detectTransfers(rpc.transaction(entry.signature, entry.slot), listing, recipients)
                            .map { it.copy(blockTime = it.blockTime ?: entry.blockTime) }
                    } ?: return false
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
