package io.github.antik21.arrivals.sample.screen

import io.github.antik21.arrivals.sample.logic.AmountProblem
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
