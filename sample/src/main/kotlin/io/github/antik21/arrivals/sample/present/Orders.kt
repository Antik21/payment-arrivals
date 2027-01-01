package io.github.antik21.arrivals.sample.present

import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.reconcile.Issue
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.request.toRemainderRequest
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.sample.logic.Check
import io.github.antik21.arrivals.sample.logic.OrderView
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.due
import io.github.antik21.arrivals.sample.logic.excess
import io.github.antik21.arrivals.sample.logic.pays
import io.github.antik21.arrivals.sample.logic.settled
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderRowUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.PendingRefundUi
import io.github.antik21.arrivals.sample.model.RequestUi
import java.time.Duration
import java.time.Instant

fun OrderView.statusUi(): OrderStatusUi =
    when (val status = status) {
        OrderStatus.AwaitingPayment -> {
            OrderStatusUi.AwaitingPayment
        }

        OrderStatus.Expired -> {
            OrderStatusUi.Expired
        }

        is OrderStatus.PartiallyPaid -> {
            OrderStatusUi.PartiallyPaid(
                order.amountUi(status.received).text,
                order.amountUi(status.missing).text,
            )
        }

        is OrderStatus.Paid -> {
            OrderStatusUi.Paid(status.confirmation == Confirmation.Finalized)
        }

        OrderStatus.Unknown -> {
            OrderStatusUi.Unknown
        }
    }

fun OrderView.checkUi(): CheckUi =
    when (check) {
        Check.First -> CheckUi.First
        Check.Rechecking -> CheckUi.Rechecking
        Check.Current -> CheckUi.Current
        Check.Retrying -> CheckUi.Retrying
        Check.Failed -> CheckUi.Failed
    }

/** The status outside the request screen: repeated failures take back all but a payment. */
fun OrderView.shownStatus(): OrderStatusUi {
    val status = statusUi()
    return if (check == Check.Failed && status !is OrderStatusUi.Paid) OrderStatusUi.Unknown else status
}

fun OrderView.requestUi(
    now: Instant,
    nfc: NfcUi,
): RequestUi {
    val asks = due()
    // After a part payment the rest is asked for, under the same reference.
    val request =
        if (asks < order.amount) {
            order.toRemainderRequest(OrderStatus.PartiallyPaid(order.amount - asks, asks))
        } else {
            order.toTransferRequest()
        }
    val uri = request.toUri()
    val paid = status is OrderStatus.Paid
    return RequestUi(
        amount = order.amountUi(),
        note = order.message,
        code = PaymentCodeUi(uri, order.amountUi(asks)),
        status = statusUi(),
        secondsLeft = if (paid) null else Duration.between(now, order.expiresAt).seconds.coerceAtLeast(0),
        nfc = nfc,
        issueCount = result.issues.size,
        label = order.label,
        check = checkUi(),
        vanished = vanishedUi(),
        noticeUnsaved = unsaved,
    )
}

fun OrderView.vanishedUi(): List<String> = vanished.map { it.amountUi(order).text }

fun OrderView.issuesUi(refunds: List<RefundRecord> = emptyList()): List<IssueUi> {
    val pending = pending(refunds)
    val others =
        result.issues.mapNotNull { issue ->
            when (issue) {
                is Issue.Overpaid, is Issue.DuplicatePayment -> {
                    null
                }

                is Issue.LatePayment -> {
                    val late = result.transfers.firstOrNull { it.signature == issue.signature && it.pays(order) }
                    val settled =
                        late != null &&
                            refunds.settled(TransferKey(late.signature.base58, late.recipient)) >= late.amount.baseUnits
                    val stated =
                        late?.let {
                            onAWord(refunds) { r -> r.transfer == TransferKey(it.signature.base58, it.recipient) }
                        }
                    IssueUi.LatePayment(issue.signature.base58, pending, settled, stated.takeIf { settled })
                }

                is Issue.WrongAsset -> {
                    IssueUi.WrongAsset(issue.signature.base58, assetAmount(issue.asset, issue.amount, order).text)
                }

                is Issue.Ambiguous -> {
                    IssueUi.Ambiguous(issue.signature.base58)
                }

                // Added by a later release of the library: still to be looked at by a person.
                else -> {
                    IssueUi.Unrecognised
                }
            }
        }
    return listOfNotNull(excessUi(refunds, pending)) + others
}

// One notice for the whole order: the excess is one number, however many payments made it.
private fun OrderView.excessUi(
    refunds: List<RefundRecord>,
    pending: PendingRefundUi?,
): IssueUi? {
    val over =
        result.issues.mapNotNull {
            when (it) {
                is Issue.Overpaid -> it.signature to false
                is Issue.DuplicatePayment -> it.signature to true
                else -> null
            }
        }
    val (signature, duplicate) = over.firstOrNull() ?: return null
    val excess = excess(refunds)
    val amount = order.amountUi(TokenAmount(excess.due.takeIf { it > 0u } ?: excess.total, order.token.decimals)).text
    val settled = excess.due == 0uL && pending == null
    val stated = if (settled) onAWord(refunds) { true } else null
    return if (over.size == 1 && duplicate) {
        IssueUi.DuplicatePayment(signature.base58, amount, settled, pending, stated)
    } else {
        IssueUi.Overpaid(signature.base58, amount, settled, pending, stated)
    }
}

// The part the app has not seen on chain, or null when it has seen all of it.
private fun OrderView.onAWord(
    refunds: List<RefundRecord>,
    of: (RefundRecord) -> Boolean,
): String? {
    val units =
        refunds
            .filter { it.orderId == order.id && it.state == RefundState.Reported && of(it) }
            .sumOf { it.amount.baseUnits }
    if (units == 0uL) return null
    return order.amountUi(TokenAmount(units, order.token.decimals)).text
}

private fun OrderView.pending(refunds: List<RefundRecord>): PendingRefundUi? {
    val open = refunds.filter { it.orderId == order.id && it.state.isOpen }
    val shown = open.firstOrNull { it.state == RefundState.Undetermined } ?: open.firstOrNull() ?: return null
    return PendingRefundUi(shown.transfer.signature, shown.state == RefundState.Undetermined)
}

fun OrderView.rowUi() =
    OrderRowUi(
        orderId = order.id,
        amount = order.amountUi(),
        note = order.message,
        label = order.label,
        day = formatDay(order.createdAt),
        time = formatClock(order.createdAt),
        status = shownStatus(),
        issueCount = result.issues.size + vanished.size,
        check = checkUi(),
    )
