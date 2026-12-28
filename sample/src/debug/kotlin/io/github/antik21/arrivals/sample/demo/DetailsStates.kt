package io.github.antik21.arrivals.sample.demo

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.LightDarkPreviews
import io.github.antik21.arrivals.sample.designsystem.StressPreviews
import io.github.antik21.arrivals.sample.designsystem.TaskSheetBody
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RefundProblem
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
import io.github.antik21.arrivals.sample.ui.HostileText
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.details.RefundButtons
import io.github.antik21.arrivals.sample.ui.details.RefundContent

internal const val KEY = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
internal const val SIGNATURE = "5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzr"

private val transfer =
    TransferUi(SIGNATURE, AmountUi("15.00", "USDC"), KEY, "27 Dec 2026, 14:07", true, TransferRefundUi.Available)

private val paid =
    OrderDetailsUi(
        orderId = "a1b2c3",
        amount = AmountUi("12.50", "USDC"),
        note = "Table 4",
        recipient = KEY,
        reference = KEY,
        created = "27 Dec 2026, 14:05",
        expires = "27 Dec 2026, 14:20",
        status = OrderStatusUi.Paid(finalized = true),
        transfers = listOf(transfer),
        issues = listOf(IssueUi.Overpaid(SIGNATURE, "2.50 USDC")),
    )

internal val askRefund =
    RefundUi(SIGNATURE, "2.50", "USDC", RefundRecipientUi.Ask(""), available = "15.00 USDC")

private val notFinal =
    paid.copy(
        status = OrderStatusUi.Paid(finalized = false),
        transfers =
            listOf(
                transfer.copy(
                    finalized = false,
                    payer = null,
                    time = null,
                    refundState = TransferRefundUi.AwaitingFinality,
                ),
                transfer.copy(refundState = TransferRefundUi.Refunded("15.00 USDC")),
                transfer.copy(amount = AmountUi("0.5", "SOL"), refundState = TransferRefundUi.Manual),
            ),
        issues =
            listOf(
                IssueUi.DuplicatePayment(SIGNATURE, "12.50 USDC"),
                IssueUi.LatePayment(SIGNATURE),
                IssueUi.WrongAsset(SIGNATURE, "0.5 SOL"),
                IssueUi.Ambiguous(SIGNATURE),
            ),
    )

private val hostile =
    paid.copy(
        label = HostileText.LONG,
        note = HostileText.RIGHT_TO_LEFT,
        amount = AmountUi("18,446,744,073,709.551615", HostileText.SYMBOL),
    )

private const val SECOND_SIGNATURE = "3aeCtcP4yBv9Zb1mR7qFh2sNn8XkUo6dTgWj5LqEpLyUeF"

private val twoPayments =
    paid.copy(
        amount = AmountUi("10.00", "USDC"),
        transfers =
            listOf(
                transfer.copy(
                    amount = AmountUi("10.00", "USDC"),
                    refundState = TransferRefundUi.Refunded("10.00 USDC"),
                ),
                transfer.copy(signature = SECOND_SIGNATURE, amount = AmountUi("10.00", "USDC")),
            ),
        issues = listOf(IssueUi.DuplicatePayment(SIGNATURE, "10.00 USDC", settled = true)),
    )

private val paidTwice =
    twoPayments.copy(
        transfers =
            listOf(
                transfer.copy(amount = AmountUi("10.00", "USDC")),
                transfer.copy(signature = SECOND_SIGNATURE, amount = AmountUi("10.00", "USDC")),
            ),
        issues = listOf(IssueUi.DuplicatePayment(SECOND_SIGNATURE, "10.00 USDC")),
    )

private val undetermined =
    twoPayments.copy(
        transfers =
            listOf(
                transfer.copy(
                    refundState =
                        TransferRefundUi.Undetermined(
                            "refund-1",
                            SIGNATURE,
                            canDismiss = true,
                            amount = "15.00 USDC",
                            destination = KEY,
                            time = "27 Dec 2026, 14:09",
                            memo = "a1b2c3",
                        ),
                ),
            ),
        issues = emptyList(),
    )

private val content = OrderDetailsState::Content

private val known = askRefund.copy(recipient = RefundRecipientUi.Known(KEY))

private val refunds: Map<String, RefundUi> =
    linkedMapOf(
        "refund-ask" to askRefund.copy(recipient = RefundRecipientUi.Ask(KEY)),
        "refund-known" to known,
        "refund-wallet" to known.copy(step = RefundStepUi.InWallet),
        "refund-too-large" to known.copy(amount = "99", amountError = AmountError.TooLarge),
        "refund-failed" to known.copy(step = RefundStepUi.Problem(RefundProblem.Unanswered, canRetry = false)),
        "refund-sent" to known.copy(step = RefundStepUi.Sent(SIGNATURE)),
        "refund-done" to known.copy(step = RefundStepUi.Finished(true, SIGNATURE)),
        "refund-stated" to known.copy(step = RefundStepUi.Finished(true, SIGNATURE, stated = true)),
        "refund-not-gone" to known.copy(step = RefundStepUi.Finished(false, SIGNATURE)),
        "refund-beyond" to known.copy(amount = "10.00", beyond = BeyondUi.Returned("10.00 USDC")),
    )

/** Every details state by the name the demo activity takes. */
internal val detailsStates: Map<String, OrderDetailsState> =
    linkedMapOf(
        "final" to content(paid),
        "two-payments" to content(twoPayments),
        "paid-twice" to content(paidTwice),
        "undetermined" to content(undetermined),
        "not-final" to content(notFinal),
        "could-not-check" to
            content(paid.copy(status = OrderStatusUi.Unknown, transfers = emptyList(), issues = emptyList())),
        "loading" to OrderDetailsState.Loading,
        "failed" to OrderDetailsState.Failed,
        "hostile" to content(hostile),
    ) + refunds.mapValues { content(paid.copy(refund = it.value)) }

private val noRefundActions = RefundActions({}, {}, {}, {}, {})

@Composable
private fun Show(state: String) {
    ArrivalsTheme {
        OrderDetailsScreen(detailsStates.getValue(state), OrderDetailsActions({}, {}, {}, noRefundActions, {}))
    }
}

/** A modal sheet does not render in a static preview, so its content stands alone. */
@Composable
private fun ShowRefund(state: String) {
    ArrivalsTheme {
        Surface {
            val refund = refunds.getValue(state)
            TaskSheetBody(footer = { RefundButtons(refund, noRefundActions) }) {
                RefundContent(refund, {}, noRefundActions)
            }
        }
    }
}

@LightDarkPreviews
@Composable
private fun Details01FinalPreview() {
    Show("final")
}

@LightDarkPreviews
@Composable
private fun Details02NotFinalWithIssuesPreview() {
    Show("not-final")
}

@LightDarkPreviews
@Composable
private fun Details03CouldNotCheckPreview() {
    Show("could-not-check")
}

@LightDarkPreviews
@Composable
private fun Details04LoadingPreview() {
    Show("loading")
}

@LightDarkPreviews
@Composable
private fun Details05FailedPreview() {
    Show("failed")
}

@LightDarkPreviews
@Composable
private fun Details06RefundAskAddressPreview() {
    ShowRefund("refund-ask")
}

@LightDarkPreviews
@Composable
private fun Details07RefundInWalletPreview() {
    ShowRefund("refund-wallet")
}

@LightDarkPreviews
@Composable
private fun Details08RefundFailedPreview() {
    ShowRefund("refund-failed")
}

@LightDarkPreviews
@Composable
private fun Details09RefundSentPreview() {
    ShowRefund("refund-sent")
}

@LightDarkPreviews
@Composable
private fun Details12RefundKnownAddressPreview() {
    ShowRefund("refund-known")
}

@StressPreviews
@Composable
private fun Details10StressPreview() {
    Show("not-final")
}

@StressPreviews
@Composable
private fun Details11HostileTextPreview() {
    Show("hostile")
}

@StressPreviews
@Composable
private fun Details13StressRefundPreview() {
    ShowRefund("refund-ask")
}

@LightDarkPreviews
@Composable
private fun Details14RefundOutcomeDonePreview() {
    ShowRefund("refund-done")
}

@LightDarkPreviews
@Composable
private fun Details15RefundOutcomeStatedPreview() {
    ShowRefund("refund-stated")
}

@LightDarkPreviews
@Composable
private fun Details16RefundOutcomeNotGonePreview() {
    ShowRefund("refund-not-gone")
}

@LightDarkPreviews
@Composable
private fun Details17RefundBeyondWarningPreview() {
    ShowRefund("refund-beyond")
}

@LightDarkPreviews
@Composable
private fun Details18TwoPaymentsPreview() {
    Show("two-payments")
}

@LightDarkPreviews
@Composable
private fun Details19UndeterminedPreview() {
    Show("undetermined")
}

@LightDarkPreviews
@Composable
private fun Details20PaidTwicePreview() {
    Show("paid-twice")
}
