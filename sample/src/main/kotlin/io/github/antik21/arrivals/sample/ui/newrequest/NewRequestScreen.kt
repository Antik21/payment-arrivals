package io.github.antik21.arrivals.sample.ui.newrequest

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AmountField
import io.github.antik21.arrivals.sample.designsystem.FormLayout
import io.github.antik21.arrivals.sample.designsystem.InputKind
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.TextInput
import io.github.antik21.arrivals.sample.designsystem.TopBarAction
import io.github.antik21.arrivals.sample.logic.NOTE_LENGTH
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.RequestBlockUi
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
                R.drawable.ic_receipt,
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
        FormLayout(primary = { CreateButton(state, actions.onCreate) }) {
            AmountField(
                state.amount,
                actions.onAmountChange,
                stringResource(R.string.new_amount),
                state.tokenSymbol,
                error = state.amountError?.let { stringResource(it.message) },
                errors = AmountError.entries.map { stringResource(it.message) },
                modifier = Modifier.testTag(TestTags.AMOUNT_INPUT),
                enabled = !state.creating,
                revision = state.revision,
            )
            if (state.saveFailed) {
                IssueNotice(
                    stringResource(R.string.save_failed),
                    stringResource(R.string.save_failed_message),
                    Modifier.testTag(TestTags.SAVE_FAILED),
                    severe = true,
                )
            }
            state.blocked?.let { Blocked(it) }
            TextInput(
                state.note,
                actions.onNoteChange,
                stringResource(R.string.new_note),
                Modifier.testTag(TestTags.NOTE_INPUT),
                enabled = !state.creating,
                revision = state.revision,
                maxLength = NOTE_LENGTH,
                hint = stringResource(R.string.new_note_count, state.note.length, NOTE_LENGTH),
                tooLong = { length -> stringResource(R.string.new_note_refused, length, NOTE_LENGTH) },
            )
            SecondaryButton(
                stringResource(R.string.new_change_address),
                actions.onChangeAddress,
                Modifier.testTag(TestTags.CHANGE_ADDRESS),
            )
        }
    }
}

@Composable
private fun Blocked(why: RequestBlockUi) {
    val (title, about) =
        when (why) {
            is RequestBlockUi.ClockOff -> {
                stringResource(R.string.new_clock_off) to
                    stringResource(R.string.new_clock_off_about, why.phone, why.network)
            }

            is RequestBlockUi.BadAddress -> {
                stringResource(R.string.new_bad_address) to stringResource(why.why.message)
            }
        }
    IssueNotice(
        title,
        about,
        Modifier.testTag(TestTags.REQUEST_BLOCKED),
        severe = why is RequestBlockUi.BadAddress,
    )
}

/** Names the exact amount that will be asked for. */
@Composable
private fun CreateButton(
    state: NewRequestUi,
    onCreate: () -> Unit,
) {
    val warned = state.blocked as? RequestBlockUi.ClockOff
    val label = if (warned == null) R.string.new_create_amount else R.string.new_create_anyway
    PrimaryButton(
        state.asks?.let { stringResource(label, it.text) } ?: stringResource(R.string.new_create),
        onCreate,
        Modifier.testTag(TestTags.CREATE),
        enabled = state.asks != null && warned?.ready != false,
        busy = state.creating,
    )
}
