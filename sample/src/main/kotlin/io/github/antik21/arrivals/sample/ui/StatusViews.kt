package io.github.antik21.arrivals.sample.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.Arrival
import io.github.antik21.arrivals.sample.designsystem.Stage
import io.github.antik21.arrivals.sample.designsystem.StageProgress
import io.github.antik21.arrivals.sample.designsystem.StageRemark
import io.github.antik21.arrivals.sample.designsystem.StatusBadge
import io.github.antik21.arrivals.sample.designsystem.StatusStage
import io.github.antik21.arrivals.sample.designsystem.Tone
import io.github.antik21.arrivals.sample.format.unbroken
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.isWaiting
import io.github.antik21.arrivals.sample.model.style

@Composable
fun OrderStatusBadge(
    status: OrderStatusUi,
    modifier: Modifier = Modifier,
    check: CheckUi = CheckUi.Current,
) {
    if (stageOf(status, check) == Stage.Checking) {
        StatusBadge(
            stringResource(R.string.status_checking),
            R.drawable.ic_checking,
            Tone.Neutral,
            modifier.testTag(TestTags.CHECKING),
        )
        return
    }
    val style = status.style()
    StatusBadge(stringResource(style.label), style.icon, style.tone, modifier.testTag(TestTags.status(status)))
}

@Composable
fun statusExplanation(status: OrderStatusUi): String =
    if (status is OrderStatusUi.PartiallyPaid) {
        stringResource(
            R.string.status_partial_about,
            unbroken(status.received),
            unbroken(status.missing),
        )
    } else {
        stringResource(status.style().explanation)
    }

/** How the screen stages a status. A first check is not yet "could not check". */
fun stageOf(
    status: OrderStatusUi,
    check: CheckUi,
): Stage =
    when (status) {
        OrderStatusUi.AwaitingPayment -> {
            Stage.Waiting
        }

        is OrderStatusUi.PartiallyPaid -> {
            Stage.PartlyThere
        }

        is OrderStatusUi.Paid -> {
            if (status.finalized) Stage.Arrived else Stage.Settling
        }

        OrderStatusUi.Expired -> {
            Stage.Expired
        }

        OrderStatusUi.Unknown -> {
            if (check == CheckUi.First || check == CheckUi.Rechecking) Stage.Checking else Stage.Unverified
        }
    }

/** The stage, with a sign that nobody has to refresh while the chain may still change the answer. */
@Composable
fun OrderStatusStage(
    status: OrderStatusUi,
    modifier: Modifier = Modifier,
    check: CheckUi = CheckUi.Current,
    hero: Boolean = false,
    arrival: Arrival = Arrival.Done,
    timeLeft: String? = null,
) {
    val stage = stageOf(status, check)
    val checking = stage == Stage.Checking
    val style = status.style()
    val progress =
        StageProgress(
            running = stringResource(R.string.status_updates),
            failed = stringResource(R.string.status_retrying),
            failing = check == CheckUi.Retrying,
            runningModifier = Modifier.testTag(TestTags.AUTO_UPDATE),
            failedModifier = Modifier.testTag(TestTags.CHECK_FAILED),
        )
    StatusStage(
        stage = stage,
        title = stringResource(if (checking) R.string.status_checking else style.label),
        explanation = if (checking) stringResource(R.string.status_checking_about) else statusExplanation(status),
        icon = if (checking) R.drawable.ic_checking else style.icon,
        modifier = modifier,
        titleModifier = Modifier.testTag(if (checking) TestTags.CHECKING else TestTags.status(status)),
        hero = hero,
        arrival = arrival,
        remark = timeLeft?.let { StageRemark(it, Modifier.testTag(TestTags.TIME_LEFT)) },
        progress = progress.takeIf { checking || status.isWaiting() },
    )
}
