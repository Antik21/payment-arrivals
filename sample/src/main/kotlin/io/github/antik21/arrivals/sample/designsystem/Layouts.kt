package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints

/**
 * A screen that shows something to another person, [shown], between its [head] and its [actions], with the
 * [primary] action fixed at the bottom. On its side the shown thing takes the full height and the rest,
 * the primary action too, stays beside it, if both columns are wide enough for whole words. A short window has
 * no room for a fixed bar: there the action scrolls, right after the head.
 */
@Composable
fun PresentingLayout(
    head: @Composable ColumnScope.() -> Unit,
    shown: (@Composable ColumnScope.() -> Unit)?,
    actions: @Composable ColumnScope.() -> Unit,
    primary: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val short = maxHeight < Arrivals.sizes.heroWindow
        val fixed = primary.takeUnless { short }
        val scrolled = primary.takeIf { short }
        val inset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        // A code that does not fit the height cannot be scanned, however it is scrolled.
        val room = maxHeight - inset - Arrivals.spacing.m * 2
        // Large text wraps between words, so a column needs to grow by only half as much as the text does.
        val column = Arrivals.sizes.column * ((1f + LocalDensity.current.fontScale.coerceAtLeast(1f)) / 2)
        CompositionLocalProvider(LocalCodeLimit provides room.coerceAtLeast(Arrivals.sizes.qrMin)) {
            if (shown != null && maxWidth > maxHeight && maxWidth / 2 >= column) {
                Row(horizontalArrangement = Arrangement.Center) {
                    WithPrimary(fixed, Modifier.weight(1f)) {
                        ScrollingContent(it, spacing = Arrivals.spacing.m) {
                            head()
                            scrolled?.invoke()
                            actions()
                        }
                    }
                    ScrollingContent(Modifier.weight(1f), spacing = Arrivals.spacing.m, content = shown)
                }
            } else {
                WithPrimary(fixed) {
                    ScrollingContent(it, spacing = Arrivals.spacing.m) {
                        head()
                        scrolled?.invoke()
                        shown?.invoke(this)
                        actions()
                    }
                }
            }
        }
    }
}

/** A form: [content] scrolls, [primary] stays at the bottom and, the frame being padded for it, above the keyboard. */
@Composable
fun FormLayout(
    primary: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    WithPrimary(primary) { ScrollingContent(it, content = content) }
}

@Composable
private fun WithPrimary(
    primary: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The bar below takes the bottom inset, so the content above must not add it again.
        val bar = Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        content(if (primary != null) Modifier.weight(1f).then(bar) else Modifier.weight(1f))
        if (primary != null) {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(
                    Modifier
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .padding(horizontal = Arrivals.spacing.l, vertical = Arrivals.spacing.m),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.widthIn(max = Arrivals.sizes.contentMax)) { primary() }
                }
            }
        }
    }
}

/** The main action with its companion: one row where both labels fit in half of it, otherwise stacked. */
@Composable
fun ActionPair(
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
) {
    val between = Arrivals.spacing.m
    val under = Arrivals.spacing.s
    Layout(contents = listOf({ primary(Modifier) }, { secondary(Modifier) })) { (first, second), constraints ->
        val both = listOf(first.single(), second.single())
        val gap = between.roundToPx()
        val half = ((constraints.maxWidth - gap) / 2).coerceAtLeast(0)
        val inRow = both.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }
        val width = if (inRow) half else constraints.maxWidth
        val placed = both.map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        val height =
            if (inRow) placed.maxOf { it.height } else placed.sumOf { it.height } + under.roundToPx()
        layout(constraints.maxWidth, height) {
            if (inRow) {
                placed.forEachIndexed { index, button ->
                    button.placeRelative(index * (half + gap), (height - button.height) / 2)
                }
            } else {
                placed[0].placeRelative(0, 0)
                placed[1].placeRelative(0, height - placed[1].height)
            }
        }
    }
}

/** A long list of records, each built from [ListRow]. A record with a [header] opens a new group under it. */
@Composable
fun <T> RecordList(
    records: List<T>,
    key: (T) -> Any,
    header: (index: Int) -> String?,
    row: @Composable (T) -> Unit,
) {
    LazyColumn(
        Modifier.widthIn(max = Arrivals.sizes.contentMax).fillMaxSize(),
        contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues(),
    ) {
        records.forEachIndexed { index, record ->
            header(index)?.let { title ->
                item(key = "header $index") {
                    SectionTitle(
                        title,
                        Modifier.padding(
                            start = Arrivals.spacing.l,
                            end = Arrivals.spacing.l,
                            top = Arrivals.spacing.l,
                            bottom = Arrivals.spacing.xs,
                        ),
                    )
                }
            }
            item(key = key(record)) { row(record) }
        }
    }
}

/** A quiet line with an icon about another way to do what the screen does. */
@Composable
fun Hint(
    @DrawableRes icon: Int,
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = Arrivals.sizes.touchTarget),
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size(Arrivals.sizes.icon.scaledWithText()),
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text, style = Arrivals.type.body, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
