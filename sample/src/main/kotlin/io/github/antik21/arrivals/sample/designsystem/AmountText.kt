package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import io.github.antik21.arrivals.sample.format.unbroken

private const val SYMBOL_SHARE = 3

/** An amount inside a list or a card. [value] arrives formatted. */
@Composable
fun AmountText(
    value: String,
    symbol: String,
    modifier: Modifier = Modifier,
) {
    AmountText("$value $symbol", modifier)
}

/** A figure with its unit, on one line: a long one shrinks instead of parting from the unit. */
@Composable
fun AmountText(
    amount: String,
    modifier: Modifier = Modifier,
) {
    val figure = Arrivals.type.amount
    // Figures stay before the symbol even when the symbol is written right to left.
    BasicText(
        unbroken(amount),
        modifier,
        style = figure.copy(color = MaterialTheme.colorScheme.onSurface, textDirection = TextDirection.Ltr),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(Arrivals.type.caption.fontSize, figure.fontSize),
    )
}

/**
 * The amount a screen is about, on one line with its symbol. The figure shrinks rather than break, and
 * a long symbol wraps within its own share so that it never squeezes the figure out.
 */
@Composable
fun TotalAmount(
    value: String,
    symbol: String,
    modifier: Modifier = Modifier,
) {
    val figure = Arrivals.type.amountLarge
    BoxWithConstraints(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        val symbolShare = maxWidth / SYMBOL_SHARE
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Arrivals.spacing.s, Alignment.CenterHorizontally)) {
            BasicText(
                value,
                Modifier.weight(1f, fill = false).alignByBaseline(),
                style = figure.copy(color = MaterialTheme.colorScheme.onSurface, textDirection = TextDirection.Ltr),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(Arrivals.type.caption.fontSize, figure.fontSize),
            )
            Text(
                symbol,
                Modifier.widthIn(max = symbolShare).alignByBaseline(),
                style = Arrivals.type.title,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
