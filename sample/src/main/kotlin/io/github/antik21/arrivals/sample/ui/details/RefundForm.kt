package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AddressBlock
import io.github.antik21.arrivals.sample.designsystem.AmountField
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.ConfirmDialog
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.InputKind
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.ScreenTitle
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.Stage
import io.github.antik21.arrivals.sample.designsystem.StatusStage
import io.github.antik21.arrivals.sample.designsystem.TaskSheet
import io.github.antik21.arrivals.sample.designsystem.TextInput
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.format.unbroken
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.DamagedState
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.text

data class RefundActions(
    val onAmountChange: (String) -> Unit,
    val onRecipientChange: (String) -> Unit,
    val onSign: () -> Unit,
    val onClose: () -> Unit,
    /** Signs after the person agreed to give back the payment for the order itself. */
    val onSignBeyond: () -> Unit,
)

@Composable
internal fun RefundForm(
    refund: RefundUi,
    actions: RefundActions,
    onCopy: (String) -> Unit,
) {
    TaskSheet(
        locked = refund.step == RefundStepUi.InWallet,
        onDismiss = actions.onClose,
        modifier = Modifier.testTag(TestTags.REFUND_FORM),
        footer = { RefundButtons(refund, actions) },
    ) { RefundContent(refund, onCopy, actions) }
}

@Composable
internal fun RefundContent(
    refund: RefundUi,
    onCopy: (String) -> Unit,
    actions: RefundActions,
) {
    ScreenTitle(stringResource(R.string.refund_title))
    CaptionText(stringResource(R.string.issue_transaction, shortenKey(refund.transferSignature)))
    val step = refund.step
    if (step is RefundStepUi.Sent) {
        Sent(step, refund.recipient.address, onCopy)
    } else if (step is RefundStepUi.Finished) {
        Finished(step, refund.recipient.address, onCopy)
    } else {
        Inputs(refund, actions)
        if (refund.excessFrom.isNotEmpty()) {
            val from = refund.excessFrom.joinToString { shortenKey(it) }
            IssueNotice(
                stringResource(R.string.refund_excess_title),
                stringResource(R.string.refund_excess_from, from),
            )
        }
        refund.beyond?.let {
            IssueNotice(stringResource(it.notice()), it.text(), Modifier.testTag(TestTags.REFUND_BEYOND))
        }
        if (step is RefundStepUi.Problem) {
            IssueNotice(
                stringResource(step.problem.title),
                stringResource(step.reason?.text() ?: step.problem.message),
                Modifier.testTag(TestTags.REFUND_FAILED),
                severe = !step.canRetry,
            )
        }
    }
}

/** Apart from the content, so that the sheet can keep them still. */
@Composable
internal fun RefundButtons(
    refund: RefundUi,
    actions: RefundActions,
) {
    val step = refund.step
    val offered =
        step == RefundStepUi.Editing ||
            step == RefundStepUi.InWallet ||
            (step is RefundStepUi.Problem && step.canRetry)
    if (offered) {
        var asking by rememberSaveable { mutableStateOf(false) }
        if (asking && refund.beyond != null) {
            ConfirmDialog(
                title =
                    stringResource(
                        if (refund.beyond is BeyondUi.Damaged) {
                            R.string.refund_damaged_title
                        } else {
                            R.string.refund_beyond_title
                        },
                    ),
                message = refund.beyond.text(),
                confirm = stringResource(R.string.refund_beyond_confirm),
                cancel = stringResource(R.string.action_cancel),
                onConfirm = {
                    asking = false
                    actions.onSignBeyond()
                },
                onCancel = { asking = false },
                modifier = Modifier.testTag(TestTags.BEYOND_CONFIRM),
            ) { MoneyFacts("${refund.amount} ${refund.tokenSymbol}", refund.recipient.address) }
        }
        PrimaryButton(
            stringResource(R.string.refund_sign),
            { if (refund.beyond != null) asking = true else actions.onSign() },
            Modifier.testTag(TestTags.REFUND_SIGN),
            enabled = refund.canSign(),
            busy = step == RefundStepUi.InWallet,
        )
    }
    SecondaryButton(
        stringResource(R.string.action_close),
        actions.onClose,
        Modifier.testTag(TestTags.REFUND_CLOSE),
        enabled = step != RefundStepUi.InWallet,
    )
}

private fun BeyondUi.notice(): Int =
    if (this is BeyondUi.Damaged) R.string.refund_damaged_notice else R.string.refund_beyond_notice

@Composable
private fun BeyondUi.Damaged.damagedText(): String {
    val lines =
        records.map {
            val state =
                when (it.state) {
                    DamagedState.Open -> R.string.refund_damaged_open
                    DamagedState.Sent -> R.string.refund_damaged_sent
                    DamagedState.Stated -> R.string.refund_damaged_stated
                }
            stringResource(state, unbroken(it.amount))
        }
    val about = stringResource(R.string.refund_damaged_about, lines.joinToString("\n"))
    val open = records.any { it.state == DamagedState.Open }
    val late = if (open) stringResource(R.string.refund_damaged_may_land) else null
    return listOfNotNull(about, late, also?.text()).joinToString("\n\n")
}

@Composable
private fun BeyondUi.text(): String =
    when (this) {
        is BeyondUi.Returned -> stringResource(R.string.refund_beyond_about, unbroken(amount))
        BeyondUi.MoreThanExcess -> stringResource(R.string.refund_beyond_more)
        BeyondUi.NotFinal -> stringResource(R.string.refund_beyond_not_final)
        is BeyondUi.Damaged -> damagedText()
    }

// Sent is an outcome too, but not the last one.
@Composable
private fun Sent(
    step: RefundStepUi.Sent,
    address: String,
    onCopy: (String) -> Unit,
) {
    StatusStage(
        Stage.Settling,
        stringResource(R.string.refund_sent),
        stringResource(R.string.refund_sent_about),
        R.drawable.ic_settling,
    )
    AddressBlock(stringResource(R.string.refund_to), address)
    KeyFact(
        stringResource(R.string.refund_signature),
        shortenKey(step.signature),
        { onCopy(step.signature) },
        Modifier.testTag(TestTags.REFUND_SENT),
    )
}

@Composable
private fun Finished(
    step: RefundStepUi.Finished,
    address: String,
    onCopy: (String) -> Unit,
) {
    val outcome =
        when {
            step.stated -> {
                Outcome(
                    Stage.Unverified,
                    R.string.refund_final_stated,
                    R.string.refund_final_stated_about,
                    R.drawable.ic_refund,
                )
            }

            step.landed -> {
                Outcome(Stage.Arrived, R.string.refund_final, R.string.refund_final_about, R.drawable.ic_finalized)
            }

            else -> {
                Outcome(Stage.Failed, R.string.refund_final_not, R.string.refund_final_not_about, R.drawable.ic_issue)
            }
        }
    StatusStage(
        outcome.stage,
        stringResource(outcome.title),
        stringResource(outcome.explanation),
        outcome.icon,
        titleModifier = Modifier.testTag(TestTags.REFUND_FINISHED),
    )
    AddressBlock(stringResource(R.string.refund_to), address)
    step.signature?.let {
        KeyFact(
            stringResource(R.string.refund_signature),
            shortenKey(it),
            { onCopy(it) },
            Modifier.testTag(TestTags.REFUND_SENT),
        )
    }
}

private data class Outcome(
    val stage: Stage,
    val title: Int,
    val explanation: Int,
    val icon: Int,
)

@Composable
private fun Inputs(
    refund: RefundUi,
    actions: RefundActions,
) {
    val step = refund.step
    val editable = step == RefundStepUi.Editing || (step is RefundStepUi.Problem && step.canRetry)
    val available = refund.available?.let(::unbroken)
    val tooLarge = available?.let { stringResource(R.string.refund_too_large, it) }

    @Composable
    fun message(error: AmountError) = tooLarge.takeIf { error == AmountError.TooLarge } ?: stringResource(error.message)
    val texts = "${refund.transferSignature}/${refund.revision}"
    AmountField(
        refund.amount,
        actions.onAmountChange,
        stringResource(R.string.refund_amount),
        refund.tokenSymbol,
        error = refund.amountError?.let { message(it) },
        errors = AmountError.entries.map { message(it) },
        modifier = Modifier.testTag(TestTags.REFUND_AMOUNT),
        enabled = editable,
        hint = available?.let { stringResource(R.string.refund_available, it) },
        revision = texts,
    )
    when (val recipient = refund.recipient) {
        is RefundRecipientUi.Known -> {
            AddressBlock(
                stringResource(R.string.refund_to),
                recipient.address,
                Modifier.testTag(TestTags.REFUND_RECIPIENT),
            )
        }

        is RefundRecipientUi.Ask -> {
            IssueNotice(stringResource(R.string.refund_ask_title), stringResource(R.string.refund_ask_about))
            TextInput(
                recipient.address,
                actions.onRecipientChange,
                stringResource(R.string.refund_to),
                Modifier.testTag(TestTags.REFUND_RECIPIENT),
                kind = InputKind.Key,
                error = (recipient.refusal?.text() ?: recipient.error?.message)?.let { stringResource(it) },
                enabled = editable,
                revision = texts,
            )
            if (recipient.address.isNotBlank() && recipient.error == null) {
                AddressBlock(
                    stringResource(R.string.refund_check_address),
                    recipient.address,
                    Modifier.testTag(TestTags.REFUND_CHECK),
                )
            }
        }
    }
}

internal fun RefundUi.canSign(): Boolean =
    amount.isNotBlank() &&
        amountError == null &&
        when (recipient) {
            is RefundRecipientUi.Known -> true
            is RefundRecipientUi.Ask -> recipient.address.isNotBlank() && recipient.error == null
        }
