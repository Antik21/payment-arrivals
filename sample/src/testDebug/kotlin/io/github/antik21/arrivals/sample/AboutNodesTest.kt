package io.github.antik21.arrivals.sample

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.ui.about.AboutScreen
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
class AboutNodesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aNodeOfAnotherNetworkIsNamed() {
        compose.setContent { ArrivalsTheme { AboutScreen("1", {}, foreignNodes = listOf("10.0.2.2:8900")) } }

        compose.onNodeWithText("10.0.2.2:8900", substring = true).assertExists()
    }
}
