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
) {
    val failures = mutableListOf<RpcException>()
    private val examined = mutableMapOf<String, List<ObservedTransfer>>()
    private var rateLimit: RpcException.RateLimited? = null

    val rateLimited: Boolean get() = rateLimit != null

    /** After the first rate limit no further request is made. */
    suspend fun <T> request(block: suspend () -> T): Result<T> {
        rateLimit?.let { return Result.failure(it) }
        return try {
            Result.success(block())
        } catch (e: RpcException) {
            if (e is RpcException.RateLimited) rateLimit = e
            failures += e
            Result.failure(e)
        }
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
            request {
                detectTransfers(rpc.transaction(old.signature, found.slot), listing, recipients)
                    .map { it.copy(blockTime = it.blockTime ?: old.blockTime) }
            }.getOrNull() ?: return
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
                    emptyList()
                }

                else -> {
                    request {
                        val listing = Listing(entry.signature, position, confirmation, via)
                        detectTransfers(rpc.transaction(entry.signature, entry.slot), listing, recipients)
                            .map { it.copy(blockTime = it.blockTime ?: entry.blockTime) }
                    }.getOrNull() ?: return false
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
