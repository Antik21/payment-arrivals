package io.github.antik21.arrivals.sample.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.antik21.arrivals.sample.logic.AmountInput
import io.github.antik21.arrivals.sample.logic.readAmount
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.present.formatAmount
import io.github.antik21.arrivals.sample.screen.toUi
import io.github.antik21.arrivals.sample.ui.HostileText
import io.github.antik21.arrivals.sample.ui.history.HistoryActions
import io.github.antik21.arrivals.sample.ui.history.HistoryScreen
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestActions
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestScreen
import io.github.antik21.arrivals.sample.ui.setup.SetupActions
import io.github.antik21.arrivals.sample.ui.setup.SetupScreen

private const val DECIMALS = 6

@Composable
internal fun HistoryDemo(name: String) {
    val state = historyStates[name] ?: historyStates.getValue("list")
    HistoryScreen(state, HistoryActions({}, {}, {}, {}))
}

/** Typing works and is judged by the app's own rules; nothing is created. */
@Composable
internal fun NewRequestDemo(name: String) {
    var amount by rememberSaveable {
        mutableStateOf(
            when (name) {
                "empty" -> ""
                "refused" -> "0.0000001"
                "hostile" -> "18446744073709.551615"
                else -> "12.50"
            },
        )
    }
    var note by rememberSaveable { mutableStateOf(if (name == "hostile") HostileText.LONG else "") }
    val symbol = if (name == "hostile") HostileText.SYMBOL else "USDC"
    val input = readAmount(amount, DECIMALS)
    NewRequestScreen(
        NewRequestUi(
            tokenSymbol = symbol,
            amount = amount,
            note = note,
            amountError = (input as? AmountInput.Invalid)?.problem?.toUi(),
            creating = name == "creating",
            asks = (input as? AmountInput.Valid)?.let { AmountUi(formatAmount(it.amount), symbol) },
            saveFailed = name == "not-saved",
        ),
        NewRequestActions({ amount = it }, { note = it }, {}, {}, {}, {}),
    )
}

@Composable
internal fun SetupDemo(name: String) {
    val initial = setupStates[name] ?: setupStates.getValue("first")
    var typed by rememberSaveable { mutableStateOf(initial.typedAddress) }
    SetupScreen(
        initial.copy(
            typedAddress = typed,
            addressError = initial.addressError.takeIf { typed == initial.typedAddress },
        ),
        SetupActions({}, { typed = it }, {}, {}, {}),
    )
}
