package io.github.antik21.arrivals.sample.demo

import androidx.compose.runtime.Composable
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.ScreenPreviews
import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.HistoryUi
import io.github.antik21.arrivals.sample.model.OrderRowUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.SetupUi
import io.github.antik21.arrivals.sample.model.WalletError
import io.github.antik21.arrivals.sample.ui.HostileText
import io.github.antik21.arrivals.sample.ui.about.AboutScreen

private fun row(
    id: String,
    amount: String,
    note: String?,
    created: Pair<String, String>,
    status: OrderStatusUi,
    issues: Int = 0,
    check: CheckUi = CheckUi.Current,
) = OrderRowUi(id, AmountUi(amount, "USDC"), note, null, created.first, created.second, status, issues, check)

private val today =
    listOf(
        row("1", "12.50", "Table 4", "27 Dec 2026" to "14:05", OrderStatusUi.AwaitingPayment),
        row("2", "8.00", null, "27 Dec 2026" to "13:40", OrderStatusUi.PartiallyPaid("5.00 USDC", "3.00 USDC")),
        row("3", "3.00", "Two coffees", "27 Dec 2026" to "12:10", OrderStatusUi.Paid(finalized = false)),
        row("4", "15.00", "Table 2", "27 Dec 2026" to "11:02", OrderStatusUi.Paid(finalized = true), issues = 1),
    )

private val earlier =
    listOf(
        row("5", "7.25", "Lunch", "26 Dec 2026" to "18:45", OrderStatusUi.Paid(finalized = true)),
        row("6", "4.00", null, "26 Dec 2026" to "16:20", OrderStatusUi.Expired),
        row("7", "9.90", "Table 9", "26 Dec 2026" to "09:15", OrderStatusUi.Unknown, check = CheckUi.Failed),
        row("8", "2.00", null, "26 Dec 2026" to "09:00", OrderStatusUi.Unknown, check = CheckUi.First),
    )

private val hostileRows =
    listOf(
        OrderRowUi(
            "long",
            AmountUi("18,446,744,073,709.551615", HostileText.SYMBOL),
            HostileText.LONG,
            HostileText.LONG,
            "27 Dec 2026",
            "14:05",
            OrderStatusUi.Unknown,
        ),
        OrderRowUi(
            "rtl",
            AmountUi("12.50", HostileText.SYMBOL_RIGHT_TO_LEFT),
            HostileText.RIGHT_TO_LEFT,
            HostileText.RIGHT_TO_LEFT,
            "27 Dec 2026",
            "2:05\u202FPM",
            OrderStatusUi.AwaitingPayment,
        ),
    )

internal val historyStates: Map<String, HistoryUi> =
    linkedMapOf(
        "list" to HistoryUi.Content(today + earlier),
        "empty" to HistoryUi.Content(emptyList()),
        "loading" to HistoryUi.Loading,
        "failed" to HistoryUi.Failed,
        "hostile" to HistoryUi.Content(hostileRows),
    )

private const val ADDRESS = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
private const val NEW_ADDRESS = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"

internal val setupStates: Map<String, SetupUi> =
    linkedMapOf(
        "first" to SetupUi(),
        "typed" to SetupUi(typedAddress = ADDRESS),
        "invalid" to SetupUi(typedAddress = "not-an-address", addressError = AddressError.Invalid),
        "waiting" to SetupUi(connecting = true),
        "no-wallet" to SetupUi(walletError = WalletError.NoWallet),
        "refused" to SetupUi(walletError = WalletError.Refused),
        "timeout" to SetupUi(walletError = WalletError.Timeout),
        "wallet-failed" to SetupUi(walletError = WalletError.Failed),
        "change" to SetupUi(savedAddress = ADDRESS),
        "confirm" to SetupUi(pendingAddress = ADDRESS),
        "change-confirm" to SetupUi(savedAddress = ADDRESS, pendingAddress = NEW_ADDRESS),
    )

@ScreenPreviews
@Composable
private fun History01ListPreview() {
    ArrivalsTheme { HistoryDemo("list") }
}

@ScreenPreviews
@Composable
private fun History02EmptyPreview() {
    ArrivalsTheme { HistoryDemo("empty") }
}

@ScreenPreviews
@Composable
private fun History03LoadingPreview() {
    ArrivalsTheme { HistoryDemo("loading") }
}

@ScreenPreviews
@Composable
private fun History04FailedPreview() {
    ArrivalsTheme { HistoryDemo("failed") }
}

@ScreenPreviews
@Composable
private fun History05HostileTextPreview() {
    ArrivalsTheme { HistoryDemo("hostile") }
}

@ScreenPreviews
@Composable
private fun NewRequest01EmptyPreview() {
    ArrivalsTheme { NewRequestDemo("empty") }
}

@ScreenPreviews
@Composable
private fun NewRequest02FilledPreview() {
    ArrivalsTheme { NewRequestDemo("filled") }
}

@ScreenPreviews
@Composable
private fun NewRequest03RefusedPreview() {
    ArrivalsTheme { NewRequestDemo("refused") }
}

@ScreenPreviews
@Composable
private fun NewRequest04CreatingPreview() {
    ArrivalsTheme { NewRequestDemo("creating") }
}

@ScreenPreviews
@Composable
private fun NewRequest05NotSavedPreview() {
    ArrivalsTheme { NewRequestDemo("not-saved") }
}

@ScreenPreviews
@Composable
private fun NewRequest06HostileTextPreview() {
    ArrivalsTheme { NewRequestDemo("hostile") }
}

@ScreenPreviews
@Composable
private fun Setup01FirstPreview() {
    ArrivalsTheme { SetupDemo("first") }
}

@ScreenPreviews
@Composable
private fun Setup02TypedPreview() {
    ArrivalsTheme { SetupDemo("typed") }
}

@ScreenPreviews
@Composable
private fun Setup03InvalidPreview() {
    ArrivalsTheme { SetupDemo("invalid") }
}

@ScreenPreviews
@Composable
private fun Setup04WaitingPreview() {
    ArrivalsTheme { SetupDemo("waiting") }
}

@ScreenPreviews
@Composable
private fun Setup05NoWalletPreview() {
    ArrivalsTheme { SetupDemo("no-wallet") }
}

@ScreenPreviews
@Composable
private fun Setup06RefusedPreview() {
    ArrivalsTheme { SetupDemo("refused") }
}

@ScreenPreviews
@Composable
private fun Setup07ChangePreview() {
    ArrivalsTheme { SetupDemo("change") }
}

@ScreenPreviews
@Composable
private fun Setup08ConfirmPreview() {
    ArrivalsTheme { SetupDemo("confirm") }
}

@ScreenPreviews
@Composable
private fun Setup09ChangeConfirmPreview() {
    ArrivalsTheme { SetupDemo("change-confirm") }
}

@ScreenPreviews
@Composable
private fun AboutPreview() {
    ArrivalsTheme { AboutScreen("0.1.0", {}) }
}
