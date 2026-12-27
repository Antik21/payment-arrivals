package io.github.antik21.arrivals.sample.ui.newrequest

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.InputKind
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.ScrollingContent
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.TextInput
import io.github.antik21.arrivals.sample.designsystem.TopBarAction
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.TestTags

data class NewRequestActions(
    val onAmountChange: (String) -> Unit,
    val onNoteChange: (String) -> Unit,
    val onCreate: () -> Unit,
    val onHistory: () -> Unit,
    val onAbout: () -> Unit,
    val onChangeAddress: () -> Unit,
)

@Composable
fun NewRequestScreen(
    state: NewRequestUi,
    actions: NewRequestActions,
    modifier: Modifier = Modifier,
) {
    ScreenFrame(
        stringResource(R.string.new_title),
        modifier.testTag(TestTags.NEW_REQUEST_SCREEN),
        actions = {
            TopBarAction(
                R.drawable.ic_history,
                stringResource(R.string.history_title),
                actions.onHistory,
                Modifier.testTag(TestTags.OPEN_HISTORY),
            )
            TopBarAction(
                R.drawable.ic_info,
                stringResource(R.string.about_title),
                actions.onAbout,
                Modifier.testTag(TestTags.OPEN_ABOUT),
            )
        },
    ) {
        ScrollingContent {
            TextInput(
                state.amount,
                actions.onAmountChange,
                stringResource(R.string.new_amount),
                Modifier.testTag(TestTags.AMOUNT_INPUT),
                kind = InputKind.Decimal,
                error = state.amountError?.let { stringResource(it.message) },
                hint = stringResource(R.string.amount_in_token, state.tokenSymbol),
                enabled = !state.creating,
            )
            TextInput(
                state.note,
                actions.onNoteChange,
                stringResource(R.string.new_note),
                Modifier.testTag(TestTags.NOTE_INPUT),
                enabled = !state.creating,
            )
            PrimaryButton(
                stringResource(R.string.new_create),
                actions.onCreate,
                Modifier.testTag(TestTags.CREATE),
                enabled = state.amount.isNotBlank() && state.amountError == null,
                busy = state.creating,
            )
            SecondaryButton(
                stringResource(R.string.new_change_address),
                actions.onChangeAddress,
                Modifier.testTag(TestTags.CHANGE_ADDRESS),
            )
        }
    }
}
