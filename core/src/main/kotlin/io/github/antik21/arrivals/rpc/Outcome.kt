package io.github.antik21.arrivals.rpc

// A status is cached for 300 blocks and lands at most 150 before the last valid height; 10 are spare.
private const val CACHED_AFTER_LAST_VALID = 140L

// Everything from one node: a height of one and an absence on another prove nothing together.
internal suspend fun Node.outcome(
    signature: String,
    lastValidBlockHeight: Long,
): TransactionOutcome {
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
