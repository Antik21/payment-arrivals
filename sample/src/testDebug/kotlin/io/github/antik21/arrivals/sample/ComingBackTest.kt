package io.github.antik21.arrivals.sample

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.navigation.OfferCode
import io.github.antik21.arrivals.sample.navigation.shownPage
import io.github.antik21.arrivals.sample.screen.RequestPage
import io.github.antik21.arrivals.sample.screen.RequestViewModel
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the screen holds first after the background: an old code is neither drawn nor offered over NFC. */
@RunWith(RobolectricTestRunner::class)
class ComingBackTest {
    @get:Rule
    val compose = createComposeRule()

    private val database = openDatabase("back.db")
    private val clock = TestClock()
    private val board =
        Board(
            orders = RoomOrderStore(database),
            payments = RoomPaymentStore(database),
            refunds = RoomRefundStore(database),
            scan = { ScanReport(emptyList(), emptySet(), emptyList(), true, emptyList()) },
            factory = OrderFactory(clock),
            time = clock,
            uptime = clock,
            newId = { "o1" },
        )

    private val owner =
        object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }

    private fun moveTo(state: Lifecycle.State) = compose.runOnIdle { owner.registry.currentState = state }

    @AfterTest
    fun close() = database.close()

    @Test
    fun anOldCodeIsNeitherDrawnNorPublished() {
        runBlocking {
            board.create(WALLET, Token.DEVNET_USDC, "10", null)
            board.poll()
        }
        val model = RequestViewModel("o1", board, clock) { NfcUi.Ready }
        val drawn = mutableListOf<String?>()
        val published = mutableListOf<String>()
        owner.registry.currentState = Lifecycle.State.RESUMED
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                val shown = shownPage(model)
                val page by shown
                val uri = { (shown.value as? RequestPage.Content)?.request?.offeredCode?.uri }
                val seen = (page as? RequestPage.Content)?.request?.offeredCode?.uri
                SideEffect { drawn += seen }
                OfferCode(uri, publish = { offered, _ ->
                    published += offered
                    null
                })
            }
        }
        compose.waitUntil { published.isNotEmpty() }

        moveTo(Lifecycle.State.CREATED)
        clock.advance(Duration.ofMinutes(10))
        drawn.clear()
        published.clear()
        moveTo(Lifecycle.State.RESUMED)
        compose.waitForIdle()

        assertEquals(emptyList(), published)
        assertTrue(drawn.all { it == null }, "$drawn")
    }
}
