package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.model.TestTags

@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Message(R.drawable.ic_receipt, title, message, modifier.testTag(TestTags.EMPTY), action)
}

@Composable
fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Message(R.drawable.ic_issue, title, message, modifier.testTag(TestTags.ERROR), action)
}

@Composable
fun LoadingState(
    description: String,
    modifier: Modifier = Modifier,
) {
    ScrollingContent(modifier.testTag(TestTags.LOADING)) {
        CircularProgressIndicator(
            Modifier.align(Alignment.CenterHorizontally).semantics { contentDescription = description },
        )
    }
}

@Composable
private fun Message(
    @DrawableRes icon: Int,
    title: String,
    message: String,
    modifier: Modifier,
    action: @Composable () -> Unit,
) {
    ScrollingContent(modifier) {
        Column(Modifier.align(Alignment.CenterHorizontally), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painterResource(icon),
                null,
                Modifier.size(Arrivals.sizes.iconLarge),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                title,
                style = Arrivals.type.title,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                message,
                style = Arrivals.type.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        action()
    }
}
