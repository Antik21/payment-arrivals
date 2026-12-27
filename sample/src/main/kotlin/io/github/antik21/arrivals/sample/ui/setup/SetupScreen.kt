package io.github.antik21.arrivals.sample.ui.setup

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.InputKind
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.ScrollingContent
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.Sheet
import io.github.antik21.arrivals.sample.designsystem.TextInput
import io.github.antik21.arrivals.sample.model.SetupUi
import io.github.antik21.arrivals.sample.model.TestTags

data class SetupActions(
    val onConnectWallet: () -> Unit,
    val onAddressChange: (String) -> Unit,
    val onUseAddress: () -> Unit,
)

@Composable
fun SetupScreen(
    state: SetupUi,
    actions: SetupActions,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    ScreenFrame(stringResource(R.string.setup_title), modifier.testTag(TestTags.SETUP_SCREEN), onBack) {
        ScrollingContent {
            BodyText(stringResource(R.string.setup_intro))
            state.savedAddress?.let {
                Sheet {
                    Field(
                        stringResource(R.string.setup_current),
                        it,
                        Modifier.testTag(TestTags.SAVED_ADDRESS),
                        isKey = true,
                    )
                }
            }
            PrimaryButton(
                stringResource(R.string.setup_connect),
                actions.onConnectWallet,
                Modifier.testTag(TestTags.CONNECT_WALLET),
                busy = state.connecting,
            )
            state.walletError?.let {
                IssueNotice(
                    stringResource(R.string.setup_wallet_failed),
                    stringResource(it.message),
                    Modifier.testTag(TestTags.WALLET_ERROR),
                )
            }
            SectionTitle(stringResource(R.string.setup_or_type))
            TextInput(
                state.typedAddress,
                actions.onAddressChange,
                stringResource(R.string.setup_address_label),
                Modifier.testTag(TestTags.ADDRESS_INPUT),
                kind = InputKind.Key,
                error = state.addressError?.let { stringResource(it.message) },
                enabled = !state.connecting,
            )
            SecondaryButton(
                stringResource(R.string.setup_use_address),
                actions.onUseAddress,
                Modifier.testTag(TestTags.USE_ADDRESS),
                enabled = state.typedAddress.isNotBlank() && !state.connecting,
            )
        }
    }
}
