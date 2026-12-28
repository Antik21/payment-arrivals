package io.github.antik21.arrivals.sample

import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.screen.DetailsPage
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.details.RefundContent
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestActions
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the screen shows is what is used: after a late key, and when the app itself sets a text. */
@RunWith(RobolectricTestRunner::class)
class LateKeyTest {
    @get:Rule
    val compose = createComposeRule()

    private val harness = RefundHarness()
    private lateinit var view: View

    @After
    fun close() = harness.close()

    private fun show(screen: @Composable () -> Unit) {
        compose.setContent {
            view = LocalView.current
            ArrivalsTheme { screen() }
        }
    }

    // The model also answers from Room's threads, through the main looper.
    private fun await(condition: () -> Boolean) =
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }

    private fun shown(tag: String) =
        compose
            .onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text

    private fun keyboardAt(
        tag: String,
        position: Int,
    ): InputConnection {
        compose.onNodeWithTag(tag).performClick()
        compose.onNodeWithTag(tag).performTextInputSelection(TextRange(position))
        compose.waitForIdle()
        return compose.runOnIdle { checkNotNull(view.onCreateInputConnection(EditorInfo())) }
    }

    @Test
    fun aKeyTypedAsSignIsPressedDoesNotStayInTheField() {
        val wallet = CompletableDeferred<SignResult>()
        harness.answer = { wallet.await() }
        runBlocking { harness.seed() }
        val model = harness.model()
        var refund: RefundUi? = null
        show {
            val page by model.state.collectAsState()
            refund = (page as? DetailsPage.Content)?.order?.refund
            val actions = RefundActions(model::amount, model::address, { model.sign() }, {}, {})
            refund?.let { Column { RefundContent(it, {}, actions) } }
        }
        await { (model.state.value as? DetailsPage.Content) != null }
        compose.runOnIdle { model.startRefund("pay1") }
        await { refund != null }
        compose.runOnIdle { model.amount("2") }
        compose.runOnIdle { model.closeRefund() }
        compose.runOnIdle { model.startRefund("pay1") }
        compose.waitForIdle()
        val keyboard = keyboardAt(TestTags.REFUND_AMOUNT, shown(TestTags.REFUND_AMOUNT).length)
        val signed = shown(TestTags.REFUND_AMOUNT)

        // The press, and a key before the field has been told that it is locked.
        compose.runOnIdle {
            model.sign()
            keyboard.commitText(".5", 1)
        }
        await { harness.walletAsked == 1 }
        wallet.complete(SignResult.NotSigned(WalletProblem.Refused))
        await { refund?.step is RefundStepUi.Problem }
        compose.waitForIdle()

        assertEquals(signed, refund?.amount)
        assertEquals(signed, shown(TestTags.REFUND_AMOUNT))
    }

    @Test
    fun anAddressTheAppEmptiesLeavesTheRefundFieldEmpty() {
        var refund by mutableStateOf(RefundUi("sig", "10", "USDC", RefundRecipientUi.Ask("")))
        show { Column { RefundContent(refund, {}, RefundActions({}, {}, {}, {}, {})) } }
        val keyboard = keyboardAt(TestTags.REFUND_RECIPIENT, 0)
        compose.runOnIdle { keyboard.commitText("Refused", 1) }
        compose.waitForIdle()

        compose.runOnIdle { refund = refund.copy(revision = 1) }
        compose.waitForIdle()

        assertEquals("", shown(TestTags.REFUND_RECIPIENT))
    }

    @Test
    fun aFormTheAppEmptiesLeavesBothFieldsEmpty() {
        var state by mutableStateOf(NewRequestUi("USDC"))
        show { NewRequestScreen(state, NewRequestActions({}, {}, {}, {}, {}, {})) }
        val amount = keyboardAt(TestTags.AMOUNT_INPUT, 0)
        compose.runOnIdle { amount.commitText("5", 1) }
        val note = keyboardAt(TestTags.NOTE_INPUT, 0)
        compose.runOnIdle { note.commitText("table", 1) }
        compose.waitForIdle()

        compose.runOnIdle { state = state.copy(revision = 1) }
        compose.waitForIdle()

        assertEquals("", shown(TestTags.AMOUNT_INPUT))
        assertEquals("", shown(TestTags.NOTE_INPUT))
    }
}
