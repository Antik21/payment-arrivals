package io.github.antik21.arrivals.sample.screen

import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.model.RefundStepUi

/** The open refund form, with what the person saw when it opened. */
internal data class RefundForm(
    val transfer: TransferKey,
    /** Refunded so far, as shown: the flow refuses to build if the store now says otherwise. */
    val refunded: ULong,
    val history: String,
    val amount: String,
    /** The amount the app itself put in the field, until the person types. */
    val prefill: ULong?,
    val address: String = "",
    val addressMissing: Boolean = false,
    /** The library's refusal of the last destination: from then on the address is asked for. */
    val refusal: String? = null,
    val refusalShown: Boolean = false,
    val step: RefundStepUi = RefundStepUi.Editing,
    /** The record this form's signature request made. */
    val attempt: String? = null,
) {
    /** False once a signature was asked for and it may have been given. */
    val editable: Boolean
        get() = step == RefundStepUi.Editing || (step is RefundStepUi.Problem && step.canRetry)

    fun isStale(
        records: List<RefundRecord>,
        orderId: String,
    ): Boolean = editable && records.history(orderId) != history
}

// Of the whole order: the excess, and so the suggestion, depends on refunds of its other transfers too.
internal fun List<RefundRecord>.history(orderId: String): String =
    filter { it.orderId == orderId }.map { "${it.id}:${it.state}" }.sorted().joinToString(",")

/** The form as the stored record now tells it, once a signature was asked for. */
internal fun RefundForm.followed(records: List<RefundRecord>): RefundForm {
    if (editable || step == RefundStepUi.InWallet) return this
    val record = records.firstOrNull { it.id == attempt } ?: return this
    return when {
        record.state.isOpen -> {
            this
        }

        else -> {
            val stated = record.state == RefundState.Reported
            copy(step = RefundStepUi.Finished(record.state.isSettled, record.signature, stated))
        }
    }
}

private const val OPEN = "refund"
private const val HISTORY = "refund-history"
private const val AMOUNT = "refund-amount"
private const val ADDRESS = "refund-address"

/** Only an untouched or typed form is kept; from the signature request on, the stored refunds tell the story. */
internal fun SavedStateHandle.keep(form: RefundForm?) {
    val kept = form?.takeIf { it.step == RefundStepUi.Editing }
    this[OPEN] =
        kept?.let { "${it.transfer.signature} ${it.transfer.recipient.base58} ${it.refunded} ${it.prefill ?: ""}" }
    this[HISTORY] = kept?.history
    this[AMOUNT] = kept?.amount
    this[ADDRESS] = kept?.address
}

internal fun SavedStateHandle.refundForm(): RefundForm? {
    val open = get<String>(OPEN)?.split(' ') ?: return null
    return RefundForm(
        transfer = TransferKey(open[0], Address(open[1])),
        refunded = open[2].toULong(),
        history = get<String>(HISTORY).orEmpty(),
        amount = get<String>(AMOUNT).orEmpty(),
        prefill = open[3].toULongOrNull(),
        address = get<String>(ADDRESS).orEmpty(),
    )
}
