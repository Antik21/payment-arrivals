package io.github.antik21.arrivals.sample.ui.newrequest

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.ScreenPreviews
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.ui.HostileText

private class NewRequestStates : PreviewParameterProvider<NewRequestUi> {
    override val values =
        sequenceOf(
            NewRequestUi("USDC"),
            NewRequestUi("USDC", amount = "12.50", note = "Table 4, two coffees"),
            NewRequestUi("USDC", amount = "0.0000001", amountError = AmountError.TooManyDecimals),
            NewRequestUi("USDC", amount = "3", creating = true),
            // Keyboards in many locales type a decimal comma.
            NewRequestUi("USDC", amount = "12,50"),
            NewRequestUi(HostileText.SYMBOL, amount = "18446744073709.551615", note = HostileText.LONG),
            NewRequestUi(HostileText.SYMBOL_RIGHT_TO_LEFT, amount = "1", note = HostileText.RIGHT_TO_LEFT),
        )
}

@ScreenPreviews
@Composable
private fun NewRequestPreview(
    @PreviewParameter(NewRequestStates::class) state: NewRequestUi,
) {
    ArrivalsTheme { NewRequestScreen(state, NewRequestActions({}, {}, {}, {}, {}, {})) }
}
