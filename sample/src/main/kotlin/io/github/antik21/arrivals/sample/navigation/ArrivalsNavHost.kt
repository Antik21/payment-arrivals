package io.github.antik21.arrivals.sample.navigation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import io.github.antik21.arrivals.sample.BuildConfig
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.HistoryUi
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.model.SetupUi
import io.github.antik21.arrivals.sample.ui.about.AboutScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.history.HistoryActions
import io.github.antik21.arrivals.sample.ui.history.HistoryScreen
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestActions
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestScreen
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen
import io.github.antik21.arrivals.sample.ui.setup.SetupActions
import io.github.antik21.arrivals.sample.ui.setup.SetupScreen

private const val TOKEN = "USDC"

/**
 * Not connected to the library, storage or a wallet yet. The placeholders never show a payment:
 * a request reads "could not check" and the history is empty.
 */
@Composable
fun ArrivalsNavHost() {
    val stack = rememberBackStack(Route.Setup)
    var address by rememberSaveable { mutableStateOf<String?>(null) }
    var typed by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    NavDisplay(backStack = stack, onBack = { stack.pop() }) { route ->
        NavEntry(route) {
            when (route) {
                Route.Setup -> {
                    SetupScreen(
                        SetupUi(typedAddress = typed, savedAddress = address),
                        SetupActions(
                            onConnectWallet = {},
                            onAddressChange = { typed = it },
                            onUseAddress = {
                                address = typed.trim()
                                stack.resetTo(Route.NewRequest)
                            },
                        ),
                        onBack = if (stack.size > 1) stack::pop else null,
                    )
                }

                Route.NewRequest -> {
                    NewRequestScreen(
                        NewRequestUi(TOKEN, amount, note),
                        NewRequestActions(
                            onAmountChange = { amount = it },
                            onNoteChange = { note = it },
                            onCreate = { stack.push(Route.Request("placeholder")) },
                            onHistory = { stack.push(Route.History) },
                            onAbout = { stack.push(Route.About) },
                            onChangeAddress = { stack.push(Route.Setup) },
                        ),
                    )
                }

                is Route.Request -> {
                    RequestScreen(
                        RequestUi(
                            amount = AmountUi(amount, TOKEN),
                            note = note.ifBlank { null },
                            code = null,
                            status = OrderStatusUi.Unknown,
                            secondsLeft = null,
                            nfc = NfcUi.Unsupported,
                            check = CheckUi.Failed,
                        ),
                        RequestActions(
                            onBack = { stack.pop() },
                            onDetails = { stack.push(Route.Details(route.orderId)) },
                            onNewRequest = { stack.resetTo(Route.NewRequest) },
                            onOpenNfcSettings = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
                            onCheckAgain = {},
                            onShowCodeAnyway = {},
                        ),
                    )
                }

                Route.History -> {
                    HistoryScreen(
                        HistoryUi.Content(emptyList()),
                        HistoryActions(
                            onBack = { stack.pop() },
                            onOpen = { stack.push(Route.Details(it)) },
                            onRetry = {},
                            onNewRequest = { stack.resetTo(Route.NewRequest) },
                        ),
                    )
                }

                is Route.Details -> {
                    OrderDetailsScreen(
                        OrderDetailsState.Failed,
                        OrderDetailsActions(
                            { stack.pop() },
                            {},
                            {},
                            RefundActions({}, {}, {}, {}),
                            onCopy = context::copy,
                        ),
                    )
                }

                Route.About -> {
                    AboutScreen(BuildConfig.VERSION_NAME, { stack.pop() })
                }
            }
        }
    }
}

private fun Context.copy(value: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, value))
}
