package io.github.antik21.arrivals.sample.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.ScrollingContent
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.Sheet
import io.github.antik21.arrivals.sample.model.TestTags

@Composable
fun AboutScreen(
    version: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    foreignNodes: List<String> = emptyList(),
) {
    ScreenFrame(stringResource(R.string.about_title), modifier.testTag(TestTags.ABOUT_SCREEN), onBack) {
        ScrollingContent {
            BodyText(stringResource(R.string.about_what))
            foreignNodes.forEach { BodyText(stringResource(R.string.about_foreign_node, it)) }
            Section(R.string.about_devnet_title, R.string.about_devnet, R.string.not_fiscal)
            Section(R.string.about_stored_title, R.string.about_stored, R.string.about_keys, R.string.about_network)
            Section(R.string.about_licences_title, R.string.about_licence_own, R.string.about_licence_others)
            CaptionText(stringResource(R.string.about_version, version))
        }
    }
}

@Composable
private fun Section(
    title: Int,
    vararg paragraphs: Int,
) {
    Sheet {
        SectionTitle(stringResource(title))
        paragraphs.forEach { BodyText(stringResource(it)) }
    }
}
