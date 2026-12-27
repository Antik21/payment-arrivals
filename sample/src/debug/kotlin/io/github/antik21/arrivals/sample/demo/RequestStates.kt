package io.github.antik21.arrivals.sample.demo

import androidx.compose.runtime.Composable
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.LightDarkPreviews
import io.github.antik21.arrivals.sample.designsystem.StressPreviews
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.ui.HostileText
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen

private fun code(
    uriAmount: String,
    shown: String,
) = PaymentCodeUi(
    "solana:7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU?amount=$uriAmount&label=Sample",
    AmountUi(shown, "USDC"),
)

private val awaiting =
    RequestUi(
        amount = AmountUi("12.50", "USDC"),
        note = "Table 4",
        code = code("12.5", "12.50"),
        status = OrderStatusUi.AwaitingPayment,
        secondsLeft = 873,
        nfc = NfcUi.Ready,
    )

private val partly =
    awaiting.copy(
        status = OrderStatusUi.PartiallyPaid("10.00 USDC", "2.50 USDC"),
        code = code("2.5", "2.50"),
        issueCount = 1,
    )

/** Every request state by the name the demo activity takes. */
internal val requestStates: Map<String, RequestUi> =
    linkedMapOf(
        "checking" to awaiting.copy(status = OrderStatusUi.Unknown, check = CheckUi.First),
        "waiting" to awaiting,
        "retrying" to awaiting.copy(check = CheckUi.Retrying, nfc = NfcUi.Off),
        "partly" to partly,
        "not-final" to awaiting.copy(status = OrderStatusUi.Paid(finalized = false), secondsLeft = null),
        "final" to awaiting.copy(status = OrderStatusUi.Paid(finalized = true), secondsLeft = null),
        "expired" to awaiting.copy(status = OrderStatusUi.Expired, secondsLeft = 0),
        "could-not-check" to awaiting.copy(check = CheckUi.Failed),
        "revealed" to awaiting.copy(check = CheckUi.Failed, codeRevealed = true),
        "hostile" to
            awaiting.copy(
                amount = AmountUi("18,446,744,073,709.551615", HostileText.SYMBOL),
                code =
                    PaymentCodeUi(
                        "solana:7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU",
                        AmountUi("18,446,744,073,709.551615", HostileText.SYMBOL),
                    ),
                label = HostileText.LONG,
                note = HostileText.RIGHT_TO_LEFT,
            ),
    )

@Composable
private fun Show(state: String) {
    ArrivalsTheme { RequestScreen(requestStates.getValue(state), RequestActions({}, {}, {}, {}, {}, {})) }
}

@LightDarkPreviews
@Composable
private fun Request01CheckingPreview() {
    Show("checking")
}

@LightDarkPreviews
@Composable
private fun Request02WaitingPreview() {
    Show("waiting")
}

@LightDarkPreviews
@Composable
private fun Request03RetryingNfcOffPreview() {
    Show("retrying")
}

@LightDarkPreviews
@Composable
private fun Request04PartlyPaidPreview() {
    Show("partly")
}

@LightDarkPreviews
@Composable
private fun Request05NotFinalPreview() {
    Show("not-final")
}

@LightDarkPreviews
@Composable
private fun Request06FinalPreview() {
    Show("final")
}

@LightDarkPreviews
@Composable
private fun Request07ExpiredPreview() {
    Show("expired")
}

@LightDarkPreviews
@Composable
private fun Request08CouldNotCheckPreview() {
    Show("could-not-check")
}

@LightDarkPreviews
@Composable
private fun Request09CodeRevealedPreview() {
    Show("revealed")
}

@StressPreviews
@Composable
private fun Request10StressPreview() {
    Show("partly")
}

@StressPreviews
@Composable
private fun Request11HostileTextPreview() {
    Show("hostile")
}

@StressPreviews
@Composable
private fun Request12StressFinalPreview() {
    Show("final")
}

@StressPreviews
@Composable
private fun Request13StressUnverifiedPreview() {
    Show("could-not-check")
}
