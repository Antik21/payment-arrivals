package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.Sheet
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.UnreadPaymentUi

/** Refunds the app remembers while it cannot show their payment. Nothing new can be refunded from here. */
@Composable
internal fun UnreadPayment(
    payment: UnreadPaymentUi,
    onCopy: (String) -> Unit,
    actions: OpenRefundActions,
) {
    val title = if (payment.damaged) R.string.refund_damaged_record_title else R.string.refund_unread_title
    val about = if (payment.damaged) R.string.refund_damaged_record_about else R.string.refund_unread_about
    SectionTitle(stringResource(title))
    Sheet {
        BodyText(stringResource(about), Modifier.testTag(TestTags.UNREAD_PAYMENT))
        if (!payment.damaged) {
            KeyFact(
                stringResource(R.string.field_transaction),
                shortenKey(payment.signature),
                { onCopy(payment.signature) },
                Modifier.testTag(TestTags.COPY_TRANSACTION),
            )
        }
        val refunded = payment.refunded
        if (refunded != null) RefundedCaption(refunded, R.string.refund_done)
        payment.open?.let { RefundState(it, refunded, onCopy, {}, actions, Modifier) }
    }
}
