package io.github.antik21.arrivals.sample

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Half a phone screen, a phone on its side, and each with large text. Native graphics give real glyph
 * widths: without them no line ever wraps.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NarrowWindowTest(
    private val width: Int,
    private val height: Int,
    private val fontScale: Float,
) {
    @get:Rule(order = 0)
    val window =
        object : ExternalResource() {
            override fun before() {
                RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-420dpi")
                RuntimeEnvironment.setFontScale(fontScale)
            }
        }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(requestByStatus.getValue("waiting"))

    private fun nodes(matcher: SemanticsMatcher) =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    private fun brokenWords(): List<String> =
        nodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)).flatMap { node ->
            val layout = layoutOf(node)
            val text = layout.layoutInput.text.text
            (1 until layout.lineCount)
                .map { layout.getLineStart(it) }
                .filter { it in 1 until text.length }
                .filter { text[it - 1] == '\u00A0' || !(text[it - 1].isWhitespace() || text[it - 1] in "-/") }
                .map { text.substring(0, it) + "|" + text.substring(it) }
        }

    @Test
    fun noWordBreaksAndTheStatusComesFirstWithAWholeCode() {
        // The status emblem animates without end, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent { ArrivalsTheme { RequestScreen(state, RequestActions({}, {}, {}, {}, {}, {})) } }
        val problems = mutableListOf<String>()

        requestByStatus.forEach { (name, next) ->
            state = next
            compose.mainClock.advanceTimeBy(FRAMES_MILLIS)

            problems += brokenWords().map { "$name: broken $it" }
            val root = nodes(SemanticsMatcher("root") { it.isRoot }).single()
            val banner = nodes(SemanticsMatcher("banner") { BANNER in it.texts() }).single()
            val title = nodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).first()
            val code = nodes(hasTag(TestTags.QR))
            code.singleOrNull()?.let { qr ->
                val room = root.size.height - banner.boundsInRoot.bottom
                if (qr.size.height > room) problems += "$name: code ${qr.size.height} px in $room px"
                val beside = title.positionInRoot.x + title.size.width <= qr.positionInRoot.x
                val above = title.positionInRoot.y < qr.positionInRoot.y
                val portraitLargeText = fontScale > 1.3f && height >= TALL
                if (!beside && !above && !portraitLargeText) problems += "$name: the code is before the status"
            }
            // Seen without scrolling, unless large text or a 300 dp window leaves no room for it.
            val mustShow = fontScale == 1f || (fontScale <= 1.3f && height > LOWEST)
            if (mustShow && title.boundsInRoot.height < title.size.height) {
                problems += "$name: the status title is cut off"
            }
        }

        assertEquals(emptyList(), problems)
    }

    private fun hasTag(tag: String) = SemanticsMatcher(tag) { it.config.getOrNull(SemanticsProperties.TestTag) == tag }

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    companion object {
        private const val FRAMES_MILLIS = 500L
        private const val BANNER = "Devnet, test tokens only"
        private const val TALL = 600
        private const val LOWEST = 300

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}x{1} font {2}")
        fun windows(): List<Array<Any>> =
            listOf(
                320 to 300,
                320 to 500,
                360 to 400,
                411 to 365,
                420 to 300,
                420 to 500,
                640 to 360,
                914 to 411,
            ).flatMap { (width, height) -> listOf(1f, 1.3f, 2f).map { arrayOf<Any>(width, height, it) } }
    }
}
