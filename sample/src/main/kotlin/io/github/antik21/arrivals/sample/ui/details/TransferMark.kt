package io.github.antik21.arrivals.sample.ui.details

import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.Tone
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi

/** Where a payment stands for the receiver, said right under its amount. */
internal enum class TransferMark(
    val label: Int,
    val icon: Int,
    val tone: Tone,
) {
    NeedsAction(R.string.transfer_mark_action, R.drawable.ic_issue, Tone.Caution),
    Started(R.string.transfer_mark_started, R.drawable.ic_checking, Tone.Progress),
    OnItsWay(R.string.transfer_mark_on_its_way, R.drawable.ic_checking, Tone.Progress),
    Refunded(R.string.transfer_mark_refunded, R.drawable.ic_refund, Tone.Muted),
    PartlyRefunded(R.string.transfer_mark_partly, R.drawable.ic_partial, Tone.Muted),
}

/** Null for a payment with nothing to say: it is simply received. */
internal fun transferMark(
    transfer: TransferUi,
    issues: List<IssueUi>,
): TransferMark? =
    when (val refund = transfer.refundState) {
        is TransferRefundUi.Undetermined -> {
            TransferMark.NeedsAction
        }

        is TransferRefundUi.InProgress -> {
            when {
                RefundNote.CheckFailed in refund.notes -> TransferMark.NeedsAction
                RefundNote.Checked in refund.notes -> TransferMark.OnItsWay
                else -> TransferMark.Started
            }
        }

        is TransferRefundUi.Refunded -> {
            TransferMark.Refunded
        }

        // A transfer that can still vanish asks for nothing yet.
        TransferRefundUi.AwaitingFinality -> {
            null
        }

        TransferRefundUi.Available, TransferRefundUi.Manual, is TransferRefundUi.PartlyRefunded -> {
            val open =
                issues.any {
                    it.signature == transfer.signature && it.concerns(transfer) && it.asksForAction()
                }
            when {
                open -> TransferMark.NeedsAction
                refund is TransferRefundUi.PartlyRefunded -> TransferMark.PartlyRefunded
                else -> null
            }
        }
    }

// Two assets can share a transaction: an issue marks only the row whose money it is about.
private fun IssueUi.concerns(transfer: TransferUi): Boolean =
    when (this) {
        is IssueUi.Overpaid, is IssueUi.DuplicatePayment, is IssueUi.LatePayment -> transfer.payment
        is IssueUi.WrongAsset -> !transfer.payment
        is IssueUi.Ambiguous, IssueUi.Unrecognised -> true
    }

internal fun IssueUi.asksForAction(): Boolean =
    when (this) {
        is IssueUi.Overpaid -> !settled && pending == null
        is IssueUi.DuplicatePayment -> !settled && pending == null
        is IssueUi.LatePayment -> !settled && pending == null
        is IssueUi.WrongAsset, is IssueUi.Ambiguous, IssueUi.Unrecognised -> true
    }

/** Refunded and nothing under way: the notice about it no longer warns. */
internal fun IssueUi.isResolved(): Boolean =
    when (this) {
        is IssueUi.Overpaid -> settled && pending == null
        is IssueUi.DuplicatePayment -> settled && pending == null
        is IssueUi.LatePayment -> settled && pending == null
        is IssueUi.WrongAsset, is IssueUi.Ambiguous, IssueUi.Unrecognised -> false
    }
