package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.format.singleLine
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundedUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.style

/** Localised parts of the receipt, separate from the layout so that the text can be tested. */
data class ReceiptLabels(
    val title: String,
    val order: String,
    val amount: String,
    val status: String,
    val statusValue: String,
    val created: String,
    val recipient: String,
    val note: String,
    val transaction: String,
    val refunded: String,
    val refundRequested: String,
    val refundStated: String,
    val refundOpen: String,
    /** A format with one place for the amount that rests on the receiver's word. */
    val statedPart: String,
    val disclaimer: String,
    val damagedRecord: String = "",
)

/** Keys and signatures go in full: a receipt is used to look the payment up. */
fun receiptText(
    order: OrderDetailsUi,
    labels: ReceiptLabels,
): String =
    buildList {
        add(labels.title)
        add("${labels.order}: ${order.orderId}")
        add("${labels.amount}: ${singleLine(order.amount.text)}")
        add("${labels.status}: ${labels.statusValue}")
        add("${labels.created}: ${order.created}")
        add("${labels.recipient}: ${order.recipient}")
        order.label?.let { add(singleLine(it)) }
        order.note?.let { add("${labels.note}: ${singleLine(it)}") }

        fun refunds(
            refunded: RefundedUi?,
            state: TransferRefundUi?,
        ) {
            refunded?.let {
                val part = it.stated
                val label =
                    when {
                        // Part of it was seen on chain: only the other part is said to rest on a word.
                        part != null -> labels.refunded

                        it.proof == RefundProof.Chain -> labels.refunded

                        it.proof == RefundProof.Requested -> labels.refundRequested

                        else -> labels.refundStated
                    }
                val words = part?.let { word -> ", " + labels.statedPart.format(singleLine(word)) }.orEmpty()
                add("  $label: ${singleLine(it.amount)}$words")
            }
            if (state is TransferRefundUi.InProgress || state is TransferRefundUi.Undetermined) {
                add("  ${labels.refundOpen}")
            }
        }
        order.transfers.forEach {
            add("${labels.transaction}: ${singleLine(it.amount.text)}, ${it.signature}")
            refunds(it.refunded, it.refundState)
        }
        order.unread.forEach {
            add(if (it.damaged) labels.damagedRecord else "${labels.transaction}: ${it.signature}")
            refunds(it.refunded, it.open)
        }
        add(labels.disclaimer)
    }.joinToString("\n")

@Composable
fun receiptLabels(order: OrderDetailsUi): ReceiptLabels =
    ReceiptLabels(
        title = stringResource(R.string.receipt_title),
        order = stringResource(R.string.field_order),
        amount = stringResource(R.string.field_amount),
        status = stringResource(R.string.field_status),
        statusValue = stringResource(order.status.style().label),
        created = stringResource(R.string.field_created),
        recipient = stringResource(R.string.field_recipient),
        note = stringResource(R.string.field_note),
        transaction = stringResource(R.string.field_transaction),
        disclaimer = stringResource(R.string.not_fiscal),
        refunded = stringResource(R.string.receipt_refunded),
        refundRequested = stringResource(R.string.receipt_refund_requested),
        refundStated = stringResource(R.string.receipt_refund_stated),
        refundOpen = stringResource(R.string.receipt_refund_open),
        statedPart = stringResource(R.string.receipt_stated_part),
        damagedRecord = stringResource(R.string.refund_damaged_record_title),
    )
