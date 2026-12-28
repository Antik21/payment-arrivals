package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RequestBlockUi
import io.github.antik21.arrivals.sample.model.SetupUi
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestActions
import io.github.antik21.arrivals.sample.ui.setup.SetupActions
import java.time.Duration

private const val TYPED = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"

internal val waitingOrder =
    OrderDetailsUi(
        orderId = "3f2a9c1e-7b4d",
        amount = AmountUi("12.50", "USDC"),
        note = "Table 4",
        recipient = TYPED,
        reference = TYPED,
        created = "28 Dec 2026, 14:02",
        expires = "28 Dec 2026, 14:17",
        status = OrderStatusUi.AwaitingPayment,
    )

internal val refusedAddress = SetupUi(typedAddress = TYPED, addressError = AddressError.TokenAccount)

internal val checkingAddress = SetupUi(typedAddress = TYPED, checking = true)

internal fun clockWarning(ready: Boolean) =
    NewRequestUi(
        tokenSymbol = "USDC",
        amount = "12.5",
        asks = AmountUi("12.50", "USDC"),
        blocked =
            RequestBlockUi.ClockOff(
                "28 Dec 2026, 14:02",
                "28 Dec 2026, 14:14",
                Duration.ofMinutes(12),
                ready,
            ),
    )

internal val noDetailsActions = OrderDetailsActions({}, {}, {}, RefundActions({}, {}, {}, {}, {}), {})

internal val noSetupActions = SetupActions({}, {}, {}, {}, {})

internal val noRequestActions = NewRequestActions({}, {}, {}, {}, {}, {})
