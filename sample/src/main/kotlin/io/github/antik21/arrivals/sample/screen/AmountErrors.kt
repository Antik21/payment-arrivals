package io.github.antik21.arrivals.sample.screen

import io.github.antik21.arrivals.rpc.AddressKind
import io.github.antik21.arrivals.sample.logic.AmountProblem
import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.AmountError

internal fun AmountProblem.toUi(): AmountError =
    when (this) {
        AmountProblem.NotANumber -> AmountError.NotANumber
        AmountProblem.Separators -> AmountError.Separators
        AmountProblem.Ambiguous -> AmountError.Ambiguous
        AmountProblem.Zero -> AmountError.Zero
        AmountProblem.TooManyDecimals -> AmountError.TooManyDecimals
        AmountProblem.TooLarge -> AmountError.TooLarge
    }

/** Why [this] cannot receive; null for a wallet. */
internal fun AddressKind.toUi(): AddressError? =
    when (this) {
        AddressKind.Wallet -> null
        AddressKind.TokenAccount -> AddressError.TokenAccount
        AddressKind.Mint -> AddressError.Mint
        AddressKind.Program -> AddressError.Program
        AddressKind.Other -> AddressError.NotWallet
    }
