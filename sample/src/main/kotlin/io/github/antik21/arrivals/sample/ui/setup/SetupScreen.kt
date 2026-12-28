package io.github.antik21.arrivals.sample.ui.setup

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AddressBlock
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.Explainer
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
    val onAccept: () -> Unit,
    val onCancel: () -> Unit,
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
            state.pendingAddress?.let {
                Confirmation(it, state.savedAddress, actions)
                return@ScrollingContent
            }
            Explainer(
                R.drawable.ic_wallet,
                stringResource(R.string.setup_headline),
                stringResource(R.string.setup_intro),
            )
            state.savedAddress?.let {
                Sheet {
                    AddressBlock(
                        stringResource(R.string.setup_current),
                        it,
                        Modifier.testTag(TestTags.SAVED_ADDRESS),
                    )
                }
            }
            Wallet(state, actions.onConnectWallet)
            TypedAddress(state, actions)
        }
    }
}

@Composable
private fun Confirmation(
    address: String,
    current: String?,
    actions: SetupActions,
) {
    SectionTitle(stringResource(R.string.setup_confirm_title))
    Sheet {
        AddressBlock(
            stringResource(R.string.setup_new_address),
            address,
            Modifier.testTag(TestTags.PENDING_ADDRESS),
        )
    }
    if (current != null && current != address) {
        Sheet { AddressBlock(stringResource(R.string.setup_current), current) }
        IssueNotice(stringResource(R.string.setup_address_changes), stringResource(R.string.setup_old_orders))
    } else {
        BodyText(stringResource(R.string.setup_confirm_hint))
    }
    PrimaryButton(
        stringResource(R.string.setup_accept),
        actions.onAccept,
        Modifier.testTag(TestTags.ACCEPT_ADDRESS),
    )
    SecondaryButton(
        stringResource(R.string.action_cancel),
        actions.onCancel,
        Modifier.testTag(TestTags.CANCEL_ADDRESS),
    )
}

@Composable
private fun Wallet(
    state: SetupUi,
    onConnect: () -> Unit,
) {
    PrimaryButton(
        stringResource(R.string.setup_connect),
        onConnect,
        Modifier.testTag(TestTags.CONNECT_WALLET),
        busy = state.connecting,
    )
    if (state.connecting) {
        BodyText(
            stringResource(R.string.setup_waiting),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    state.walletError?.let {
        IssueNotice(
            stringResource(R.string.setup_wallet_failed),
            stringResource(it.message),
            Modifier.testTag(TestTags.WALLET_ERROR),
        )
    }
}

@Composable
private fun TypedAddress(
    state: SetupUi,
    actions: SetupActions,
) {
    val ready = state.typedAddress.isNotBlank() && !state.connecting && !state.checking
    SectionTitle(stringResource(R.string.setup_or_type))
    TextInput(
        state.typedAddress,
        actions.onAddressChange,
        stringResource(R.string.setup_address_label),
        Modifier.testTag(TestTags.ADDRESS_INPUT),
        kind = InputKind.Key,
        error = state.addressError?.let { stringResource(it.message) },
        enabled = !state.connecting,
        // The keyboard covers the button below. The model judges whether it can: this screen may lag behind it.
        onGo = actions.onUseAddress,
    )
    if (state.typedAddress.isNotBlank() && state.addressError == null) {
        AddressBlock(stringResource(R.string.setup_check_address), state.typedAddress.trim())
    }
    SecondaryButton(
        stringResource(R.string.setup_use_address),
        actions.onUseAddress,
        Modifier.testTag(TestTags.USE_ADDRESS),
        enabled = ready,
        busy = state.checking,
    )
    if (state.checking) {
        BodyText(
            stringResource(R.string.setup_checking),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
