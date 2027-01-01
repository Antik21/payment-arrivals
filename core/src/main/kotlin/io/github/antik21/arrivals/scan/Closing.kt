package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.deriveTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.ReconciliationResult
import io.github.antik21.arrivals.reconcile.normalize

/** What [Scanner.close] did: [closed] may be forgotten, every order of [refused] stays open. */
public class CloseResult(
    closed: List<PaymentOrder>,
    refused: List<CloseRefusal>,
) {
    public val closed: List<PaymentOrder> = closed.toList()
    public val refused: List<CloseRefusal> = refused.toList()

    override fun equals(other: Any?): Boolean =
        other is CloseResult && closed == other.closed && refused == other.refused

    override fun hashCode(): Int = listOf(closed, refused).hashCode()

    override fun toString(): String = "CloseResult(closed=${closed.map { it.id }}, refused=$refused)"
}

public class CloseRefusal(
    public val order: PaymentOrder,
    public val reason: Reason,
) {
    /** Later releases may add reasons, and say so in the changelog (ADR 0029). */
    public enum class Reason {
        /** A transfer of the order can still vanish with a fork: close once it is finalized or gone. */
        NotFinalized,

        /**
         * The given result is not about what is stored: a transfer arrived, vanished or changed, its confirmation
         * included, since the scan behind it. Reconcile again.
         */
        ResultOutOfDate,
    }

    override fun equals(other: Any?): Boolean = other is CloseRefusal && order == other.order && reason == other.reason

    override fun hashCode(): Int = listOf(order, reason).hashCode()

    override fun toString(): String = "CloseRefusal(order=${order.id}, reason=$reason)"
}

/** [remember] is written before [forget], so that a store stopping in between loses nothing. */
internal class ClosePlan(
    val result: CloseResult,
    val remember: Map<String, String>,
    val forget: Map<String, String?>,
    val references: Set<Address>,
)

internal suspend fun planClose(
    orders: List<PaymentOrder>,
    stored: Stored,
    seen: ReconciliationResult,
    genesisHash: String,
): ClosePlan {
    val shown =
        orders.associate { order ->
            val result = requireNotNull(seen.orders[order.id]) { "Order ${order.id} is not in the result" }
            order.reference to result.transfers
        }
    val refused =
        orders.mapNotNull { order ->
            refusal(stored, order.reference, shown.getValue(order.reference))?.let { CloseRefusal(order, it) }
        }
    val closing = orders - refused.map { it.order }.toSet()
    val references = closing.map { it.reference }.toSet()
    val remember = LinkedHashMap<String, String>()
    references.forEach { reference ->
        remember[closedKey(reference)] = encodeClosed(genesisHash)
        shown.getValue(reference).forEach { transfer ->
            remember[countedKey(reference, transfer.signature)] = encodeClosed(genesisHash)
        }
    }
    val closed = stored.closed.keys + references
    val accounts = closing.map { deriveTokenAddress(it.recipient, it.token.mint) }
    val forget = LinkedHashMap<String, String?>()
    // A dropped transfer stays and is asked about: should it return, nobody has counted it. One listed by the history
    // of another address stays too: an open order that it names needs it.
    stored.transfers
        .filter { transfer ->
            transfer.confirmation != Confirmation.Dropped &&
                transfer.accountKeys.any { it in references } &&
                transfer.foundVia.all { it in closed || it in accounts || it == transfer.recipient }
        }.forEach { forget[it.storeKey()] = null }
    references.forEach { forget[historyKey(it)] = null }
    return ClosePlan(CloseResult(closing, refused), remember, forget, references)
}

private fun refusal(
    stored: Stored,
    reference: Address,
    shown: List<ObservedTransfer>,
): CloseRefusal.Reason? {
    val arrived = stored.transfers.filter { reference in it.accountKeys && it.confirmation != Confirmation.Dropped }
    val recorded = stored.closed[reference].orEmpty()
    return when {
        arrived.any { it.confirmation == Confirmation.Confirmed } -> CloseRefusal.Reason.NotFinalized
        facts(normalize(arrived), recorded) != facts(shown, recorded) -> CloseRefusal.Reason.ResultOutOfDate
        else -> null
    }
}

/** What a decision to close rests on, of the transfers not counted by an earlier one. */
private fun facts(
    transfers: List<ObservedTransfer>,
    recorded: Set<Signature>,
): Set<List<Any?>> =
    transfers
        .filter { it.signature !in recorded }
        .map { listOf(it.signature, it.recipient, it.asset, it.amount, it.confirmation, it.blockTime) }
        .toSet()
