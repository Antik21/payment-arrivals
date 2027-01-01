package io.github.antik21.arrivals.sample

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.data.RoomScanStore
import io.github.antik21.arrivals.sample.data.databaseName
import io.github.antik21.arrivals.sample.data.openDatabase
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.navigation.ArrivalsNavHost
import io.github.antik21.arrivals.testing.fillScanStore
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class OtherNetworkRouteTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aStoreOfAnotherNetworkReplacesEveryScreen() {
        val context = RuntimeEnvironment.getApplication()
        val devnet = Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash)
        runBlocking {
            val database = openDatabase(context, databaseName(devnet.genesisHash))
            val other = Cluster("other", devnet.rpcUrl, REFERENCE.base58)
            fillScanStore(RoomScanStore(database), listOf(transfer()), cluster = other)
            database.close()
        }
        val graph = Graph(context, Endpoint(devnet, Token.DEVNET_USDC))

        compose.setContent { ArrivalsTheme { ArrivalsNavHost(graph) } }
        compose.waitUntil(5_000) { graph.board.state.value == BoardState.OtherCluster }
        compose.waitForIdle()

        compose.onNodeWithText(context.getString(R.string.other_cluster_title)).assertExists()
        compose.onNodeWithTag(TestTags.SETUP_SCREEN).assertDoesNotExist()
    }
}
