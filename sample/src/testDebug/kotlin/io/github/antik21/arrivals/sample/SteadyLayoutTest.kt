package io.github.antik21.arrivals.sample

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.TaskSheetBody
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.details.RefundButtons
import io.github.antik21.arrivals.sample.ui.details.RefundContent
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h900dp")
class SteadyLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private fun top(tag: String) =
        compose.run {
            mainClock.advanceTimeBy(FRAMES_MILLIS)
            onNodeWithTag(tag).getBoundsInRoot().top
        }

    @Test
    fun theCodeDoesNotMoveWhenACheckFails() {
        var state by mutableStateOf(
            RequestUi(
                amount = AmountUi("1.00", "USDC"),
                note = null,
                code = PaymentCodeUi("solana:x", AmountUi("1.00", "USDC")),
                status = OrderStatusUi.AwaitingPayment,
                secondsLeft = 60,
                nfc = NfcUi.Ready,
            ),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent { ArrivalsTheme { RequestScreen(state, RequestActions({}, {}, {}, {}, {}, {})) } }
        val before = top(TestTags.QR)

        state = state.copy(check = CheckUi.Retrying)

        assertEquals(before, top(TestTags.QR))
    }

    @Test
    @Config(qualifiers = "w400dp-h900dp", fontScale = 2f)
    fun theCodeDoesNotMoveWhenACheckFailsWithLargeText() {
        var state by mutableStateOf(
            RequestUi(
                amount = AmountUi("1.00", "USDC"),
                note = null,
                code = PaymentCodeUi("solana:x", AmountUi("1.00", "USDC")),
                status = OrderStatusUi.AwaitingPayment,
                secondsLeft = 60,
                nfc = NfcUi.Ready,
            ),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent { ArrivalsTheme { RequestScreen(state, RequestActions({}, {}, {}, {}, {}, {})) } }
        val before = top(TestTags.QR)

        state = state.copy(check = CheckUi.Retrying)

        assertEquals(before, top(TestTags.QR))
    }

    @Test
    fun theSignButtonDoesNotMoveWhileTheAmountIsTyped() {
        val plain = RefundUi("sig", "1", "USDC", RefundRecipientUi.Known("to"), available = "2.00 USDC")
        var refund by mutableStateOf(plain)
        val actions = RefundActions({}, {}, {}, {}, {})
        compose.setContent {
            ArrivalsTheme {
                // At the bottom of the window, as the sheet stands.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    TaskSheetBody(footer = { RefundButtons(refund, actions) }) { RefundContent(refund, {}, actions) }
                }
            }
        }
        val before = top(TestTags.REFUND_SIGN)

        refund = plain.copy(amount = "3", amountError = AmountError.TooLarge)
        assertEquals(before, top(TestTags.REFUND_SIGN))
        refund = plain.copy(beyond = BeyondUi.MoreThanExcess)
        assertEquals(before, top(TestTags.REFUND_SIGN))
    }
}

private const val FRAMES_MILLIS = 500L
