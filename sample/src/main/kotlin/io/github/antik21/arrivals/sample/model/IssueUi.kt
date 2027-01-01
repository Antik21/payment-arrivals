package io.github.antik21.arrivals.sample.model

import androidx.compose.runtime.Immutable

/** A refund of the order whose outcome is not known yet; [transferSignature] is where it can be seen. */
data class PendingRefundUi(
    val transferSignature: String,
    /** True when only the person can tell. */
    val unresolved: Boolean,
)

/** Mirrors the issues of the library. [signature] is the transaction concerned. */
@Immutable
sealed interface IssueUi {
    val signature: String

    data class Overpaid(
        override val signature: String,
        val excess: String,
        /** Refunded since: nothing is left to do. */
        val settled: Boolean = false,
        val pending: PendingRefundUi? = null,
        /** The part of [settled] that rests on the person's word. */
        val stated: String? = null,
    ) : IssueUi

    data class DuplicatePayment(
        override val signature: String,
        val amount: String,
        /** Refunded since: nothing is left to do. */
        val settled: Boolean = false,
        val pending: PendingRefundUi? = null,
        val stated: String? = null,
    ) : IssueUi

    data class LatePayment(
        override val signature: String,
        val pending: PendingRefundUi? = null,
        val settled: Boolean = false,
        val stated: String? = null,
    ) : IssueUi

    /** [amount] carries the asset's own unit, for example "0.5 SOL". */
    data class WrongAsset(
        override val signature: String,
        val amount: String,
    ) : IssueUi

    data class Ambiguous(
        override val signature: String,
    ) : IssueUi

    /** A kind this version of the app does not know. */
    data object Unrecognised : IssueUi {
        override val signature = ""
    }
}
