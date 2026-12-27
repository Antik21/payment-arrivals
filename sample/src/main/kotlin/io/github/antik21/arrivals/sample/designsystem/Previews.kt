package io.github.antik21.arrivals.sample.designsystem

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import io.github.antik21.arrivals.sample.R

@Preview(name = "Light", showBackground = true, widthDp = 360, heightDp = 780)
@Preview(
    name = "Dark",
    showBackground = true,
    widthDp = 360,
    heightDp = 780,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
annotation class LightDarkPreviews

@LightDarkPreviews
@Preview(name = "Font 2.0", showBackground = true, widthDp = 360, heightDp = 780, fontScale = 2f)
annotation class ThemePreviews

/** Screens add a small phone on its side. */
@ThemePreviews
@Preview(name = "Small landscape", showBackground = true, widthDp = 640, heightDp = 320)
annotation class ScreenPreviews

/** The hardest widths and sizes. */
@Preview(name = "320 wide, font 2.0", showBackground = true, widthDp = 320, heightDp = 780, fontScale = 2f)
@Preview(name = "Small landscape", showBackground = true, widthDp = 640, heightDp = 320)
annotation class StressPreviews

@ThemePreviews
@Composable
private fun ComponentsPreview() {
    ArrivalsTheme {
        ScrollingContent(Modifier.background(MaterialTheme.colorScheme.background)) {
            TotalAmount("1,250.00", "USDC")
            Tone.entries.forEach { StatusBadge(it.name, R.drawable.ic_waiting, it) }
            IssueNotice("Paid twice", "Refund the second transfer.")
            IssueNotice("Review by hand", "One transaction names several orders.", severe = true)
            PrimaryButton("Primary", {})
            SecondaryButton("Secondary", {}, busy = true)
            TextInput("", {}, "Amount", kind = InputKind.Decimal, hint = "In USDC", error = "Enter an amount")
            Sheet { Field("Reference", "7Yq3…9fKd", isKey = true) }
        }
    }
}

@ThemePreviews
@Composable
private fun QrCardPreview() {
    ArrivalsTheme { QrCard("solana:11111111111111111111111111111111?amount=1", "QR code") }
}

@ThemePreviews
@Composable
private fun FramePreview() {
    ArrivalsTheme {
        ScreenFrame("History", onBack = {}) { EmptyState("No requests yet", "Requests you create appear here.") }
    }
}

@ThemePreviews
@Composable
private fun ErrorStatePreview() {
    ArrivalsTheme { ErrorState("Could not load", "Try again.") { PrimaryButton("Retry", {}) } }
}
