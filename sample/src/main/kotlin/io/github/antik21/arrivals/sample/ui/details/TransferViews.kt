package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AmountText
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.Sheet
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi

@Composable
internal fun Issue(issue: IssueUi) {
    val (title, message) =
        when (issue) {
            is IssueUi.Overpaid -> {
                stringResource(R.string.issue_overpaid) to stringResource(R.string.issue_overpaid_about, issue.excess)
            }

            is IssueUi.DuplicatePayment -> {
                stringResource(R.string.issue_duplicate) to
                    stringResource(R.string.issue_duplicate_about, issue.amount)
            }

            is IssueUi.LatePayment -> {
                stringResource(R.string.issue_late) to stringResource(R.string.issue_late_about)
            }

            is IssueUi.WrongAsset -> {
                stringResource(R.string.issue_asset) to stringResource(R.string.issue_asset_about, issue.amount)
            }

            is IssueUi.Ambiguous -> {
                stringResource(R.string.issue_ambiguous) to stringResource(R.string.issue_ambiguous_about)
            }
        }
    IssueNotice(
        title,
        message + "\n" + stringResource(R.string.issue_transaction, shortenKey(issue.signature)),
        severe = issue is IssueUi.WrongAsset || issue is IssueUi.Ambiguous,
    )
}

@Composable
internal fun Transfer(
    transfer: TransferUi,
    onCopy: (String) -> Unit,
    onRefund: () -> Unit,
) {
    Sheet {
        AmountText(transfer.amount.value, transfer.amount.symbol)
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
        when (val refund = transfer.refundState) {
            TransferRefundUi.Available -> {
                SecondaryButton(
                    stringResource(R.string.refund_start),
                    onRefund,
                    Modifier.testTag(TestTags.START_REFUND),
                )
            }

            TransferRefundUi.AwaitingFinality -> {
                CaptionText(stringResource(R.string.refund_wait))
            }

            is TransferRefundUi.Refunded -> {
                CaptionText(stringResource(R.string.refund_done, refund.amount))
            }

            TransferRefundUi.Manual -> {
                CaptionText(stringResource(R.string.refund_manual))
            }
        }
    }
}
