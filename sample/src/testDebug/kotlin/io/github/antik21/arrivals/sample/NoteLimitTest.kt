package io.github.antik21.arrivals.sample

import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.logic.NOTE_LENGTH
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestActions
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestScreen
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

// A regional indicator pair and a family: each is one character to a person and several units to the field.
private const val FLAG = "\uD83C\uDDE9\uD83C\uDDEA"
private const val FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"

/** An edit that would exceed the limit does nothing, so that no text is ever cut. */
@RunWith(RobolectricTestRunner::class)
class NoteLimitTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(NewRequestUi("USDC"))
    private lateinit var view: View

    private fun show() {
        compose.setContent {
            view = LocalView.current
            val actions = NewRequestActions({}, { state = state.copy(note = it) }, {}, {}, {}, {})
            ArrivalsTheme { NewRequestScreen(state, actions) }
        }
    }

    private fun shown() =
        compose
            .onNodeWithTag(TestTags.NOTE_INPUT)
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text

    private fun type(text: String) {
        compose.onNodeWithTag(TestTags.NOTE_INPUT).performTextInput(text)
        compose.waitForIdle()
    }

    private fun cursorAt(position: Int) =
        compose.onNodeWithTag(TestTags.NOTE_INPUT).performTextInputSelection(TextRange(position))

    @Test
    fun aPasteThatDoesNotFitChangesNothing() {
        show()
        val written = "a".repeat(NOTE_LENGTH - FLAG.length - FAMILY.length) + FAMILY + FLAG
        type(written)

        for (position in listOf(0, written.length - FLAG.length, written.length)) {
            cursorAt(position)
            type(FLAG)
            assertEquals(written, shown())
        }
        assertEquals(written, state.note)
    }

    @Test
    fun theLimitAndHowMuchIsUsedAreOnScreen() {
        show()
        compose.onNodeWithText("Characters used: 0 of $NOTE_LENGTH", useUnmergedTree = true).assertExists()

        type("table 7")

        compose.onNodeWithText("Characters used: 7 of $NOTE_LENGTH", useUnmergedTree = true).assertExists()
    }

    private fun said(text: String) = compose.onNodeWithText(text, substring = true, useUnmergedTree = true)

    @Test
    fun aRefusedPasteSaysWhy() {
        show()

        type("a".repeat(NOTE_LENGTH + 1))

        assertEquals("", shown())
        said("Not added: the length would be 141").assertExists()
        type("ok")
        said("Not added").assertDoesNotExist()
        said("Characters used: 2 of $NOTE_LENGTH").assertExists()
    }

    // One sign to a person, two to the limit: the message and the counter use the same count and say so.
    @Test
    fun emojiAreCountedTheSameInTheCounterAndTheRefusal() {
        show()
        val smiles = "\uD83D\uDE00".repeat(NOTE_LENGTH / 2)
        type(smiles)
        said("Characters used: $NOTE_LENGTH of $NOTE_LENGTH").assertExists()

        type("\uD83D\uDE00")

        assertEquals(smiles, shown())
        said("would be ${NOTE_LENGTH + 2};").assertExists()
        said("An emoji counts as two or more").assertExists()
    }

    // The system restarts the keyboard when an app changes what is being composed, and it connects anew.
    @Test
    fun aKeyboardThatIsComposingGoesOnAfterARefusedEdit() {
        show()
        val written = "a".repeat(NOTE_LENGTH - 3)
        type(written)
        compose.onNodeWithTag(TestTags.NOTE_INPUT).performClick()
        cursorAt(written.length)
        compose.waitForIdle()

        fun connect(): InputConnection = compose.runOnIdle { checkNotNull(view.onCreateInputConnection(EditorInfo())) }

        fun InputConnection.send(edit: InputConnection.() -> Unit) {
            compose.runOnIdle { edit() }
            compose.waitForIdle()
        }
        val keyboard = connect()
        keyboard.send { setComposingText("ko", 1) }
        keyboard.send { setComposingText("kotlin", 1) }
        assertEquals(written + "ko", shown())

        connect().send { commitText("t", 1) }

        assertEquals(written + "kot", shown())
        assertEquals(written + "kot", state.note)
    }
}
