package io.github.antik21.arrivals.sample

import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class FullBrightnessTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by
        mutableStateOf(
            RequestUi(
                amount = AmountUi("1.00", "USDC"),
                note = null,
                code = PaymentCodeUi("solana:x", AmountUi("1.00", "USDC")),
                status = OrderStatusUi.AwaitingPayment,
                secondsLeft = 60,
                nfc = NfcUi.Ready,
            ),
        )

    private fun brightness(): Float {
        compose.mainClock.advanceTimeBy(FRAMES_MILLIS)
        return compose.activity.window.attributes.screenBrightness
    }

    @Test
    fun theWindowIsBrightOnlyWhileACodeIsShownInFront() {
        // The status emblem animates without end, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ArrivalsTheme { RequestScreen(state, RequestActions({}, {}, {}, {}, {}, {})) }
        }

        assertEquals(LayoutParams.BRIGHTNESS_OVERRIDE_FULL, brightness())
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assertEquals(LayoutParams.BRIGHTNESS_OVERRIDE_NONE, brightness())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertEquals(LayoutParams.BRIGHTNESS_OVERRIDE_FULL, brightness())
        state = state.copy(status = OrderStatusUi.Paid(finalized = false))
        assertEquals(LayoutParams.BRIGHTNESS_OVERRIDE_NONE, brightness())
    }
}

private const val FRAMES_MILLIS = 500L
