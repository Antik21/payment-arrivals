package io.github.antik21.arrivals.sample

import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import io.github.antik21.arrivals.sample.designsystem.AmountField
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.designsystem.InputKind
import io.github.antik21.arrivals.sample.designsystem.TextInput
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FIELD = "field"

/** A busy phone brings the state back late, when more has been typed. The field must not take it for news. */
@RunWith(RobolectricTestRunner::class)
class FieldTextTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf("")
    private val reported = ArrayDeque<String>()
    private var latest = ""
    private lateinit var view: View

    private fun report(text: String) {
        reported += text
        latest = text
    }

    private fun show(field: @Composable () -> Unit) {
        compose.setContent {
            view = LocalView.current
            ArrivalsTheme { field() }
        }
    }

    private fun textInput(kind: InputKind) =
        show { TextInput(state, ::report, "Field", Modifier.testTag(FIELD), kind = kind) }

    // The oldest report reaches the screen only now.
    private fun deliverOne() {
        compose.runOnIdle { state = reported.removeFirst() }
        compose.waitForIdle()
    }

    private fun type(text: String) {
        compose.onNodeWithTag(FIELD).performTextInput(text)
        compose.waitForIdle()
    }

    private fun shown() =
        compose
            .onNodeWithTag(FIELD)
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text

    @Test
    fun lateStateLosesNothingThatWasTyped() {
        textInput(InputKind.Text)
        type("a")
        type("b")
        deliverOne()
        type("c")
        while (reported.isNotEmpty()) deliverOne()

        assertEquals("abc", shown())
        assertEquals("abc", latest)
    }

    @Test
    fun theKeyboardTypingFasterThanTheStateLosesNothing() {
        textInput(InputKind.Key)
        compose.onNodeWithTag(FIELD).performClick()
        compose.waitForIdle()
        val keyboard: InputConnection =
            compose.runOnIdle { checkNotNull(view.onCreateInputConnection(EditorInfo())) { "no input connection" } }

        fun commit(text: String) {
            compose.runOnIdle { keyboard.commitText(text, 1) }
            compose.waitForIdle()
        }
        commit("4")
        commit("N")
        deliverOne()
        commit("d")
        while (reported.isNotEmpty()) deliverOne()

        assertEquals("4Nd", shown())
        assertEquals("4Nd", latest)
    }

    @Test
    fun aPastedAddressLosesItsSpacesAndLineBreaksOnly() {
        textInput(InputKind.Key)
        type(" 7xKX\ntg2C\tW87d \n")
        while (reported.isNotEmpty()) deliverOne()

        assertEquals("7xKXtg2CW87d", shown())
        assertEquals("7xKXtg2CW87d", latest)
    }

    @Test
    fun theCursorStaysWhereThePersonEdits() {
        textInput(InputKind.Key)
        type("abef")
        compose.onNodeWithTag(FIELD).performTextInputSelection(TextRange(2))
        type("c")
        deliverOne()
        type("d")
        while (reported.isNotEmpty()) deliverOne()

        assertEquals("abcdef", shown())
    }

    @Test
    fun anAmountClearedAndTypedAgainSurvivesTheLateEmptyState() {
        show { AmountField(state, ::report, "Amount", "USDC", null, emptyList(), Modifier.testTag(FIELD)) }
        type("1")
        deliverOne()
        compose.onNodeWithTag(FIELD).performTextClearance()
        compose.waitForIdle()
        type("2")
        while (reported.isNotEmpty()) deliverOne()

        assertEquals("2", shown())
        assertEquals("2", latest)
    }

    @Test
    fun aTextTheAppSetsReplacesWhatWasTyped() {
        var revision by mutableStateOf(0)
        show { TextInput(state, ::report, "Field", Modifier.testTag(FIELD), revision = revision) }
        type("typed")

        compose.runOnIdle {
            state = ""
            revision++
        }
        compose.waitForIdle()
        assertEquals("", shown())

        compose.runOnIdle {
            state = "prefilled"
            revision++
        }
        compose.waitForIdle()
        assertEquals("prefilled", shown())
    }

    // After a rotation the first value can be a step behind the model's.
    @Test
    fun aFieldNobodyTypedInFollowsTheModel() {
        state = "ab"
        textInput(InputKind.Text)

        compose.runOnIdle { state = "abc" }
        compose.waitForIdle()

        assertEquals("abc", shown())
        assertEquals("", latest)
    }

    @Test
    fun aFieldBuiltAgainShowsTheModelsText() {
        var shownField by mutableStateOf(true)
        show { if (shownField) TextInput(state, ::report, "Field", Modifier.testTag(FIELD)) }
        type("kept")
        while (reported.isNotEmpty()) deliverOne()

        compose.runOnIdle { shownField = false }
        compose.waitForIdle()
        compose.runOnIdle { shownField = true }
        compose.waitForIdle()

        assertEquals("kept", shown())
    }

    @Test
    fun theReportIsMadeBeforeTheNextPress() {
        textInput(InputKind.Key)

        // No frame and no waiting in between: what is pressed next reads the model.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(FIELD).performTextInput("7xKX")

        assertEquals("7xKX", latest)
    }

    @Test
    fun theGoKeyIsOfferedAndCarriesTheTypedText() {
        var pressedWith: String? = null
        show {
            TextInput(state, ::report, "Field", Modifier.testTag(FIELD), InputKind.Key, onGo = { pressedWith = latest })
        }
        compose.onNodeWithTag(FIELD).performClick()
        compose.waitForIdle()
        val info = EditorInfo()
        compose.runOnIdle { view.onCreateInputConnection(info) }

        assertEquals(EditorInfo.IME_ACTION_GO, info.imeOptions and EditorInfo.IME_MASK_ACTION)
        assertEquals(0, info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        compose.onNodeWithTag(FIELD).performTextInput("4Nd")
        compose.onNodeWithTag(FIELD).performImeAction()
        assertEquals("4Nd", pressedWith)
    }
}
