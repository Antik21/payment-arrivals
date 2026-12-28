package io.github.antik21.arrivals.sample

import android.net.ConnectivityManager
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.navigation.ArrivalsNavHost
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Show code" through the real navigation, with a node that cannot be reached. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h900dp")
class ShowCodeRouteTest {
    @get:Rule
    val compose = createComposeRule()

    // Each graph stands for a process: what it did not create, it has not checked.
    private fun graph() =
        Graph(
            RuntimeEnvironment.getApplication(),
            Endpoint(Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash), Token.DEVNET_USDC),
        )

    private fun Graph.order() =
        runBlocking {
            settings.receivingAddress = WALLET
            board.create(WALLET, Token.DEVNET_USDC, "12.5", "Table 4")
        }

    private fun SemanticsNodeInteractionsProvider.shown(tag: String) =
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun openTheCodeFromDetails(graph: Graph) {
        compose.setContent { ArrivalsTheme { ArrivalsNavHost(graph) } }
        compose.onNodeWithTag(TestTags.OPEN_HISTORY).performClick()
        compose.waitUntil { compose.onAllNodesWithText("Table 4").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Table 4").performClick()
        compose.waitUntil { compose.shown(TestTags.DETAILS_SHOW_CODE) }
        compose.onNodeWithTag(TestTags.DETAILS_SHOW_CODE).performScrollTo().performClick()
        compose.waitUntil { compose.shown(TestTags.REQUEST_SCREEN) }
        compose.waitForIdle()
    }

    @Test
    fun aReopenedOrderShowsNoCodeBeforeACompleteCheck() {
        graph().order()

        openTheCodeFromDetails(graph())

        compose.onNodeWithTag(TestTags.QR).assertDoesNotExist()
    }

    @Test
    fun onlyTheRequestScreenWaitsForAPaymentAndTheNetworkIsListenedTo() {
        val graph = graph()
        graph.order()

        openTheCodeFromDetails(graph)

        assertTrue(graph.poller.awaited)
        val manager = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        assertEquals(1, shadowOf(manager).networkCallbacks.size)
    }

    // The control: the same way does lead to a code where there is one to offer.
    @Test
    fun anOrderJustCreatedShowsItsCodeAgain() {
        val graph = graph()
        graph.order()

        openTheCodeFromDetails(graph)

        compose.onNodeWithTag(TestTags.QR).assertExists()
    }
}
