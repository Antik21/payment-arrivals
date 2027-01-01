package io.github.antik21.arrivals.sample.present

import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.Issue
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.refund.refundMemo
import io.github.antik21.arrivals.sample.logic.OrderView
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.damaged
import io.github.antik21.arrivals.sample.logic.excess
import io.github.antik21.arrivals.sample.logic.minusToZero
import io.github.antik21.arrivals.sample.logic.open
import io.github.antik21.arrivals.sample.logic.pays
import io.github.antik21.arrivals.sample.logic.refundKey
import io.github.antik21.arrivals.sample.logic.settled
import io.github.antik21.arrivals.sample.logic.signatureOrNull
import io.github.antik21.arrivals.sample.model.DismissUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundedUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
import io.github.antik21.arrivals.sample.model.UnreadPaymentUi
import java.time.Instant

fun OrderView.detailsUi(
    refunds: List<RefundRecord>,
    answers: Map<String, DismissUi> = emptyMap(),
    notes: Map<String, Set<RefundNote>> = emptyMap(),
) = OrderDetailsUi(
    orderId = order.id,
    amount = order.amountUi(),
    note = order.message,
    recipient = order.recipient.base58,
    reference = order.reference.base58,
    created = formatTime(order.createdAt),
    expires = formatTime(order.expiresAt),
    status = shownStatus(),
    transfers = result.transfers.map { transferUi(it, refunds, answers, notes) },
    issues = issuesUi(refunds),
    label = order.label,
    check = checkUi(),
    vanished = vanishedUi(),
    noticeUnsaved = unsaved,
    unread = unreadUi(refunds, answers, notes),
)

private fun OrderView.unreadUi(
    refunds: List<RefundRecord>,
    answers: Map<String, DismissUi>,
    notes: Map<String, Set<RefundNote>>,
): List<UnreadPaymentUi> {
    val read = result.transfers.mapNotNull { it.refundKey(order) }.toSet()
    return refunds
        .filter { it.orderId == order.id && it.transfer !in read }
        .map { it.transfer }
        .distinct()
        .map { key ->
            val mine = refunds.filter { it.transfer == key }
            val open = openState(mine.open(key), refunds, answers, notes)
            UnreadPaymentUi(key.signature, open, refunded(key, mine), signatureOrNull(key.signature) == null)
        }.filter { it.open != null || it.refunded != null }
}

private fun OrderView.transferUi(
    transfer: ObservedTransfer,
    refunds: List<RefundRecord>,
    answers: Map<String, DismissUi>,
    notes: Map<String, Set<RefundNote>>,
): TransferUi {
    val key = transfer.refundKey(order)
    val mine = refunds.filter { it.transfer == key }
    val last = mine.maxByOrNull { it.createdAt }
    // Only an attempt that had a signature is worth recalling: a declined one was seen by the person.
    val failed =
        last?.takeIf { it.signature != null && (it.state == RefundState.Failed || it.state == RefundState.Void) }
    return TransferUi(
        signature = transfer.signature.base58,
        amount = transfer.amountUi(order),
        payer = transfer.payer?.base58,
        time = transfer.blockTime?.let { formatTime(it) },
        finalized = transfer.confirmation == Confirmation.Finalized,
        refundState = key?.let { refundState(transfer, it, mine, answers, notes) } ?: TransferRefundUi.Manual,
        failedRefund = failed?.let { order.amountUi(it.amount).text },
        refunded = key?.let { refunded(it, mine) },
        payment = key != null,
    )
}

/** Also while unchecked: the request screen hides the code until a check is complete. */
fun OrderView.takesPayment(now: Instant): Boolean =
    status !is OrderStatus.Paid && status != OrderStatus.Expired && !now.isAfter(order.expiresAt)

/** Whether the library can build a refund of [transfer] at all. */
fun OrderView.refundable(transfer: ObservedTransfer): Boolean =
    transfer.pays(order) &&
        result.issues.none { it is Issue.Ambiguous && it.signature == transfer.signature }

private fun OrderView.refunded(
    key: TransferKey,
    refunds: List<RefundRecord>,
): RefundedUi? {
    val units = refunds.settled(key)
    if (units == 0uL) return null
    val proof =
        when {
            refunds.any { it.state == RefundState.Reported } -> RefundProof.Stated
            refunds.any { it.state == RefundState.Landed && !it.verified } -> RefundProof.Requested
            else -> RefundProof.Chain
        }
    val word = refunds.filter { it.transfer == key && it.state == RefundState.Reported }.sumOf { it.amount.baseUnits }
    val stated = word.takeIf { it != 0uL && it < units }
    return RefundedUi(
        order.amountUi(TokenAmount(units, order.token.decimals)).text,
        proof,
        stated?.let { order.amountUi(TokenAmount(it, order.token.decimals)).text },
    )
}

private fun OrderView.refundState(
    transfer: ObservedTransfer,
    key: TransferKey,
    refunds: List<RefundRecord>,
    answers: Map<String, DismissUi>,
    notes: Map<String, Set<RefundNote>>,
): TransferRefundUi {
    if (!refundable(transfer)) return TransferRefundUi.Manual
    openState(refunds.open(key), refunds, answers, notes)?.let { return it }
    val settled = refunds.settled(key)
    val done = refunded(key, refunds)
    return when {
        transfer.confirmation != Confirmation.Finalized -> TransferRefundUi.AwaitingFinality
        done == null -> TransferRefundUi.Available
        settled >= transfer.amount.baseUnits -> TransferRefundUi.Refunded(done.amount, done.proof)
        else -> TransferRefundUi.PartlyRefunded(done.amount, done.proof)
    }
}

private fun OrderView.openState(
    open: RefundRecord?,
    refunds: List<RefundRecord>,
    answers: Map<String, DismissUi>,
    notes: Map<String, Set<RefundNote>>,
): TransferRefundUi? =
    when {
        open == null -> {
            null
        }

        open.state == RefundState.Undetermined -> {
            TransferRefundUi.Undetermined(
                open.id,
                open.signature,
                open.expired,
                answers[open.id],
                order.amountUi(open.amount).text,
                open.destination.base58,
                formatTime(open.createdAt),
                signatureOrNull(open.transfer.signature)?.let { refundMemo(order, it) }.orEmpty(),
                open.verified,
                notes[open.id].orEmpty(),
                refunds.count {
                    it.state.isSettled && it.amount == open.amount && it.destination == open.destination
                },
            )
        }

        else -> {
            TransferRefundUi.InProgress(open.signature, notes[open.id].orEmpty())
        }
    }

/** The payments the library names as the excess: the ones to give back. */
fun OrderView.excessSources(): List<String> =
    result.issues.mapNotNull {
        when (it) {
            is Issue.Overpaid -> it.signature.base58
            is Issue.DuplicatePayment -> it.signature.base58
            else -> null
        }
    }

/**
 * What a refund of [transfer] starts with. An order with an excess offers only what is left of that excess, on the
 * payments that made it, and nothing once it is back: refunding the price is a deliberate choice. Without one, all the transfer has left.
 */
fun OrderView.suggestedRefund(
    transfer: ObservedTransfer,
    refunds: List<RefundRecord>,
): TokenAmount {
    val key = TransferKey(transfer.signature.base58, transfer.recipient)
    val left = transfer.amount.baseUnits.minusToZero(refunds.settled(key))
    val excess = excess(refunds)
    val units =
        when {
            // Nothing is proposed while a damaged record may already be this refund.
            refunds.damaged(order.id).isNotEmpty() -> 0uL

            excess.total == 0uL -> left

            transfer.signature.base58 in excessSources() -> minOf(excess.returnable, left)

            // Another payer may have sent this one.
            else -> 0uL
        }
    return TokenAmount(units, transfer.amount.decimals)
}
