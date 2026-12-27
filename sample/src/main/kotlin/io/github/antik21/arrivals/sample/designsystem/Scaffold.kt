package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.model.TestTags

/** Every screen is built on this, which is what keeps the devnet banner permanent. */
@Composable
fun ScreenFrame(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    body: @Composable () -> Unit,
) {
    Column(
        modifier
            .semantics { testTagsAsResourceId = true }
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .imePadding(),
    ) {
        TopBar(title, onBack, actions)
        DevnetBanner()
        Box(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) { body() }
    }
}

/** A centred, scrolling column that stays clear of the navigation bar. */
@Composable
fun ScrollingContent(
    modifier: Modifier = Modifier,
    maxWidth: Dp = Arrivals.sizes.contentMax,
    spacing: Dp = Arrivals.spacing.l,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .verticalScroll(rememberScrollState())
            .widthIn(max = maxWidth)
            .fillMaxWidth()
            .padding(horizontal = Arrivals.spacing.l, vertical = spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
private fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Arrivals.sizes.touchTarget)
            .padding(horizontal = Arrivals.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack !=
            null
        ) {
            TopBarAction(
                R.drawable.ic_back,
                stringResource(R.string.action_back),
                onBack,
                Modifier.testTag(TestTags.BACK),
            )
        }
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = Arrivals.spacing.m).semantics { heading() },
            style = Arrivals.type.title,
            color = MaterialTheme.colorScheme.onSurface,
        )
        actions()
    }
}

@Composable
fun TopBarAction(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier.size(Arrivals.sizes.touchTarget)) {
        Icon(
            painterResource(icon),
            contentDescription = description,
            modifier = Modifier.size(Arrivals.sizes.icon.scaledWithText()),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun DevnetBanner() {
    Row(
        Modifier
            .testTag(TestTags.DEVNET_BANNER)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = Arrivals.spacing.l, vertical = Arrivals.spacing.xs)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_info),
            null,
            Modifier.size(Arrivals.sizes.iconSmall.scaledWithText()),
            tint = MaterialTheme.colorScheme.tertiary,
        )
        Text(
            stringResource(R.string.devnet_banner),
            style = Arrivals.type.label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
