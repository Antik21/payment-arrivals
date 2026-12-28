package io.github.antik21.arrivals.sample.demo

import androidx.compose.runtime.Composable
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.ConfirmDialog
import io.github.antik21.arrivals.sample.designsystem.LightDarkPreviews
import io.github.antik21.arrivals.sample.designsystem.StressPreviews
import io.github.antik21.arrivals.sample.ui.details.MoneyFacts

@Composable
private fun Beyond() {
    ArrivalsTheme {
        ConfirmDialog(
            title = "Give back the payment?",
            message = "This also gives back the payment for the order itself.",
            confirm = "Yes, refund it",
            cancel = "Cancel",
            onConfirm = {},
            onCancel = {},
        ) { MoneyFacts("10.00 USDC", KEY) }
    }
}

@LightDarkPreviews
@Composable
private fun Dialog01BeyondPreview() {
    Beyond()
}

@StressPreviews
@Composable
private fun Dialog02StressPreview() {
    Beyond()
}
