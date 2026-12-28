package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.RequestUi

private const val ADDRESS = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"

private fun code(amount: String) =
    PaymentCodeUi("solana:$ADDRESS?amount=$amount&label=Sample", AmountUi(amount, "USDC"))

private val waiting =
    RequestUi(
        amount = AmountUi("12.50", "USDC"),
        note = "Table 4",
        code = code("12.50"),
        status = OrderStatusUi.AwaitingPayment,
        secondsLeft = 873,
        nfc = NfcUi.Ready,
    )

/** The request screen in every status it can be in. */
internal val requestByStatus: Map<String, RequestUi> =
    linkedMapOf(
        "waiting" to waiting,
        "still to pay" to
            waiting.copy(
                status = OrderStatusUi.PartiallyPaid("10.00 USDC", "2.50 USDC"),
                code = code("2.50"),
                issueCount = 1,
            ),
        "not final" to waiting.copy(status = OrderStatusUi.Paid(finalized = false), secondsLeft = null),
        "final" to waiting.copy(status = OrderStatusUi.Paid(finalized = true), secondsLeft = null),
        "could not check" to waiting.copy(check = CheckUi.Failed),
        "expired" to waiting.copy(status = OrderStatusUi.Expired, secondsLeft = 0),
    )
