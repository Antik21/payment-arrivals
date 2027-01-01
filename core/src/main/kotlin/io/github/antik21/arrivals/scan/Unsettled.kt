package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.SignatureStatus
import io.github.antik21.arrivals.rpc.TransactionStatus

/**
 * Asks about every stored transfer that is not finalized, by its own signature. Histories are never evidence that
 * one is gone: a node with holes lists less, and what is marked as read may already be past it.
 */
internal suspend fun ScanSession.checkUnsettled() {
    val bySignature = ledger.unsettled().groupBy { it.signature.base58 }
    if (bySignature.isEmpty()) return
    // Read first: only a status answered from at least this slot may say a transaction below it is gone.
    val finalizedSlot = finalizedSlot().takeIf { it > 0 } ?: return
    for (chunk in bySignature.keys.chunked(MAX_STATUSES)) {
        val answer = request { rpc.signatureStatuses(chunk) }.getOrNull() ?: return
        chunk.zip(answer.statuses).forEach { (signature, found) ->
            val transfers = bySignature.getValue(signature)
            settle(transfers, found, current = answer.slot >= finalizedSlot, finalizedSlot)
            // One by one, so a rate limit or cancellation further on never undoes what was learned.
            ledger.save()
        }
    }
}

private suspend fun ScanSession.settle(
    transfers: List<ObservedTransfer>,
    found: TransactionStatus?,
    current: Boolean,
    finalizedSlot: Long,
) {
    // "Unknown" from a node that is behind, or about a slot not finalized yet, says nothing.
    if (found != null ||
        (current && transfers.all { it.slot <= finalizedSlot })
    ) {
        checked += transfers.first().signature.base58
    }
    when {
        found == null -> {
            if (current) transfers.filter { it.slot <= finalizedSlot }.forEach(ledger::drop)
        }

        found.status == SignatureStatus.Failed -> {
            transfers.forEach(ledger::remove)
        }

        // Read again: a transaction can land on another fork with other amounts.
        found.status == SignatureStatus.Finalized || transfers.any { it.confirmation == Confirmation.Dropped } -> {
            reexamine(transfers, found)
        }
    }
}

private const val MAX_STATUSES = 256
