package io.github.antik21.arrivals.sample.ui.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.ActionPair
import io.github.antik21.arrivals.sample.designsystem.Arrival
import io.github.antik21.arrivals.sample.designsystem.Arrivals
import io.github.antik21.arrivals.sample.designsystem.FullBrightness
import io.github.antik21.arrivals.sample.designsystem.HeadRemark
import io.github.antik21.arrivals.sample.designsystem.HeadText
import io.github.antik21.arrivals.sample.designsystem.Headline
import io.github.antik21.arrivals.sample.designsystem.Hint
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.OrderNote
import io.github.antik21.arrivals.sample.designsystem.PayeeLabel
import io.github.antik21.arrivals.sample.designsystem.PresentingLayout
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.QrCard
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.TotalAmount
import io.github.antik21.arrivals.sample.designsystem.rememberArrival
import io.github.antik21.arrivals.sample.format.formatTimeLeft
import io.github.antik21.arrivals.sample.format.unbroken
import io.github.antik21.arrivals.sample.model.Celebration
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.isSettled
import io.github.antik21.arrivals.sample.ui.OrderStatusStage

private const val CODE_FIRST_FONT_SCALE = 1.3f

data class RequestActions(
    val onBack: () -> Unit,
    val onDetails: () -> Unit,
    val onNewRequest: () -> Unit,
    val onOpenNfcSettings: () -> Unit,
    val onCheckAgain: () -> Unit,
    val onShowCodeAnyway: () -> Unit,
)

@Composable
fun RequestScreen(
    state: RequestUi,
    actions: RequestActions,
    modifier: Modifier = Modifier,
) {
    // Not saved on purpose: a screen that comes back, from the details or a rotation, finds the result already seen.
    var memory by remember { mutableStateOf(Celebration()) }
    val final = state.shownStatus == OrderStatusUi.Paid(finalized = true)
    val play = remember(final) { memory.after(state.shownStatus).play }
    SideEffect { memory = memory.after(state.shownStatus).memory }
    val arrival = rememberArrival(play)

    ScreenFrame(stringResource(R.string.request_title), modifier.testTag(TestTags.REQUEST_SCREEN), actions.onBack) {
        val code = state.offeredCode
        val density = LocalDensity.current
        val height =
            with(density) {
                LocalWindowInfo.current.containerSize.height
                    .toDp()
            }
        // Large fonts push the code off a phone screen, so there it goes first. Half a screen keeps the status first.
        val large = density.fontScale > CODE_FIRST_FONT_SCALE
        val codeFirst = code != null && large && height >= Arrivals.sizes.tallWindow
        // Moved, not rebuilt, when it changes places: a status in a new node is not announced by TalkBack.
        val status = remember { movableContentOf { now: RequestUi, shown: Arrival -> Standing(now, shown) } }
        PresentingLayout(
            head = {
                Summary(state)
                if (!codeFirst) status(state, arrival)
            },
            shown =
                code?.let {
                    {
                        // Above a code it would push it past a short window; under large fonts it has to lead.
                        Handover(it, state, warningFirst = codeFirst)
                        if (!codeFirst) UnderCode(state, actions)
                    }
                },
            actions = {
                if (codeFirst) {
                    status(state, arrival)
                    UnderCode(state, actions)
                }
                OtherActions(state, actions)
            },
            primary = primaryAction(state, actions),
        )
    }
}

@Composable
private fun Summary(state: RequestUi) {
    val due = state.stillDue
    val partly = state.shownStatus is OrderStatusUi.PartiallyPaid
    Headline {
        state.label?.let { PayeeLabel(it, brief = true) }
        if (due != null) {
            HeadRemark(stringResource(if (partly) R.string.request_still_due else R.string.request_code_figure))
        } else if (partly) {
            HeadRemark(stringResource(R.string.request_order_total), Modifier.testTag(TestTags.ORDER_TOTAL))
        }
        val figure = due ?: state.amount
        TotalAmount(figure.value, figure.symbol, Modifier.testTag(TestTags.AMOUNT))
        if (due != null) {
            HeadRemark(
                stringResource(R.string.request_of_total, unbroken(state.amount.text)),
                Modifier.testTag(TestTags.ORDER_TOTAL),
            )
        }
        state.note?.let { OrderNote(it, brief = true) }
    }
}

@Composable
private fun Standing(
    state: RequestUi,
    arrival: Arrival,
) {
    val seconds = state.secondsLeft.takeIf { state.shownStatus.isOpen() }
    OrderStatusStage(
        state.shownStatus,
        check = state.check,
        hero = state.offeredCode == null,
        arrival = arrival,
        timeLeft = seconds?.let { stringResource(R.string.request_time_left, formatTimeLeft(it)) },
    )
    Vanished(state.vanished, state.noticeUnsaved)
    // With a code on screen the notice goes below it.
    if (state.offeredCode == null) Issues(state.issueCount)
    if (state.codeMissing) {
        IssueNotice(stringResource(R.string.request_no_code_title), stringResource(R.string.request_no_code_message))
    }
}

@Composable
private fun UnderCode(
    state: RequestUi,
    actions: RequestActions,
) {
    if (state.offeredCode != null) {
        Issues(state.issueCount)
        NfcHint(state.nfc, actions.onOpenNfcSettings)
    }
}

@Composable
private fun Issues(count: Int) {
    if (count > 0) {
        IssueNotice(
            pluralStringResource(R.plurals.issue_count, count, count),
            stringResource(R.string.request_issues_message),
        )
    }
}

@Composable
internal fun Vanished(
    amounts: List<String>,
    unsaved: Boolean,
) {
    if (unsaved) {
        IssueNotice(
            stringResource(R.string.notice_unsaved_title),
            stringResource(R.string.notice_unsaved_about),
            Modifier.testTag(TestTags.NOTICE_UNSAVED),
            severe = true,
        )
    }
    amounts.forEach {
        IssueNotice(
            stringResource(R.string.vanished_title),
            stringResource(R.string.vanished_about, unbroken(it)),
            Modifier.testTag(TestTags.VANISHED),
            severe = true,
        )
    }
}

@Composable
private fun Handover(
    code: PaymentCodeUi,
    state: RequestUi,
    warningFirst: Boolean,
) {
    FullBrightness()
    val asks = unbroken(code.asks.text)
    // One block, so the code never appears without the amount it asks for.
    Headline {
        if (warningFirst) MayBePaid(state)
        QrCard(
            code.uri,
            stringResource(R.string.request_qr_description, asks),
            Modifier.testTag(TestTags.QR),
        )
        HeadText(stringResource(R.string.request_code_asks, asks), Modifier.testTag(TestTags.CODE_AMOUNT))
        if (!warningFirst) MayBePaid(state)
    }
}

@Composable
private fun MayBePaid(state: RequestUi) {
    if (state.needsCheck) {
        HeadText(stringResource(R.string.request_may_be_paid), Modifier.testTag(TestTags.MAY_BE_PAID))
    }
}

@Composable
private fun NfcHint(
    nfc: NfcUi,
    onOpenSettings: () -> Unit,
) {
    val text =
        when (nfc) {
            NfcUi.Ready -> R.string.nfc_ready
            NfcUi.Off -> R.string.nfc_off
            NfcUi.Unsupported -> return
        }
    Hint(R.drawable.ic_nfc, stringResource(text), Modifier.testTag(TestTags.NFC_HINT))
    if (nfc == NfcUi.Off) {
        SecondaryButton(
            stringResource(R.string.nfc_settings),
            onOpenSettings,
            Modifier.testTag(TestTags.NFC_SETTINGS),
        )
    }
}

/** Check again while unverified, the next order once this one is settled, otherwise none. */
private fun primaryAction(
    state: RequestUi,
    actions: RequestActions,
): (@Composable () -> Unit)? =
    when {
        state.needsCheck -> {
            {
                PrimaryButton(
                    stringResource(R.string.request_check_again),
                    actions.onCheckAgain,
                    Modifier.testTag(TestTags.CHECK_AGAIN),
                )
            }
        }

        state.shownStatus.isSettled() -> {
            {
                ActionPair(
                    primary = {
                        PrimaryButton(
                            stringResource(R.string.request_new),
                            actions.onNewRequest,
                            it.testTag(TestTags.NEW_REQUEST),
                        )
                    },
                    secondary = { DetailsButton(actions, it) },
                )
            }
        }

        else -> {
            null
        }
    }

@Composable
private fun OtherActions(
    state: RequestUi,
    actions: RequestActions,
) {
    // Once the order is settled both actions sit in the bar below.
    if (!state.shownStatus.isSettled()) {
        ActionPair(
            primary = {
                SecondaryButton(
                    stringResource(R.string.request_new),
                    actions.onNewRequest,
                    it.testTag(TestTags.NEW_REQUEST),
                )
            },
            secondary = { DetailsButton(actions, it) },
        )
    }
    // Last and set apart: showing the code again can get an order paid twice.
    if (state.needsCheck && state.code != null && !state.codeRevealed) {
        Column(
            Modifier.padding(top = Arrivals.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
        ) {
            HeadText(stringResource(R.string.request_may_be_paid))
            SecondaryButton(
                stringResource(R.string.request_show_code),
                actions.onShowCodeAnyway,
                Modifier.testTag(TestTags.SHOW_CODE),
            )
        }
    }
}

@Composable
private fun DetailsButton(
    actions: RequestActions,
    modifier: Modifier = Modifier,
) {
    SecondaryButton(
        stringResource(R.string.request_details),
        actions.onDetails,
        modifier.testTag(TestTags.OPEN_DETAILS),
    )
}

/** Still worth telling how long is left. */
private fun OrderStatusUi.isOpen(): Boolean = this !is OrderStatusUi.Paid && this != OrderStatusUi.Expired
