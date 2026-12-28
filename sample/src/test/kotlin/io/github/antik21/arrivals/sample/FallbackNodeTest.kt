package io.github.antik21.arrivals.sample

import com.sun.net.httpserver.HttpServer
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.chain.foreignNodes
import io.github.antik21.arrivals.sample.chain.nodeClient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class FallbackNodeTest {
    private fun node(genesis: String): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val body = """{"jsonrpc":"2.0","id":1,"result":"$genesis"}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }

    private val HttpServer.url get() = "http://127.0.0.1:${address.port}"

    @Test
    fun aSilentNodeIsLeftForTheFallback() =
        runBlocking<Unit> {
            val good = node(Cluster.DEVNET.genesisHash)
            ServerSocket(0).use { silent ->
                val cluster = Cluster("test", "http://127.0.0.1:${silent.localPort}", Cluster.DEVNET.genesisHash)
                val client = nodeClient(cluster, Duration.ofMillis(500), listOf(good.url))

                withTimeout(5_000) { client.verifyCluster() }
            }
            good.stop(0)
        }

    @Test
    fun onlyANodeOfAnotherNetworkIsNamedAndByItsHostAlone() {
        val urls =
            listOf("https://a.example/?api-key=secret", "http://10.0.2.2:8899/", "https://b.example/v2/secret-key")
        val foreign = RpcException.WrongCluster("other")

        assertEquals(
            listOf("a.example", "b.example"),
            foreignNodes(urls, listOf(foreign, RpcException.Unreachable("down"), foreign)),
        )
        assertEquals(listOf("10.0.2.2:8899"), foreignNodes(urls, listOf(null, foreign, null)))
    }

    // java.net.URI finds no host in the first and rejects the second; the library takes both.
    @Test
    fun aNodeIsNamedByHostAndPortWhateverElseItsAddressHolds() {
        val foreign = RpcException.WrongCluster("other")
        val urls =
            listOf(
                "https://my_node.example/v2/SECRET",
                "https://node.example:8443/?api-key=a|b",
                "http://[::1]:8899/path",
            )

        assertEquals(
            listOf("my_node.example", "node.example:8443", "[::1]:8899"),
            foreignNodes(urls, listOf(foreign, foreign, foreign)),
        )
    }
}
