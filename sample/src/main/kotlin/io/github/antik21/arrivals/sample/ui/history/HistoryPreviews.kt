package io.github.antik21.arrivals.sample.ui.history

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.ScreenPreviews
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.HistoryUi
import io.github.antik21.arrivals.sample.model.OrderRowUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.ui.HostileText

private val statuses =
    listOf(
        OrderStatusUi.AwaitingPayment,
        OrderStatusUi.Unknown,
        OrderStatusUi.PartiallyPaid("1.00 USDC", "2.00 USDC"),
        OrderStatusUi.Paid(finalized = false),
        OrderStatusUi.Paid(finalized = true),
        OrderStatusUi.Expired,
    )

private class HistoryStates : PreviewParameterProvider<HistoryUi> {
    override val values =
        sequenceOf(
            HistoryUi.Content(
                statuses.mapIndexed { index, status ->
                    OrderRowUi(
                        "$index",
                        AmountUi("3.00", "USDC"),
                        "Order $index",
                        "27 Dec 2026, 14:05",
                        status,
                        index % 3,
                    )
                },
            ),
            HistoryUi.Content(
                listOf(
                    OrderRowUi(
                        "long",
                        AmountUi("18,446,744,073,709.551615", HostileText.SYMBOL),
                        HostileText.LONG,
                        "27 Dec 2026, 14:05",
                        OrderStatusUi.Unknown,
                    ),
                    OrderRowUi(
                        "rtl",
                        AmountUi("12,50", HostileText.SYMBOL_RIGHT_TO_LEFT),
                        HostileText.RIGHT_TO_LEFT,
                        "27 Dec 2026, 14:05",
                        OrderStatusUi.AwaitingPayment,
                    ),
                ),
            ),
            HistoryUi.Content(emptyList()),
            HistoryUi.Loading,
            HistoryUi.Failed,
        )
}

@ScreenPreviews
@Composable
private fun HistoryPreview(
    @PreviewParameter(HistoryStates::class) state: HistoryUi,
) {
    ArrivalsTheme { HistoryScreen(state, HistoryActions({}, {}, {}, {})) }
}
