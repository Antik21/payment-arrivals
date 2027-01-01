package io.github.antik21.arrivals

import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.rpc.OkHttpRpcTransport
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.rpc.RpcTransport
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val SECRET = "s3cretKey"
private const val KEYED_URL = "https://user:$SECRET@rpc.example.com/v2/$SECRET?api-key=$SECRET"

class PublicSurfaceTest {
    private val cluster = Cluster("paid", KEYED_URL, Cluster.DEVNET.genesisHash)

    @Test
    fun `no toString shows a key from an endpoint URL`() {
        val transport = OkHttpRpcTransport(KEYED_URL)
        for (value in listOf(cluster, transport, RpcClient(cluster))) {
            assertFalse(SECRET in value.toString(), "$value")
            assertTrue("rpc.example.com" in value.toString(), "$value")
        }
    }

    @Test
    fun `a response does not print its body`() {
        val text = RpcHttpResponse(200, """{"memo":"$SECRET"}""", Duration.ofSeconds(3)).toString()

        assertFalse(SECRET in text, text)
        assertTrue("200" in text, text)
    }

    @Test
    fun `a refund's bytes cannot be changed from outside`() {
        val given = byteArrayOf(1, 2, 3)
        val refund = RefundTransaction(given, PAYER, usdc("1"), false, 10)

        given[0] = 9
        refund.transaction[1] = 9

        assertContentEquals(byteArrayOf(1, 2, 3), refund.transaction)
        assertTrue("lastValidBlockHeight=10" in refund.toString(), "$refund")
    }

    @Test
    fun `a suspending call leaves the caller's thread`() {
        val threads = mutableListOf<String>()
        val node = FakeNode()
        val transport =
            RpcTransport { body ->
                threads += Thread.currentThread().name
                node.post(body)
            }
        Executors.newSingleThreadExecutor { Thread(it, "caller") }.asCoroutineDispatcher().use { caller ->
            runBlocking {
                withContext(caller) { RpcClient(Cluster.DEVNET, transport).verifyCluster() }
            }
        }

        assertNotEquals("caller", threads.single().substringBefore(' '))
    }
}
