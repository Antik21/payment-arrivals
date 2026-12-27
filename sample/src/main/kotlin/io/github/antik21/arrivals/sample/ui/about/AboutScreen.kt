package io.github.antik21.arrivals.sample.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.ScreenPreviews
import io.github.antik21.arrivals.sample.designsystem.ScrollingContent
import io.github.antik21.arrivals.sample.model.TestTags

@Composable
fun AboutScreen(
    version: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenFrame(stringResource(R.string.about_title), modifier.testTag(TestTags.ABOUT_SCREEN), onBack) {
        ScrollingContent {
            BodyText(stringResource(R.string.about_what))
            BodyText(stringResource(R.string.about_devnet))
            BodyText(stringResource(R.string.about_keys))
            BodyText(stringResource(R.string.not_fiscal))
            CaptionText(stringResource(R.string.about_version, version))
        }
    }
}

@ScreenPreviews
@Composable
private fun AboutPreview() {
    ArrivalsTheme { AboutScreen("0.1.0", {}) }
}
