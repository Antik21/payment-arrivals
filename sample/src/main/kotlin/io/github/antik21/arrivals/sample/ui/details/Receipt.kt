package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.format.singleLine
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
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
    val disclaimer: String,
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
        order.transfers.forEach { add("${labels.transaction}: ${singleLine(it.amount.text)}, ${it.signature}") }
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
    )
