package io.github.antik21.arrivals.sample.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.logic.RefundNote

@Immutable
data class OrderDetailsUi(
    val orderId: String,
    val amount: AmountUi,
    val note: String?,
    val recipient: String,
    val reference: String,
    val created: String,
    val expires: String,
    val status: OrderStatusUi,
    val transfers: List<TransferUi> = emptyList(),
    val issues: List<IssueUi> = emptyList(),
    val refund: RefundUi? = null,
    val label: String? = null,
    val check: CheckUi = CheckUi.Current,
    val vanished: List<String> = emptyList(),
    /** The refund form closed by itself because a refund of the order changed. */
    val formClosed: Boolean = false,
    /** The order still takes a payment: its request screen can be opened again. */
    val canShowCode: Boolean = false,
)

/** [payer] is null when the chain does not tell whom to refund. [time] is null when the block time is unknown. */
@Immutable
data class TransferUi(
    val signature: String,
    val amount: AmountUi,
    val payer: String?,
    val time: String?,
    val finalized: Boolean,
    val refundState: TransferRefundUi,
    /** An earlier refund attempt of this amount that certainly moved nothing. */
    val failedRefund: String? = null,
    val refunded: RefundedUi? = null,
)

/** How the app knows a refunded amount. */
enum class RefundProof {
    /** The landed transaction is the one the app built. */
    Chain,

    /** The wallet sent it by itself: the amount is what was asked of it. */
    Requested,

    /** The person said they found it. */
    Stated,
}

@Immutable
data class RefundedUi(
    val amount: String,
    val proof: RefundProof = RefundProof.Chain,
    /** The part of [amount] that rests on the person's word, when the rest was seen on chain. */
    val stated: String? = null,
)

/** Why a statement about an undetermined refund was not taken. */
enum class DismissUi { StillPossible, Unreachable, NotOnChain, StorageFailed }

@Immutable
sealed interface TransferRefundUi {
    data object Available : TransferRefundUi

    /** A confirmed transfer can still vanish, so refunding it could be a loss. */
    data object AwaitingFinality : TransferRefundUi

    data class Refunded(
        val amount: String,
        val proof: RefundProof = RefundProof.Chain,
    ) : TransferRefundUi

    data class PartlyRefunded(
        val amount: String,
        val proof: RefundProof = RefundProof.Chain,
    ) : TransferRefundUi

    /** A refund is under way; no other one of this transfer can be made. */
    data class InProgress(
        val signature: String?,
        val notes: Set<RefundNote> = emptySet(),
    ) : TransferRefundUi

    /** Nobody can tell whether the refund was sent; the person has to check. */
    data class Undetermined(
        val refundId: String,
        val signature: String?,
        /** "It was not sent" is offered only once the transaction can no longer land. */
        val canDismiss: Boolean = false,
        val answer: DismissUi? = null,
        /** What to look for in the sending wallet. */
        val amount: String = "",
        val destination: String = "",
        val time: String = "",
        val memo: String = "",
        /** True when the transaction is the one the app built, so that it has a known end of life. */
        val bounded: Boolean = false,
        val notes: Set<RefundNote> = emptySet(),
        /** Refunds of this amount already counted for the payment. */
        val counted: Int = 0,
    ) : TransferRefundUi

    /** For assets the library cannot build a refund for. */
    data object Manual : TransferRefundUi
}

/** The open refund form for one transfer. */
@Immutable
data class RefundUi(
    val transferSignature: String,
    val amount: String,
    val tokenSymbol: String,
    val recipient: RefundRecipientUi,
    val amountError: AmountError? = null,
    val step: RefundStepUi = RefundStepUi.Editing,
    /** Set when signing needs its own yes: the amount gives back more than can safely be called excess. */
    val beyond: BeyondUi? = null,
    /** While an excess is due and this payment did not make it: the transactions that did. */
    val excessFrom: List<String> = emptyList(),
    /** How much of this payment can still be refunded, with its unit. */
    val available: String? = null,
    /** Grows when the app sets the texts itself. */
    val revision: Int = 0,
)

@Immutable
sealed interface BeyondUi {
    /** [amount] of the order is already returned or on its way. */
    data class Returned(
        val amount: String,
    ) : BeyondUi

    /** Nothing was returned yet, but the amount is more than the excess. */
    data object MoreThanExcess : BeyondUi

    /** The excess it gives back is not final and can still vanish. */
    data object NotFinal : BeyondUi
}

@Immutable
sealed interface RefundRecipientUi {
    /** Where the money goes; shown in full before signing. */
    val address: String

    data class Known(
        override val address: String,
    ) : RefundRecipientUi

    /** The payer could not be determined: the receiver asks them for an address. */
    data class Ask(
        override val address: String,
        val error: AddressError? = null,
        /** Why the library refused the previous destination, in its words. */
        val refusal: String? = null,
    ) : RefundRecipientUi
}

@Immutable
sealed interface RefundStepUi {
    data object Editing : RefundStepUi

    data object InWallet : RefundStepUi

    /** Sent is not confirmed. */
    data class Sent(
        val signature: String,
    ) : RefundStepUi

    /** What became of the refund asked for in this form. */
    data class Finished(
        val landed: Boolean,
        val signature: String?,
        /** It rests on the person's word only. */
        val stated: Boolean = false,
    ) : RefundStepUi

    /** [canRetry] is false while the refund may still have happened. */
    data class Problem(
        val problem: RefundProblem,
        val canRetry: Boolean,
    ) : RefundStepUi
}

enum class RefundProblem(
    @param:StringRes val title: Int,
    @param:StringRes val message: Int,
) {
    NoWallet(R.string.refund_not_sent, R.string.refund_problem_no_wallet),
    Refused(R.string.refund_not_sent, R.string.refund_problem_refused),
    Timeout(R.string.refund_not_sent, R.string.refund_problem_timeout),
    WrongAccount(R.string.refund_not_sent, R.string.refund_problem_account),
    WalletFailed(R.string.refund_not_sent, R.string.refund_problem_wallet),
    NodeUnavailable(R.string.refund_not_sent, R.string.refund_problem_node),
    NotRefundable(R.string.refund_not_sent, R.string.refund_problem_not_refundable),
    Unanswered(R.string.refund_unknown, R.string.refund_problem_unanswered),
    UnansweredTimeout(R.string.refund_unknown, R.string.refund_problem_unanswered_timeout),
    Changed(R.string.refund_unknown, R.string.refund_problem_changed),
    NotAccepted(R.string.refund_unknown, R.string.refund_problem_not_accepted),
    Unconfirmed(R.string.refund_unknown, R.string.refund_problem_unconfirmed),
    NotSaved(R.string.refund_not_sent, R.string.refund_problem_not_saved),
    SignedNotSaved(R.string.refund_not_sent, R.string.refund_problem_signed_not_saved),
    NotAcceptedNoSol(R.string.refund_unknown, R.string.refund_problem_no_sol),
    NotAcceptedNoTokens(R.string.refund_unknown, R.string.refund_problem_no_tokens),
    Open(R.string.refund_unknown, R.string.refund_problem_open),
    Busy(R.string.refund_not_sent, R.string.refund_problem_busy),
    NotFinal(R.string.refund_not_sent, R.string.refund_problem_not_final),
    Unchecked(R.string.refund_not_sent, R.string.refund_problem_unchecked),
    StorageFailed(R.string.refund_unknown, R.string.refund_problem_storage),
}
