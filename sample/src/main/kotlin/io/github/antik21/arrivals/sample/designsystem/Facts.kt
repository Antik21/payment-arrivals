package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.format.groupedKey

/** Facts that belong together, under one heading, on their own tone. */
@Composable
fun FactGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.s)) {
        SectionTitle(title)
        Sheet(content = content)
    }
}

/** A long key, shown by its ends. The copy button hands out [shortened]'s full value through [onCopy]. */
@Composable
fun KeyFact(
    label: String,
    shortened: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var copied by remember(shortened) { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            CaptionText(if (copied) stringResource(R.string.copied, label) else label)
            Text(shortened, style = Arrivals.type.mono, color = MaterialTheme.colorScheme.onSurface)
        }
        IconButton(
            onClick = {
                copied = true
                onCopy()
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(Arrivals.sizes.touchTarget),
        ) {
            Icon(
                painterResource(R.drawable.ic_copy),
                stringResource(R.string.action_copy, label),
                Modifier.size(Arrivals.sizes.icon.scaledWithText()),
            )
        }
    }
}

/** An address about to receive money: all of it, large enough to check group by group. */
@Composable
fun AddressBlock(
    label: String,
    address: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        CaptionText(label)
        Text(
            groupedKey(address),
            // TalkBack reads the address as it is, not the groups.
            Modifier.semantics { contentDescription = address },
            style = Arrivals.type.address,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
