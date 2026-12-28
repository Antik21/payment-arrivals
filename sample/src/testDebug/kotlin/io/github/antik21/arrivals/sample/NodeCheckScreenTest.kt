package io.github.antik21.arrivals.sample

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestScreen
import io.github.antik21.arrivals.sample.ui.setup.SetupScreen
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h900dp")
class NodeCheckScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun details(canShowCode: Boolean) =
        compose.setContent {
            ArrivalsTheme {
                OrderDetailsScreen(
                    OrderDetailsState.Content(waitingOrder.copy(canShowCode = canShowCode)),
                    noDetailsActions,
                )
            }
        }

    @Test
    fun anOrderThatTakesAPaymentOffersItsCode() {
        details(canShowCode = true)

        compose.onNodeWithTag(TestTags.DETAILS_SHOW_CODE).assertExists()
    }

    @Test
    fun aClosedOrderOffersNoCode() {
        details(canShowCode = false)

        compose.onNodeWithTag(TestTags.DETAILS_SHOW_CODE).assertDoesNotExist()
    }

    @Test
    fun aRefusedAddressIsNamed() {
        compose.setContent { ArrivalsTheme { SetupScreen(refusedAddress, noSetupActions) } }

        compose.onNodeWithText("This is a token account", substring = true).assertExists()
    }

    @Test
    fun aCheckInProgressSaysSoAndTakesNoSecondTap() {
        compose.mainClock.autoAdvance = false
        compose.setContent { ArrivalsTheme { SetupScreen(checkingAddress, noSetupActions) } }

        compose.onNodeWithText("Checking the address").assertExists()
        compose.onNodeWithTag(TestTags.USE_ADDRESS).assertIsNotEnabled()
    }

    @Test
    fun aClockWarningTurnsTheButtonIntoCreateAnyway() {
        compose.setContent { ArrivalsTheme { NewRequestScreen(clockWarning(ready = true), noRequestActions) } }

        compose.onNodeWithTag(TestTags.REQUEST_BLOCKED).assertExists()
        compose.onNodeWithTag(TestTags.CREATE).assertIsEnabled().assertTextContains("Create anyway: 12.50 USDC")
    }

    @Test
    fun aWarningJustShownTakesNoTap() {
        compose.setContent { ArrivalsTheme { NewRequestScreen(clockWarning(ready = false), noRequestActions) } }

        compose.onNodeWithTag(TestTags.CREATE).assertIsNotEnabled()
    }
}
