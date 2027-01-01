package io.github.antik21.arrivals.sample.ui.details

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AddressBlock
import io.github.antik21.arrivals.sample.designsystem.AmountText
import io.github.antik21.arrivals.sample.designsystem.Arrivals
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.ConfirmDialog
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.Sheet
import io.github.antik21.arrivals.sample.designsystem.StatusBadge
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.format.unbroken
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.model.DismissUi
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.PendingRefundUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundedUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi

/** What a person can say about a refund nobody can tell about. */
internal data class OpenRefundActions(
    val onDismiss: (refundId: String) -> Unit,
    val onReportSent: (refundId: String) -> Unit,
)

@Composable
internal fun Issue(
    issue: IssueUi,
    onShowChoices: (transferSignature: String) -> Unit,
) {
    val (title, message) =
        when (issue) {
            is IssueUi.Overpaid -> {
                stringResource(R.string.issue_overpaid) to
                    stringResource(R.string.issue_overpaid_about, unbroken(issue.excess))
            }

            is IssueUi.DuplicatePayment -> {
                stringResource(R.string.issue_duplicate) to
                    stringResource(R.string.issue_duplicate_about, unbroken(issue.amount))
            }

            is IssueUi.LatePayment -> {
                stringResource(R.string.issue_late) to stringResource(R.string.issue_late_about)
            }

            is IssueUi.WrongAsset -> {
                stringResource(R.string.issue_asset) to
                    stringResource(R.string.issue_asset_about, unbroken(issue.amount))
            }

            is IssueUi.Ambiguous -> {
                stringResource(R.string.issue_ambiguous) to stringResource(R.string.issue_ambiguous_about)
            }

            IssueUi.Unrecognised -> {
                stringResource(R.string.issue_other) to stringResource(R.string.issue_other_about)
            }
        }
    val (settled, stated) =
        when (issue) {
            is IssueUi.Overpaid -> issue.settled to issue.stated
            is IssueUi.DuplicatePayment -> issue.settled to issue.stated
            is IssueUi.LatePayment -> issue.settled to issue.stated
            is IssueUi.WrongAsset, is IssueUi.Ambiguous, IssueUi.Unrecognised -> false to null
        }
    val pending = issue.pending()
    val about =
        when {
            pending?.unresolved == true -> stringResource(R.string.issue_unresolved)
            pending != null -> stringResource(R.string.issue_under_way)
            settled && stated != null -> stringResource(R.string.issue_settled_stated, unbroken(stated))
            settled -> stringResource(R.string.issue_settled)
            else -> message
        }
    IssueNotice(
        title,
        if (issue.signature.isEmpty()) {
            about
        } else {
            about + "\n" + stringResource(R.string.issue_transaction, shortenKey(issue.signature))
        },
        severe = issue is IssueUi.WrongAsset || issue is IssueUi.Ambiguous || issue == IssueUi.Unrecognised,
        settled = issue.isResolved(),
    )
    if (pending?.unresolved == true) {
        SecondaryButton(
            stringResource(R.string.issue_show_choices),
            { onShowChoices(pending.transferSignature) },
            Modifier.testTag(TestTags.ISSUE_CHOICES),
        )
    }
}

private fun IssueUi.pending(): PendingRefundUi? =
    when (this) {
        is IssueUi.Overpaid -> pending
        is IssueUi.DuplicatePayment -> pending
        is IssueUi.LatePayment -> pending
        is IssueUi.WrongAsset, is IssueUi.Ambiguous, IssueUi.Unrecognised -> null
    }

@Composable
internal fun Transfer(
    transfer: TransferUi,
    onCopy: (String) -> Unit,
    onRefund: () -> Unit,
    refundActions: OpenRefundActions,
    mark: TransferMark?,
    modifier: Modifier = Modifier,
) {
    Sheet {
        AmountText(transfer.amount.value, transfer.amount.symbol)
        mark?.let { StatusBadge(stringResource(it.label), it.icon, it.tone, Modifier.testTag(TestTags.TRANSFER_MARK)) }
        CaptionText(
            stringResource(if (transfer.finalized) R.string.transfer_finalized else R.string.transfer_confirmed),
        )
        val payer = transfer.payer
        if (payer == null) {
            Field(stringResource(R.string.field_payer), stringResource(R.string.transfer_payer_unknown))
        } else {
            KeyFact(
                stringResource(R.string.field_payer),
                shortenKey(payer),
                { onCopy(payer) },
                Modifier.testTag(TestTags.COPY_PAYER),
            )
        }
        Field(stringResource(R.string.field_time), transfer.time ?: stringResource(R.string.transfer_time_unknown))
        KeyFact(
            stringResource(R.string.field_transaction),
            shortenKey(transfer.signature),
            { onCopy(transfer.signature) },
            Modifier.testTag(TestTags.COPY_TRANSACTION),
        )
        transfer.failedRefund?.let { BodyText(stringResource(R.string.refund_did_not_go, unbroken(it))) }
        RefundState(transfer.refundState, transfer.refunded, onCopy, onRefund, refundActions, modifier)
    }
}

@Composable
internal fun RefundState(
    refund: TransferRefundUi,
    refunded: RefundedUi?,
    onCopy: (String) -> Unit,
    onRefund: () -> Unit,
    refundActions: OpenRefundActions,
    modifier: Modifier,
) {
    when (refund) {
        TransferRefundUi.Available -> {
            RefundButton(onRefund)
        }

        is TransferRefundUi.PartlyRefunded -> {
            RefundedCaption(refunded ?: RefundedUi(refund.amount, refund.proof), R.string.refund_partly)
            RefundButton(onRefund)
        }

        TransferRefundUi.AwaitingFinality -> {
            BodyText(stringResource(R.string.refund_wait))
        }

        is TransferRefundUi.Refunded -> {
            RefundedCaption(refunded ?: RefundedUi(refund.amount, refund.proof), R.string.refund_done)
        }

        is TransferRefundUi.InProgress -> {
            // A check that failed leaves nothing to say the money is moving.
            val unchecked = RefundNote.CheckFailed in refund.notes
            val about =
                when {
                    unchecked -> R.string.refund_unchecked

                    RefundNote.Checked in refund.notes -> R.string.refund_in_progress

                    // Not asked about yet in this run: nothing says that the money is moving.
                    else -> R.string.refund_started
                }
            BodyText(stringResource(about), Modifier.testTag(TestTags.REFUND_PROGRESS))
            refund.signature?.let { RefundSignature(it, onCopy) }
            Notes(refund.notes)
        }

        is TransferRefundUi.Undetermined -> {
            Undetermined(refund, onCopy, refundActions, modifier)
        }

        TransferRefundUi.Manual -> {
            BodyText(stringResource(R.string.refund_manual))
        }
    }
}

@Composable
private fun RefundButton(onRefund: () -> Unit) {
    SecondaryButton(stringResource(R.string.refund_start), onRefund, Modifier.testTag(TestTags.START_REFUND))
}

@Composable
private fun RefundSignature(
    signature: String,
    onCopy: (String) -> Unit,
) {
    KeyFact(
        stringResource(R.string.refund_signature),
        shortenKey(signature),
        { onCopy(signature) },
        Modifier.testTag(TestTags.COPY_TRANSACTION),
    )
}

@Composable
internal fun RefundedCaption(
    refunded: RefundedUi,
    @StringRes plain: Int,
) {
    val amount = unbroken(refunded.amount)
    val part = refunded.stated
    if (part != null) {
        BodyText(stringResource(R.string.refund_part_stated, amount, unbroken(part)))
        return
    }
    val text =
        when (refunded.proof) {
            RefundProof.Chain -> plain
            RefundProof.Requested -> R.string.refund_requested
            RefundProof.Stated -> R.string.refund_stated
        }
    BodyText(stringResource(text, amount))
}

@Composable
private fun Notes(notes: Set<RefundNote>) {
    notes.sorted().forEach {
        val text =
            when (it) {
                RefundNote.Checked -> return@forEach
                RefundNote.SearchFailed -> R.string.refund_note_search_failed
                RefundNote.CheckFailed -> R.string.refund_note_check_failed
                RefundNote.Offline -> R.string.refund_note_offline
                RefundNote.HistoryUnread -> R.string.refund_note_unread
                RefundNote.SeenNotFinal -> R.string.refund_note_not_final
            }
        BodyText(stringResource(text), Modifier.testTag(TestTags.REFUND_NOTE))
    }
}

// A dialog about closing a record repeats that the search could not read everything.
@Composable
private fun warning(
    notes: Set<RefundNote>,
    @StringRes text: Int,
): String {
    val plain = stringResource(text)
    if (RefundNote.HistoryUnread !in notes) return plain
    return plain + " " + stringResource(R.string.refund_note_unread)
}

@Composable
private fun Undetermined(
    refund: TransferRefundUi.Undetermined,
    onCopy: (String) -> Unit,
    actions: OpenRefundActions,
    modifier: Modifier,
) {
    var asking by rememberSaveable(refund.refundId) { mutableStateOf(false) }
    var found by rememberSaveable(refund.refundId) { mutableStateOf(false) }
    IssueNotice(
        stringResource(R.string.refund_undetermined_title),
        stringResource(R.string.refund_undetermined_about),
        Modifier.testTag(TestTags.REFUND_UNDETERMINED),
        severe = true,
    )
    Field(stringResource(R.string.refund_amount), unbroken(refund.amount))
    AddressBlock(stringResource(R.string.refund_to), refund.destination)
    Field(stringResource(R.string.field_time), refund.time)
    if (refund.memo.isNotEmpty()) Field(stringResource(R.string.refund_memo), refund.memo, isKey = true)
    refund.signature?.let { RefundSignature(it, onCopy) }
    Notes(refund.notes)
    refund.answer?.let {
        val answer =
            when (it) {
                DismissUi.StillPossible -> {
                    if (refund.bounded) R.string.refund_dismiss_too_early else R.string.refund_dismiss_too_early_changed
                }

                DismissUi.Unreachable -> {
                    R.string.refund_dismiss_unreachable
                }

                DismissUi.StorageFailed -> {
                    R.string.refund_problem_storage
                }

                DismissUi.NotOnChain -> {
                    R.string.refund_found_not_on_chain
                }
            }
        BodyText(stringResource(answer))
    }
    // What a notice further up scrolls to: the buttons, not the top of a long card.
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.m)) {
        SecondaryButton(
            stringResource(R.string.refund_found),
            { found = true },
            Modifier.testTag(TestTags.REFUND_FOUND),
        )
        if (found) {
            ConfirmDialog(
                title = stringResource(R.string.refund_found_title),
                message =
                    listOfNotNull(
                        warning(refund.notes, R.string.refund_found_about),
                        refund.counted.takeIf { it > 0 }?.let {
                            pluralStringResource(R.plurals.refund_counted, it, it)
                        },
                    ).joinToString(" "),
                confirm = stringResource(R.string.refund_found_confirm),
                cancel = stringResource(R.string.action_cancel),
                onConfirm = {
                    found = false
                    actions.onReportSent(refund.refundId)
                },
                onCancel = { found = false },
                modifier = Modifier.testTag(TestTags.FOUND_CONFIRM),
            ) { MoneyFacts(refund.amount, refund.destination) }
        }
        if (refund.canDismiss) {
            SecondaryButton(
                stringResource(R.string.refund_dismiss),
                { asking = true },
                Modifier.testTag(TestTags.REFUND_DISMISS),
            )
        } else if (RefundNote.Offline !in refund.notes) {
            val wait = if (refund.bounded) R.string.refund_dismiss_wait else R.string.refund_dismiss_wait_changed
            BodyText(stringResource(wait))
        }
    }
    if (asking && refund.canDismiss) {
        ConfirmDialog(
            title = stringResource(R.string.refund_dismiss_title),
            message = warning(refund.notes, R.string.refund_dismiss_about),
            confirm = stringResource(R.string.refund_dismiss_confirm),
            cancel = stringResource(R.string.action_cancel),
            onConfirm = {
                asking = false
                actions.onDismiss(refund.refundId)
            },
            onCancel = { asking = false },
            modifier = Modifier.testTag(TestTags.DISMISS_CONFIRM),
        ) { MoneyFacts(refund.amount, refund.destination) }
    }
}

/** What a confirmation is about, apart from its sentences. */
@Composable
internal fun MoneyFacts(
    amount: String,
    address: String,
) {
    AmountText(amount)
    AddressBlock(stringResource(R.string.refund_to), address)
}
