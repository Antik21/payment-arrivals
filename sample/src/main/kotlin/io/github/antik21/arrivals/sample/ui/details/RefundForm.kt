package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AddressBlock
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.InputKind
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.TaskSheet
import io.github.antik21.arrivals.sample.designsystem.TextInput
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TestTags

data class RefundActions(
    val onAmountChange: (String) -> Unit,
    val onRecipientChange: (String) -> Unit,
    val onSign: () -> Unit,
    val onClose: () -> Unit,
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
    ) { RefundContent(refund, actions, onCopy) }
}

@Composable
internal fun RefundContent(
    refund: RefundUi,
    actions: RefundActions,
    onCopy: (String) -> Unit,
) {
    SectionTitle(stringResource(R.string.refund_title, shortenKey(refund.transferSignature)))
    val step = refund.step
    if (step is RefundStepUi.Sent) {
        AddressBlock(stringResource(R.string.refund_to), refund.recipient.address)
        KeyFact(
            stringResource(R.string.refund_sent),
            shortenKey(step.signature),
            { onCopy(step.signature) },
            Modifier.testTag(TestTags.REFUND_SENT),
        )
        CaptionText(stringResource(R.string.refund_sent_about))
    } else {
        Inputs(refund, actions)
        if (step == RefundStepUi.Failed) {
            IssueNotice(
                stringResource(R.string.refund_failed),
                stringResource(R.string.refund_failed_about),
                Modifier.testTag(TestTags.REFUND_FAILED),
                severe = true,
            )
        }
        PrimaryButton(
            stringResource(R.string.refund_sign),
            actions.onSign,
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

@Composable
private fun Inputs(
    refund: RefundUi,
    actions: RefundActions,
) {
    val editable = refund.step != RefundStepUi.InWallet
    TextInput(
        refund.amount,
        actions.onAmountChange,
        stringResource(R.string.refund_amount),
        Modifier.testTag(TestTags.REFUND_AMOUNT),
        kind = InputKind.Decimal,
        error = refund.amountError?.let { stringResource(it.message) },
        hint = stringResource(R.string.amount_in_token, refund.tokenSymbol),
        enabled = editable,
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
                error = recipient.error?.let { stringResource(it.message) },
                enabled = editable,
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
