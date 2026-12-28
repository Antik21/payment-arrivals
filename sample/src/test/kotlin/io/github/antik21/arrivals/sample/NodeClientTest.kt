package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.chain.nodeClient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.ServerSocket
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertFailsWith

@RunWith(RobolectricTestRunner::class)
class NodeClientTest {
    /** A node that accepts the connection and never answers, as a frozen process does. */
    @Test
    fun aCallToASilentNodeEnds() =
        runBlocking<Unit> {
            ServerSocket(0).use { silent ->
                val cluster = Cluster("test", "http://127.0.0.1:${silent.localPort}", Cluster.DEVNET.genesisHash)
                val client = nodeClient(cluster, Duration.ofMillis(500))

                assertFailsWith<RpcException.Unreachable> { withTimeout(5_000) { client.verifyCluster() } }
            }
        }
}
