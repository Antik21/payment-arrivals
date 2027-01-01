package io.github.antik21.arrivals.sample.model

import androidx.annotation.StringRes
import io.github.antik21.arrivals.refund.RefundException.Reason
import io.github.antik21.arrivals.sample.R

// A later release of the library may add reasons, hence the `else` the compiler does not ask for yet.
@Suppress("REDUNDANT_ELSE_IN_WHEN")
@StringRes
fun Reason.text(): Int =
    when (this) {
        Reason.PayerUnknown -> R.string.refusal_payer_unknown
        Reason.SenderItself -> R.string.refusal_sender
        Reason.TokenMint -> R.string.refusal_mint
        Reason.OrderReference -> R.string.refusal_reference
        Reason.KnownProgram -> R.string.refusal_program
        Reason.OffCurve -> R.string.refusal_off_curve
        Reason.TokenAccount -> R.string.refusal_token_account
        Reason.ProgramAccount -> R.string.refusal_program_account
        Reason.AccountWithData -> R.string.refusal_account_data
        Reason.OtherRecipient -> R.string.refusal_other_recipient
        Reason.OtherAsset -> R.string.refusal_other_asset
        Reason.NotFinalized -> R.string.refusal_not_final
        Reason.MoreThanLeft -> R.string.refusal_more_than_left
        else -> R.string.refusal_other
    }
