package io.github.antik21.arrivals.sample.model

import androidx.compose.runtime.Immutable

/** Mirrors the issues of the library. [signature] is the transaction concerned. */
@Immutable
sealed interface IssueUi {
    val signature: String

    data class Overpaid(
        override val signature: String,
        val excess: String,
    ) : IssueUi

    data class DuplicatePayment(
        override val signature: String,
        val amount: String,
    ) : IssueUi

    data class LatePayment(
        override val signature: String,
    ) : IssueUi

    /** [amount] carries the asset's own unit, for example "0.5 SOL". */
    data class WrongAsset(
        override val signature: String,
        val amount: String,
    ) : IssueUi

    data class Ambiguous(
        override val signature: String,
    ) : IssueUi
}
