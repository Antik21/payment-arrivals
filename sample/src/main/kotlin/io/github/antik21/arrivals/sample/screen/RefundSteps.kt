package io.github.antik21.arrivals.sample.screen

import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.SendFailure
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.model.RefundProblem
import io.github.antik21.arrivals.sample.model.RefundStepUi

/** What the form says after an attempt. [RefundAttempt.AddressRequired] and `Outdated` change the form itself. */
internal fun RefundAttempt.step(): RefundStepUi =
    when (this) {
        is RefundAttempt.Sent -> {
            RefundStepUi.Sent(signature)
        }

        is RefundAttempt.NotAccepted -> {
            open(why.refundProblem())
        }

        is RefundAttempt.NotSaved -> {
            if (signed) open(RefundProblem.SignedNotSaved) else retry(RefundProblem.NotSaved)
        }

        RefundAttempt.AlreadyOpen -> {
            open(RefundProblem.Open)
        }

        RefundAttempt.Busy -> {
            retry(RefundProblem.Busy)
        }

        RefundAttempt.ChangedByWallet -> {
            open(RefundProblem.Changed)
        }

        is RefundAttempt.Unanswered -> {
            open(
                if (problem == WalletProblem.Timeout) {
                    RefundProblem.UnansweredTimeout
                } else {
                    RefundProblem.Unanswered
                },
            )
        }

        is RefundAttempt.Refused -> {
            retry(problem.refundProblem())
        }

        RefundAttempt.NotFinalYet -> {
            retry(RefundProblem.NotFinal)
        }

        RefundAttempt.Unchecked -> {
            retry(RefundProblem.Unchecked)
        }

        RefundAttempt.NodeUnavailable -> {
            retry(RefundProblem.NodeUnavailable)
        }

        is RefundAttempt.NotRefundable -> {
            RefundStepUi.Problem(RefundProblem.NotRefundable, canRetry = true, reason)
        }

        is RefundAttempt.AddressRequired, RefundAttempt.Outdated, RefundAttempt.Damaged -> {
            RefundStepUi.Editing
        }
    }

private fun SendFailure.refundProblem(): RefundProblem =
    when (this) {
        SendFailure.Unconfirmed -> RefundProblem.Unconfirmed
        SendFailure.NoSolForFee -> RefundProblem.NotAcceptedNoSol
        SendFailure.NotEnoughTokens -> RefundProblem.NotAcceptedNoTokens
        SendFailure.Refused -> RefundProblem.NotAccepted
    }

private fun open(problem: RefundProblem) = RefundStepUi.Problem(problem, canRetry = false)

private fun retry(problem: RefundProblem) = RefundStepUi.Problem(problem, canRetry = true)

private fun WalletProblem.refundProblem(): RefundProblem =
    when (this) {
        WalletProblem.NoWallet -> RefundProblem.NoWallet
        WalletProblem.Refused -> RefundProblem.Refused
        WalletProblem.Timeout -> RefundProblem.Timeout
        WalletProblem.WrongAccount -> RefundProblem.WrongAccount
        WalletProblem.Failed -> RefundProblem.WalletFailed
    }
