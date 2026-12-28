package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.format.decimalText
import kotlinx.coroutines.flow.drop

private const val SYMBOL_SHARE = 3
private const val SHRINK_STEP = 0.9f

/**
 * The amount as the hero of a form, with its token beside it. [errors] lists every message [error] can be:
 * room for the longest is always taken, so a refused amount moves nothing below.
 *
 * The field owns its text while it is typed in; of the later changes to [value] it takes only clearing.
 */
@Composable
fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    symbol: String,
    error: String?,
    errors: List<String>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hint: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val state = rememberTextFieldState(decimalText(value))
    val report by rememberUpdatedState(onValueChange)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { report(it) } }
    LaunchedEffect(value) { if (value.isEmpty()) state.clearText() }
    val shown = state.text.toString()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.s)) {
        BoxWithConstraints {
            // A long symbol goes under the figure, which then has the whole width.
            val measured =
                rememberTextMeasurer()
                    .measure(symbol, Arrivals.type.title)
                    .size.width
            val below = measured > constraints.maxWidth / SYMBOL_SHARE
            val gap = with(LocalDensity.current) { Arrivals.spacing.s.roundToPx() }
            val figure = fittingFigure(shown, constraints.maxWidth - if (below) 0 else measured + gap)
            BasicTextField(
                state = state,
                inputTransformation = DecimalPoint,
                modifier = modifier.fillMaxWidth().semantics { if (error != null) error(error) },
                enabled = enabled,
                textStyle = figure.copy(color = colors.onSurface),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(colors.primary),
                // Label and symbol sit inside the field, so that TalkBack reads them with it.
                decorator = { input ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, style = Arrivals.type.label, color = colors.onSurfaceVariant)
                        val number =
                            @Composable { place: Modifier ->
                                Box(place.width(IntrinsicSize.Min), contentAlignment = Alignment.Center) {
                                    if (shown.isEmpty()) Text("0", style = figure, color = colors.onSurfaceVariant)
                                    input()
                                }
                            }
                        val token =
                            @Composable { place: Modifier ->
                                Text(
                                    symbol,
                                    place,
                                    style = Arrivals.type.title,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        val row = Modifier.fillMaxWidth().heightIn(min = Arrivals.sizes.touchTarget)
                        if (below) {
                            Column(row, horizontalAlignment = Alignment.CenterHorizontally) {
                                number(Modifier)
                                token(Modifier.fillMaxWidth())
                            }
                        } else {
                            val spacing = Arrivals.spacing.s
                            Row(row, Arrangement.spacedBy(spacing, Alignment.CenterHorizontally)) {
                                number(Modifier.weight(1f, fill = false).alignByBaseline())
                                token(Modifier.alignByBaseline())
                            }
                        }
                        HorizontalDivider(
                            thickness = Arrivals.sizes.stroke * 2,
                            color = if (error != null) colors.error else colors.outline,
                        )
                    }
                },
            )
        }
        Box {
            val hidden = Modifier.alpha(0f).clearAndSetSemantics {}
            errors.forEach { ErrorLine(it, hidden) }
            hint?.let { HintLine(it, if (error == null) Modifier else hidden) }
            if (error != null) ErrorLine(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

/**
 * The largest figure at which [value] is seen whole beside its symbol: a text field scrolls instead of
 * shrinking, which would hide part of the amount.
 */
@Composable
private fun fittingFigure(
    value: String,
    width: Int,
): TextStyle {
    val large = Arrivals.type.amountLarge.copy(textAlign = TextAlign.Center, textDirection = TextDirection.Ltr)
    val measurer = rememberTextMeasurer()
    // Room for the cursor after the last digit.
    val room = (width - with(LocalDensity.current) { Arrivals.spacing.s.roundToPx() }).coerceAtLeast(0)
    var figure = large
    // Measured again at every step: large fonts do not scale in proportion to their size.
    // No floor: a small figure can still be read, a cut one asks for another amount.
    while (measurer.measure(value, figure, maxLines = 1).size.width > room && figure.fontSize.value > 1f) {
        figure = figure.copy(fontSize = figure.fontSize * SHRINK_STEP, lineHeight = TextUnit.Unspecified)
    }
    return figure
}

/** One rule with the other amount fields: commas become points and digits of any script 0-9 as they are typed. */
private val DecimalPoint =
    InputTransformation {
        for (index in 0 until length) {
            val typed = charAt(index).toString()
            val plain = decimalText(typed)
            if (plain != typed) replace(index, index + 1, plain)
        }
    }

/** What the field accepts, where an error would stand. */
@Composable
private fun HintLine(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.fillMaxWidth(),
        style = Arrivals.type.body,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ErrorLine(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s, Alignment.CenterHorizontally),
    ) {
        Icon(
            painterResource(R.drawable.ic_issue),
            null,
            Modifier.size(Arrivals.sizes.iconSmall.scaledWithText()),
            MaterialTheme.colorScheme.error,
        )
        Text(text, style = Arrivals.type.body, color = MaterialTheme.colorScheme.error)
    }
}
