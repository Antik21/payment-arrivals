package io.github.antik21.arrivals.sample.model

import androidx.compose.runtime.Immutable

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
)

@Immutable
sealed interface TransferRefundUi {
    data object Available : TransferRefundUi

    /** A confirmed transfer can still vanish, so refunding it could be a loss. */
    data object AwaitingFinality : TransferRefundUi

    data class Refunded(
        val amount: String,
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
)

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

    data object Failed : RefundStepUi
}
