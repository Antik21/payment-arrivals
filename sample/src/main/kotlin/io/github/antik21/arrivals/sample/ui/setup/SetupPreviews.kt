package io.github.antik21.arrivals.sample.ui.setup

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.ScreenPreviews
import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.SetupUi
import io.github.antik21.arrivals.sample.model.WalletError

private class SetupStates : PreviewParameterProvider<SetupUi> {
    override val values =
        sequenceOf(
            SetupUi(),
            SetupUi(connecting = true),
            SetupUi(typedAddress = "not-an-address", addressError = AddressError.Invalid),
            SetupUi(walletError = WalletError.NoWallet, savedAddress = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"),
        )
}

@ScreenPreviews
@Composable
private fun SetupPreview(
    @PreviewParameter(SetupStates::class) state: SetupUi,
) {
    ArrivalsTheme { SetupScreen(state, SetupActions({}, {}, {})) }
}
