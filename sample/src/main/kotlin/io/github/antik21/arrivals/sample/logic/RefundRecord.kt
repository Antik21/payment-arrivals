package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import java.time.Instant

enum class RefundState {
    /** The wallet may have been asked; no signature is stored yet. */
    Signing,

    /** The signature is stored; the transaction may or may not be on the network. */
    Signed,

    /** Nobody can tell whether money left. Only the person may close it. */
    Undetermined,

    /** Finalized on chain. */
    Landed,

    /** Failed on chain for good. */
    Failed,

    /** Nothing was signed, or it did not land and never can. */
    Void,

    /** The person stated that no money left, and the chain could no longer take the transaction. */
    Dismissed,

    /** The person found the refund in the wallet's history: it counts as sent. */
    Reported,
    ;

    /** While one is open, no other refund of the same transfer is built. */
    val isOpen: Boolean get() = this == Signing || this == Signed || this == Undetermined

    /** The money is back: landed on chain or found by the person. */
    val isSettled: Boolean get() = this == Landed || this == Reported

    /** Closed on a person's word, which the chain may still contradict. */
    val isStated: Boolean get() = this == Reported || this == Dismissed
}

/** The transfer a refund returns: one transaction can deliver to two of the receiver's wallets. */
data class TransferKey(
    val signature: String,
    val recipient: Address,
)

class RefundRecord(
    val id: String,
    val orderId: String,
    val transfer: TransferKey,
    val destination: Address,
    val amount: TokenAmount,
    val lastValidBlockHeight: Long,
    val createdAt: Instant,
    val state: RefundState = RefundState.Signing,
    val signature: String? = null,
    val signed: ByteArray? = null,
    /** True when [signature] is known to sign the transaction this app built, so [lastValidBlockHeight] bounds it. */
    val verified: Boolean = false,
    /** True once the chain can no longer take the transaction: only then may the person say it was not sent. */
    val expired: Boolean = false,
)

/** Why the card of an open refund cannot say more. */
enum class RefundNote {
    /** Not shown: the chain has answered about this refund in this run of the app. */
    Checked,

    /** The last search of the history failed for a reason nobody expected. */
    SearchFailed,

    /** The last check failed for a reason nobody expected. */
    CheckFailed,

    /** The node cannot be asked, or has not been able to answer for too long. */
    Offline,

    /** The last search did not read the whole history of the sending account. */
    HistoryUnread,

    /** A matching refund was seen that is not final yet: nothing may be said about it. */
    SeenNotFinal,
}

interface RefundStore {
    suspend fun all(): List<RefundRecord>

    /** Records money the chain shows as sent, without the checks of [reserve]: it has already left. */
    suspend fun add(record: RefundRecord)

    /**
     * Saves [record] unless its transfer has an open refund or landed refunds plus this one exceed [limit].
     * The check and the insert are one transaction.
     */
    suspend fun reserve(
        record: RefundRecord,
        limit: TokenAmount,
    ): Boolean

    /** False unless the record was still [RefundState.Signing]. */
    suspend fun markSigned(
        id: String,
        signature: String,
        signed: ByteArray?,
        verified: Boolean,
    ): Boolean

    /** Changes an open record only. */
    suspend fun markUndetermined(
        id: String,
        signature: String? = null,
    )

    suspend fun markExpired(id: String)

    /** The chain shows this record's money as [signature]: whatever it was closed as, it is landed. */
    suspend fun land(
        id: String,
        signature: String,
    )

    /** Changes a record closed on a person's word only. */
    suspend fun correct(
        id: String,
        state: RefundState,
    )

    /** Changes an open record only. */
    suspend fun close(
        id: String,
        state: RefundState,
    )
}

/** It no longer says which payment it returned: only a person can tell whether that was this one. */
val RefundRecord.damaged: Boolean get() = signatureOrNull(transfer.signature) == null

/** Records of the order that moved or may have moved money for an unknown payment of it. */
fun List<RefundRecord>.damaged(orderId: String): List<RefundRecord> =
    filter { it.orderId == orderId && it.damaged && (it.state.isOpen || it.state.isSettled) }

/** What of [transfer] is already refunded, in base units: landed on chain or reported by the person. */
fun List<RefundRecord>.settled(transfer: TransferKey): ULong =
    filter { it.transfer == transfer && it.state.isSettled }
        .sumOf { it.amount.baseUnits }

fun List<RefundRecord>.open(transfer: TransferKey): RefundRecord? =
    firstOrNull { it.transfer == transfer && it.state.isOpen }

/** The refunds of an order as one value: what a form was filled in from, to compare with what is stored. */
fun List<RefundRecord>.history(orderId: String): String =
    filter { it.orderId == orderId }.map { "${it.id}:${it.state}" }.sorted().joinToString(",")
