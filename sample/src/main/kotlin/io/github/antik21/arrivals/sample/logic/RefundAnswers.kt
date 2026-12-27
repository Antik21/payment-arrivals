package io.github.antik21.arrivals.sample.logic

sealed interface RefundAttempt {
    data class Sent(
        val signature: String,
    ) : RefundAttempt

    /** Signed and recorded, but the node did not take it; the same bytes are sent again later. */
    data class NotAccepted(
        val signature: String,
    ) : RefundAttempt

    data object AlreadyOpen : RefundAttempt

    data object Busy : RefundAttempt

    /** A matching refund is on chain but not final, so it is not counted yet. */
    data object NotFinalYet : RefundAttempt

    /** The history could not be checked for an earlier refund; asking again goes ahead. */
    data object Unchecked : RefundAttempt

    /** Nothing was signed. */
    data class Refused(
        val problem: WalletProblem,
    ) : RefundAttempt

    data class Unanswered(
        val problem: WalletProblem,
    ) : RefundAttempt

    data object ChangedByWallet : RefundAttempt

    /** [reason] is the library's own wording. */
    data class AddressRequired(
        val reason: String,
    ) : RefundAttempt

    /** What was already refunded is not what the person saw: nothing was built. */
    data object Outdated : RefundAttempt

    data object NotRefundable : RefundAttempt

    data object NodeUnavailable : RefundAttempt
}

/** The answer to "I found it, it was sent". */
enum class ReportAnswer {
    Taken,
    NotOnChain,
    Unreachable,

    /** A matching refund was seen that is not final yet. */
    Pending,

    /** The history was not read completely; saying it again is accepted. */
    Incomplete,
}

/** The answer to "it was not sent". */
enum class DismissAnswer { Closed, StillPossible, Landed, Unreachable, Pending, Incomplete }
